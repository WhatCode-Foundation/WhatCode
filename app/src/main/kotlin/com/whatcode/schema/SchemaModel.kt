package com.whatcode.schema

import com.whatcode.lsp.Json

enum class Dialect(val label: String) { SQLITE("SQLite"), POSTGRES("PostgreSQL"), MYSQL("MySQL / MariaDB") }

/** [was] is the name in the database or file the column was read from, so that a rename is not a drop and an add. */
data class Column(
    val name: String,
    val type: String = "TEXT",
    val notNull: Boolean = false,
    val primary: Boolean = false,
    val unique: Boolean = false,
    val autoIncrement: Boolean = false,
    val default: String = "",
    val was: String? = null,
    val uniqueName: String? = null,
)

data class ForeignKey(
    val columns: List<String>,
    val table: String,
    val targets: List<String>,
    val onDelete: String = "",
    val name: String? = null,
)

/** [lossy] is set when the table has something this editor cannot write again, such as a CHECK. */
data class Table(
    val name: String,
    val columns: List<Column> = emptyList(),
    val keys: List<ForeignKey> = emptyList(),
    val x: Float = 0f,
    val y: Float = 0f,
    val was: String? = null,
    val pkName: String? = null,
    val lossy: Boolean = false,
)

data class Schema(val tables: List<Table> = emptyList()) {
    fun table(name: String) = tables.firstOrNull { it.name.equals(name, true) }

    /** Puts tables that have no place yet into a grid. */
    fun laidOut(): Schema = Schema(tables.mapIndexed { i, t ->
        if (t.x != 0f || t.y != 0f) t else t.copy(x = 24f + (i % 3) * 240f, y = 24f + (i / 3) * 260f)
    })

    /** The schema as it is once it exists somewhere: every name is the original one. */
    fun asRead(): Schema = Schema(tables.map { t -> t.copy(was = t.name, columns = t.columns.map { it.copy(was = it.name) }) })

    fun renameTable(old: String, new: String) = Schema(tables.map { t ->
        t.copy(name = if (t.name == old) new else t.name, keys = t.keys.map { if (it.table == old) it.copy(table = new) else it })
    })

    fun renameColumn(table: String, old: String, new: String) = Schema(tables.map { t ->
        val own = t.name == table
        t.copy(
            columns = if (own) t.columns.map { if (it.name == old) it.copy(name = new) else it } else t.columns,
            keys = t.keys.map { k ->
                k.copy(
                    columns = if (own) k.columns.map { if (it == old) new else it } else k.columns,
                    targets = if (k.table == table) k.targets.map { if (it == old) new else it } else k.targets,
                )
            },
        )
    })

    fun toJson(): String = Json.write(tables.map { t ->
        mapOf(
            "name" to t.name, "x" to t.x.toDouble(), "y" to t.y.toDouble(), "was" to t.was, "pk" to t.pkName, "lossy" to t.lossy,
            "columns" to t.columns.map {
                mapOf("name" to it.name, "type" to it.type, "notNull" to it.notNull, "primary" to it.primary, "unique" to it.unique,
                    "auto" to it.autoIncrement, "default" to it.default, "was" to it.was, "uq" to it.uniqueName)
            },
            "keys" to t.keys.map {
                mapOf("columns" to it.columns, "table" to it.table, "targets" to it.targets, "onDelete" to it.onDelete, "name" to it.name)
            },
        )
    })

    companion object {
        fun fromJson(text: String): Schema {
            fun maps(v: Any?) = (v as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
            fun names(v: Any?) = (v as? List<*>).orEmpty().map { it.toString() }
            return Schema(maps(Json.parse(text)).map { t ->
                Table(
                    t["name"].toString(),
                    maps(t["columns"]).map {
                        Column(it["name"].toString(), it["type"].toString(), it["notNull"] == true, it["primary"] == true,
                            it["unique"] == true, it["auto"] == true, it["default"] as? String ?: "", it["was"] as? String, it["uq"] as? String)
                    },
                    maps(t["keys"]).map {
                        ForeignKey(names(it["columns"]), it["table"].toString(), names(it["targets"]), it["onDelete"] as? String ?: "", it["name"] as? String)
                    },
                    (t["x"] as? Number)?.toFloat() ?: 0f, (t["y"] as? Number)?.toFloat() ?: 0f,
                    t["was"] as? String, t["pk"] as? String, t["lossy"] == true,
                )
            })
        }
    }
}
