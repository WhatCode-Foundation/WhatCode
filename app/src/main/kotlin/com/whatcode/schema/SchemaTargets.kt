package com.whatcode.schema

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.sql.Connection
import java.util.Properties

/** A database a schema is read from and written to. Every call blocks and is for a background thread. */
interface SchemaTarget {
    val dialect: Dialect
    val label: String
    fun read(): Schema
    fun apply(statements: List<String>)
}

class SqliteTarget(private val file: File) : SchemaTarget {
    override val dialect = Dialect.SQLITE
    override val label: String get() = file.name

    private fun <T> open(write: Boolean, use: (SQLiteDatabase) -> T): T {
        val flags = (if (write) SQLiteDatabase.OPEN_READWRITE else SQLiteDatabase.OPEN_READONLY) or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        // Android's own handler deletes a database it finds damaged. This one leaves the file alone.
        val db = SQLiteDatabase.openDatabase(file.path, null, flags, { })
        try {
            return use(db)
        } finally {
            db.close()
        }
    }

    private fun strings(db: SQLiteDatabase, sql: String, args: Array<String>? = null): List<String> =
        db.rawQuery(sql, args).use { c ->
            val out = ArrayList<String>()
            while (c.moveToNext()) out.add(c.getString(0).orEmpty())
            out
        }

    override fun read(): Schema = open(false) { db ->
        val made = strings(db, "SELECT sql FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite\\_%' ESCAPE '\\' " +
            "AND name <> 'android_metadata' AND sql IS NOT NULL ORDER BY name")
        val read = SchemaParser.parse(made.joinToString(";\n"))
        require(read.skipped == 0) { "Some tables of this database cannot be read, such as virtual tables." }
        read.schema.asRead()
    }

