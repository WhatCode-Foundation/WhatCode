package com.whatcode.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelectionCountTest {

    private fun count(text: String, a: Int, b: Int) = SelectionCount.of(text, a, b)?.let { it.chars to it.lines }

    @Test
    fun nothingSelected() {
        assertNull(SelectionCount.of("abc", 1, 1))
        assertNull(SelectionCount.of("", -1, -1))
    }

    @Test
    fun countsCharactersAndLines() {
        assertEquals(2 to 1, count("abc", 0, 2))
        assertEquals(5 to 2, count("ab\ncd", 0, 5))
        assertEquals(5 to 2, count("ab\ncd", 5, 0))
    }

    @Test
    fun aTrailingLineBreakAddsNoLine() {
        assertEquals(3 to 1, count("ab\ncd", 0, 3))
    }
}
