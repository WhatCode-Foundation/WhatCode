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
        val detail = Transcript.detail(
            ToolCall("edit_file", mapOf("path" to "a.kt", "old" to "val x = 1", "new" to "val x = 2")),
            "Written.",
            true,
        )
        assertTrue(detail.contains("Input:"))
        assertTrue(detail.contains("- 1 | val x = 1"))
        assertTrue(detail.contains("+ 1 | val x = 2"))
        assertTrue(detail.contains("Output:\nWritten."))
    }
}
