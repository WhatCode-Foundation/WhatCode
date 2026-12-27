package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptTest {
    @Test
    fun aReplyWithAMissingBracketIsNotShownAsWords() {
        val reply = Protocol.parse("""{"say":"a","actions":[{"tool":"make_plan","args":{"summary":"s"}},"done":false}""")
        assertTrue(reply.broken && reply.calls.isEmpty())
    }

    @Test
    fun labelsAndEdits() {
        assertEquals("Read(a.kt)", Transcript.label(ToolCall("read_file", mapOf("path" to "a.kt"))))
        assertEquals("b b", Transcript.edit("a a", "a", "b", true))
        assertThrows(ToolError::class.java) { Transcript.edit("a a", "a", "b", false) }
    }
}
