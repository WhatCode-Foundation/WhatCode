package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceReplyTest {
    private fun read(said: String) = VoiceReply.read(
        said,
        yes = listOf("yes", "allow", "accept", "okay", "go ahead"),
        no = listOf("no", "not", "don't", "stop"),
        filler = listOf("please", "it"),
    )

    @Test
    fun aPlainYesIsTaken() {
        assertEquals(true, read("Okay."))
        assertEquals(true, read("yes please, go ahead"))
    }

    @Test
    fun aNoWins() {
        assertEquals(false, read("don\u2019t allow it"))
        assertEquals(false, read("not okay"))
    }

    @Test
    fun anythingElseIsNeither() {
        assertEquals(null, read("okay what is the time"))
        assertEquals(null, read("please"))
        assertEquals(null, read(""))
    }
}
