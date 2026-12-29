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
    fun aPhraseCountsOnlyWhenEveryWordOfItIsSure() {
        val phrases = listOf("hey assistant")
        assertTrue(WakeWords.said(listOf("hey" to 1.0, "assistant" to 0.9), phrases))
        assertFalse(WakeWords.said(listOf("hey" to 1.0, "assistant" to 0.5), phrases))
        assertFalse(WakeWords.said(listOf("hmm" to 1.0), phrases))
    }

    @Test
    fun theGrammarHasOtherThingsToHear() {
        val grammar = WakeWords.grammar(listOf("hey assistant"))
        assertTrue(grammar.containsAll(listOf("hey assistant", "hey", "assistant", "hmm", "[unk]")))
    }

    @Test
    fun onlyWholeWords() {
        assertTrue(WakeWords.heard("[unk] hey assistant", listOf("hey assistant")))
        assertFalse(WakeWords.heard("they assistants", listOf("hey assistant")))
    }
}
