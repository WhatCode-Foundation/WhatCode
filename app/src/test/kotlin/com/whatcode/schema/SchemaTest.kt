package com.whatcode.schema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SchemaTest {
    private val sql = """
        -- users first
        CREATE TABLE IF NOT EXISTS "users" (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          email VARCHAR(255) NOT NULL UNIQUE,
          state TEXT DEFAULT 'a;b'
        );
        CREATE TABLE public.posts (id integer NOT NULL, author integer REFERENCES users(id) ON DELETE CASCADE, price numeric(10,2));
        ALTER TABLE ONLY public.posts ADD CONSTRAINT posts_pkey PRIMARY KEY (id);
        INSERT INTO users VALUES (1, 'x', 'y');
    """

    private fun read() = SchemaParser.parse(sql).schema

    @Test
    fun readsTablesColumnsAndKeys() {
        val read = SchemaParser.parse(sql)
        assertEquals(1, read.skipped)
        val users = read.schema.table("users")!!
        assertEquals(listOf("id", "email", "state"), users.columns.map { it.name })
        assertEquals("VARCHAR(255)", users.columns[1].type)
        assertEquals("'a;b'", users.columns[2].default)
        val posts = read.schema.table("posts")!!
        assertTrue(posts.columns[0].primary)
        assertEquals("numeric(10,2)", posts.columns[2].type)
        assertEquals("CASCADE", posts.keys.single().onDelete)
    }

    @Test
    fun whatIsWrittenReadsBackTheSame() {
        for (d in Dialect.entries) {
            val again = SchemaParser.parse(SchemaSql.create(read(), d)).schema
            assertEquals(d.name, listOf("users", "posts"), again.tables.map { it.name })
            assertEquals(d.name, "users", again.table("posts")!!.keys.single().table)
        }
    }

    @Test
    fun noChangeAndARenameAloneDropNothing() {
        val old = read().asRead()
        for (d in Dialect.entries) assertEquals(emptyList<String>(), SchemaSql.migrate(old, old, d).statements)
        val renamed = SchemaSql.migrate(old, old.renameTable("users", "people"), Dialect.POSTGRES)
        assertEquals(listOf("ALTER TABLE \"users\" RENAME TO \"people\""), renamed.statements)
    }

    @Test
    fun postgresRenamesAColumnAndSqliteRebuilds() {
        val old = read().asRead()
        val next = old.renameColumn("users", "email", "mail")
        assertEquals(listOf("ALTER TABLE \"users\" RENAME COLUMN \"email\" TO \"mail\""), SchemaSql.migrate(old, next, Dialect.POSTGRES).statements)
        val lite = SchemaSql.migrate(old, next, Dialect.SQLITE).statements
        assertTrue(lite.any { it.startsWith("INSERT INTO \"_wc_new_users\"") && "\"email\"" in it })
    }

    @Test(expected = IllegalStateException::class)
    fun aTableWithACheckIsNotRebuilt() {
        val old = SchemaParser.parse("CREATE TABLE t (a INTEGER CHECK (a > 0), b TEXT)").schema.asRead()
        SchemaSql.migrate(old, old.renameColumn("t", "b", "c"), Dialect.SQLITE)
    }

    @Test
    fun aSchemaSurvivesBeingSaved() {
        assertEquals(read(), Schema.fromJson(read().toJson()))
    }
}
