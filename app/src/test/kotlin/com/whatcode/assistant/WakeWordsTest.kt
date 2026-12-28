package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordsTest {
    @Test
    fun standardAndOwnPhrases() {
        val phrases = WakeWords.phrases("Hey assistant", "OK computer,\n wake  up, hey assistant")
        assertEquals(listOf("hey assistant", "ok computer", "wake up"), phrases)
    }

    @Test
    fun onlyWholeWords() {
        assertTrue(WakeWords.heard("[unk] hey assistant", listOf("hey assistant")))
        assertFalse(WakeWords.heard("they assistants", listOf("hey assistant")))
    }
}
