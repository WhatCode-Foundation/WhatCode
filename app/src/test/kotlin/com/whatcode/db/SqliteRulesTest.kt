package com.whatcode.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SqliteRulesTest {
    private fun header(version: Int) = ByteArray(100).also {
        "SQLite format 3\u0000".toByteArray().copyInto(it)
        it[18] = version.toByte()
        it[19] = version.toByte()
    }

    @Test
    fun namesAndHeaders() {
        assertTrue(SqliteRules.isName("A.SQLite3"))
        assertFalse(SqliteRules.isName("a.dbx"))
        assertEquals(SqliteRules.Header.ROLLBACK, SqliteRules.header(header(1)))
        assertEquals(SqliteRules.Header.WAL, SqliteRules.header(header(2)))
        assertEquals(SqliteRules.Header.NOT_SQLITE, SqliteRules.header(ByteArray(100)))
        assertEquals(SqliteRules.Header.NOT_SQLITE, SqliteRules.header(header(1).copyOf(50)))
    }

    @Test
    fun statementsAreSplitOutsideQuotesAndComments() {
        assertEquals(listOf("SELECT ';' AS a", "DELETE FROM t"), SqliteRules.statements("SELECT ';' AS a; -- x;\nDELETE FROM t;"))
        assertEquals(listOf("SELECT 1"), SqliteRules.statements("/* DROP; */ SELECT 1"))
        assertEquals(emptyList<String>(), SqliteRules.statements("  ;-- only"))
    }

    @Test
    fun onlyKnownReadsCountAsReads() {
        for (s in listOf("select 1", "EXPLAIN QUERY PLAN SELECT 1", "PRAGMA user_version", "PRAGMA table_info(t)", "WITH a AS (SELECT 1) SELECT * FROM a")) {
            assertTrue(s, SqliteRules.isRead(s))
        }
        for (s in listOf(
            "UPDATE t SET a=1", "PRAGMA query_only = OFF", "PRAGMA user_version(5)", "ATTACH 'x' AS y",
            "WITH a AS (SELECT 1) DELETE FROM t", "vacuum",
        )) {
            assertFalse(s, SqliteRules.isRead(s))
        }
    }

    @Test
    fun namesAreQuotedAndCellsSayWhatTheyHold() {
        assertEquals("\"a\"\"b\"", SqliteRules.name("a\"b"))
        assertEquals("NULL", SqliteRules.cell("null", 0, null))
        assertEquals("BLOB, 40 bytes: AB\u2026", SqliteRules.cell("blob", 40, "AB"))
        assertEquals("abc\u2026 (900 characters)", SqliteRules.cell("text", 900, "abc"))
        assertTrue(SqliteRules.pageQuery("t", listOf("c"), 200).endsWith("FROM \"t\" LIMIT 101 OFFSET 200"))
    }
}
