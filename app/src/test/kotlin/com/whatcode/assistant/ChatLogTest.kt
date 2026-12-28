package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatLogTest {
    private fun turn(mine: Boolean, text: String) = ChatLog.Turn(mine, text, 0L)

    @Test
    fun historyKeepsTheNewestThatFit() {
        val turns = listOf(turn(true, "first"), turn(false, "second"), turn(true, "third"))
        assertEquals("Person: first\nAssistant: second\nPerson: third", ChatLog.history(turns, 100))
        assertEquals("Person: third", ChatLog.history(turns, 20))
        assertEquals("", ChatLog.history(turns, 5))
    }

    @Test
    fun titleIsTheFirstLine() {
        assertEquals("Buy milk", ChatLog.title("  Buy milk\nand eggs"))
    }

    @Test
    fun cutoffCountsWholeDays() {
        assertEquals(0L, ChatLog.cutoff(2 * 86_400_000L, 2))
    }
}
