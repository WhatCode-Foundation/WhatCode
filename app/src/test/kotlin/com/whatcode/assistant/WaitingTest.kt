package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WaitingTest {
    @Test
    fun givenOnceWithinItsTime() {
        val waiting = Waiting<String>()
        waiting.put("maps", now = 1_000, millis = 500)
        assertEquals("maps", waiting.take(1_499))
        assertNull(waiting.take(1_499))
    }

    @Test
    fun droppedWhenTooLate() {
        val waiting = Waiting<String>()
        waiting.put("maps", now = 1_000, millis = 500)
        assertNull(waiting.take(1_500))
    }

    @Test
    fun theNewerReplacesTheOlder() {
        val waiting = Waiting<String>()
        waiting.put("maps", 0, 500)
        waiting.put("clock", 0, 500)
        assertEquals("clock", waiting.take(1))
    }
}
