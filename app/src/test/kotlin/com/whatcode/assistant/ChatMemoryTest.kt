package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMemoryTest {
    private fun long(c: Char) = c.toString().repeat(5_000)

    private fun conversation() = mutableListOf(ChatMessage("system", "s"), ChatMessage("user", "build a site")).apply {
        repeat(6) {
            add(ChatMessage("assistant", """{"say":"w","actions":[{"tool":"write_file","args":{"content":"${long('a')}"}}]}"""))
            add(ChatMessage("user", Protocol.data("Result of read_file", long('b'))))
        }
    }

    @Test fun oldOutputIsClearedFirst() {
        val messages = conversation()
        ChatMemory.fit(messages, 40_000, "") { error("no summary needed") }
        assertTrue(ChatMemory.size(messages) <= 40_000)
        assertTrue(messages[2].content.contains(ChatMemory.CLEARED))
        assertTrue(messages.last().content.contains(long('b')))
    }

    @Test fun thenTheOlderPartIsSummedUp() {
        val messages = conversation()
        ChatMemory.fit(messages, 1_000, "[ ] one") { "SUMMARY" }
        assertEquals("system", messages[0].role)
        assertTrue(messages[1].content.contains("build a site"))
        assertTrue(messages[1].content.contains("SUMMARY"))
        assertTrue(messages[1].content.contains("[ ] one"))
        assertEquals("assistant", messages[2].role)
    }

    @Test fun theNewestResultIsKeptEvenWhenLarge() {
        val messages = conversation()
        ChatMemory.fit(messages, 12_000, "") { error("no summary needed") }
        assertTrue(messages.last().content.contains(long('b')))
    }

    @Test fun itIsKeptAsText() {
        val back = ChatMemory.read(ChatMemory.write(listOf(ChatMessage("user", "a\n\"b"))))
        assertEquals("a\n\"b", back.single().content)
    }

    @Test fun aWrongIndentStillEdits() {
        assertEquals("x\n  c\ny", Transcript.edit("x\n    a\n    b\ny", "a\nb", "  c", false))
    }
}
