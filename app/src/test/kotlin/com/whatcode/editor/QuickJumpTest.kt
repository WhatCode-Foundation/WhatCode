package com.whatcode.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickJumpTest {
    @Test
    fun tabsThenSymbols() {
        val symbols = Outline.find("class A {\n    fun b() {}\n}\n", Highlighter.languageFor("a.kt"))
        val rows = QuickJump.rows(listOf("a.kt", "b.kt"), 1, symbols)
        assertEquals("Open tabs", rows[0].title)
        assertTrue((rows[2] as QuickJump.Row.Tab).active)
        assertEquals("Symbols", rows[3].title)
        assertEquals(2 + 2 + symbols.size, rows.size)
    }

    @Test
    fun aLongListEndsWithTheWayToTheRest() {
        val text = (1..150).joinToString("\n") { "fun f$it() {}" }
        val rows = QuickJump.rows(emptyList(), 0, Outline.find(text, Highlighter.languageFor("a.kt")))
        assertEquals(QuickJump.MAX_SYMBOLS + 2, rows.size)
        assertTrue(rows.last() is QuickJump.Row.More)
    }
}