    override fun apply(statements: List<String>) = open(true) { db ->
        val broken = strings(db, "PRAGMA foreign_key_check").size
        db.beginTransaction()
        try {
            var kept = emptyList<String>()
            for (sql in statements) {
                // A table that is rebuilt loses its indexes and triggers with the old copy, so they are made again.
                if (sql.startsWith("CREATE TABLE \"_wc_new_")) {
                    val name = sql.substringAfter("\"_wc_new_").substringBefore("\" (").replace("\"\"", "\"")
                    kept = strings(db, "SELECT sql FROM sqlite_master WHERE tbl_name = ? AND type IN ('index', 'trigger') AND sql IS NOT NULL", arrayOf(name))
                }
                db.execSQL(sql)
                if (sql.startsWith("ALTER TABLE \"_wc_new_")) {
                    kept.forEach { db.execSQL(it) }
                    kept = emptyList()
                }
            }
            check(strings(db, "PRAGMA foreign_key_check").size <= broken) { "Rows would point at rows that do not exist. Nothing was changed." }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

/** A server as it is saved: never with its password. [tls] is "off", "require" or "verify". */
data class Server(val dialect: Dialect, val host: String, val port: Int, val database: String, val user: String, val tls: String) {
    val label: String get() = "$user@$host:$port/$database"
}

class ServerTarget(private val server: Server, private val password: String) : SchemaTarget {
    override val dialect = server.dialect
    override val label: String get() = server.label
    private val my = server.dialect == Dialect.MYSQL

    private fun <T> open(use: (Connection) -> T): T {
        val props = Properties()
        props["user"] = server.user
        props["password"] = password
        val host = if (':' in server.host) "[${server.host}]" else server.host
        val connection = if (my) {
            props["connectTimeout"] = "15000"
            props["sslMode"] = when (server.tls) { "off" -> "disable"; "verify" -> "verify-full"; else -> "trust" }
            org.mariadb.jdbc.Driver().connect("jdbc:mariadb://$host:${server.port}/${server.database}", props)
        } else {
            props["connectTimeout"] = "15"
            props["loginTimeout"] = "20"
            props["sslmode"] = when (server.tls) { "off" -> "disable"; "verify" -> "verify-full"; else -> "require" }
            if (server.tls == "verify") props["sslfactory"] = "org.postgresql.ssl.DefaultJavaSSLFactory"
            org.postgresql.Driver().connect("jdbc:postgresql://$host:${server.port}/${java.net.URLEncoder.encode(server.database, "UTF-8")}", props)
        }
        return checkNotNull(connection) { "The address is not understood." }.use(use)
    }

    override fun read(): Schema = open { read(it) }

    private fun read(c: Connection): Schema {
        val meta = c.metaData
        val catalog = if (my) server.database else null
        val space = if (my) null else c.createStatement().use { s -> s.executeQuery("SELECT current_schema()").use { it.next(); it.getString(1) } }
        val mariaDb = my && meta.databaseProductVersion.contains("maria", true)
        val names = ArrayList<String>()
        meta.getTables(catalog, space, "%", arrayOf("TABLE")).use { while (it.next()) names.add(it.getString("TABLE_NAME")) }
        return Schema(names.sorted().map { name ->
            var lossy = false
            var pkName: String? = null
            val primary = HashSet<String>()
            meta.getPrimaryKeys(catalog, space, name).use {
                while (it.next()) {
                    primary.add(it.getString("COLUMN_NAME"))
                    pkName = it.getString("PK_NAME")
                }
            }
            val indexes = LinkedHashMap<String, MutableList<String>>()
            meta.getIndexInfo(catalog, space, name, true, true).use {
                while (it.next()) {
                    val index = it.getString("INDEX_NAME") ?: continue
                    indexes.getOrPut(index) { ArrayList() }.add(it.getString("COLUMN_NAME").orEmpty())
                }
            }
            val columns = ArrayList<Column>()
            fun add(column: String, type: String, notNull: Boolean, auto: Boolean, default: String) {
                val unique = if (column in primary) null else indexes.entries.firstOrNull { it.value == listOf(column) }?.key
                columns.add(Column(column, type, notNull, column in primary, unique != null, auto, default, column, unique))
            }
            if (my) {
                c.prepareStatement("SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA, COLUMN_COMMENT " +
                    "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION").use { q ->
                    q.setString(1, server.database)
                    q.setString(2, name)
                    q.executeQuery().use { r ->
                        while (r.next()) {
                            val extra = r.getString(5).orEmpty().lowercase()
                            if ("on update" in extra || "virtual" in extra || "stored" in extra || !r.getString(6).isNullOrEmpty()) lossy = true
                            var default = r.getString(4).orEmpty()
                            if (default == "NULL") default = ""
                            // MySQL gives a text default without its quotes; MariaDB keeps them.
                            val bare = default.toDoubleOrNull() == null && !default.uppercase().startsWith("CURRENT_TIMESTAMP")
                            if (!mariaDb && default.isNotEmpty() && bare && "default_generated" !in extra) default = "'" + default.replace("'", "''") + "'"
                            add(r.getString(1), r.getString(2), r.getString(3) == "NO", "auto_increment" in extra, default)
                        }
                    }
                }
            } else {
                meta.getColumns(catalog, space, name, "%").use { r ->
                    while (r.next()) {
                        // The name is a pattern, in which _ stands for any letter.
                        if (r.getString("TABLE_NAME") != name) continue
                        val auto = r.getString("IS_AUTOINCREMENT") == "YES"
                        add(r.getString("COLUMN_NAME"), postgresType(r.getString("TYPE_NAME"), r.getInt("COLUMN_SIZE"), r.getInt("DECIMAL_DIGITS")),
                            r.getString("IS_NULLABLE") == "NO", auto, if (auto) "" else r.getString("COLUMN_DEF").orEmpty())
                    }
                }
            }
            val keys = LinkedHashMap<String, ForeignKey>()
            meta.getImportedKeys(catalog, space, name).use {
                while (it.next()) {
                    val key = it.getString("FK_NAME")
                    val rule = when (it.getShort("DELETE_RULE").toInt()) {
                        java.sql.DatabaseMetaData.importedKeyCascade -> "CASCADE"
                        java.sql.DatabaseMetaData.importedKeySetNull -> "SET NULL"
                        java.sql.DatabaseMetaData.importedKeyRestrict -> "RESTRICT"
                        java.sql.DatabaseMetaData.importedKeySetDefault -> "SET DEFAULT"
                        else -> ""
                    }
                    val old = keys[key] ?: ForeignKey(emptyList(), it.getString("PKTABLE_NAME"), emptyList(), rule, key)
                    keys[key] = old.copy(columns = old.columns + it.getString("FKCOLUMN_NAME"), targets = old.targets + it.getString("PKCOLUMN_NAME"))
                }
            }
            Table(name, columns, keys.values.toList(), was = name, pkName = pkName, lossy = lossy)
        })
    }

    private fun postgresType(name: String, size: Int, digits: Int): String {
        if (name.startsWith("_")) return postgresType(name.drop(1), 0, 0) + "[]"
        return when (name) {
            "int2" -> "SMALLINT"
            "int4", "serial" -> "INTEGER"
            "int8", "bigserial" -> "BIGINT"
            "float4" -> "REAL"
            "float8" -> "DOUBLE PRECISION"
            "bool" -> "BOOLEAN"
            "varchar" -> if (size in 1..10_485_760) "VARCHAR($size)" else "VARCHAR"
            "bpchar" -> "CHAR($size)"
            "numeric" -> if (size in 1..1000) "NUMERIC($size,$digits)" else "NUMERIC"
            else -> name.uppercase().takeIf { name.all { it.isLetterOrDigit() } } ?: name
        }
    }

    override fun apply(statements: List<String>) = open { c ->
        // PostgreSQL undoes all of it when one statement fails; MySQL and MariaDB do not.
        c.autoCommit = my
        try {
            c.createStatement().use { s -> statements.forEach { s.execute(it) } }
            if (!my) c.commit()
        } catch (e: Exception) {
            if (!my) runCatching { c.rollback() }
            throw e
        }
    }
}
