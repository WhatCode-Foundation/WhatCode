package com.whatcode.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SubAgentTest {
    private fun call(vararg args: Pair<String, String>) = ToolCall(SubAgent.TOOL, mapOf(*args))

    @Test
    fun readsKindAndModel() {
        val sub = SubAgent.from(call("kind" to "web", "task" to "Check the form", "model" to "fast"))
        assertTrue(sub.kind == SubAgent.Kind.WEB && !sub.strong)
    }

    @Test
    fun refusesWhatIsMissing() {
        assertThrows(ToolError::class.java) { SubAgent.from(call("kind" to "app", "task" to "x", "model" to "fast")) }
        assertThrows(ToolError::class.java) { SubAgent.from(call("kind" to "web", "task" to "", "model" to "fast")) }
        assertThrows(ToolError::class.java) { SubAgent.from(call("kind" to "web", "task" to "x", "model" to "")) }
    }

    @Test
    fun helpersCanEditButStartNoHelpers() {
        for (kind in SubAgent.Kind.values()) {
            assertTrue(("write_file" in kind.tools) == (kind != SubAgent.Kind.EXPLORE))
            assertFalse(SubAgent.TOOL in kind.tools)
        }
    }
}
