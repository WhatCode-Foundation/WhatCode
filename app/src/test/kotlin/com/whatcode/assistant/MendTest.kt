package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MendTest {
    private fun tools(text: String) = Protocol.parse(text).calls.map { it.tool }

    @Test fun bracketSlipsAreRepaired() {
        val replies = listOf(
            """{"say":"a","actions":[{"tool":"propose_ui","args":{"ui":{"type":"card","children":[{"type":"text"}]}}}},"done":false}""",
            """{"say":"a","actions":[{"tool":"propose_ui","args":{"ui":{"type":"card","children":[{"type":"text"}}}}],"done":false}""",
            """{"say":"a","actions":[{"tool":"propose_ui","args":{"ui":{"type":"card"}}}}}],"done":false}""",
            """{"say":"a","actions":[{"tool":"propose_ui","args":{"ui":{"type":"card",},}},],"done":false}""",
            """{"say":"a","actions":[{"tool":"propose_ui","args":{"ui":{"type":"card"}}}],"done":false""",
        )
        for (reply in replies) assertEquals(reply, listOf("propose_ui"), tools(reply))
    }

    @Test fun quotesAndBackslashesAreEscaped() {
        val reply = Protocol.parse("""{"say":"Press "Run" or \d","actions":[]}""")
        assertEquals("Press \"Run\" or \\d", reply.say)
    }

    @Test fun cutRepliesDoNotRun() {
        assertTrue(Protocol.parse("""{"say":"","actions":[{"tool":"write_file","args":{"content":"let a""").broken)
        assertTrue(Protocol.parse("""{"say":"","actions":[{"tool":"delete_file","args":{"path":"a"}}""", mend = false).broken)
    }
}
