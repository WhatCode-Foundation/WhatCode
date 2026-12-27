package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentTest {

    @Test
    fun aPlanListsWhatItMayDoAndArraysAreRead() {
        val reply = Protocol.parse(
            "{\"say\":\"\",\"actions\":[{\"tool\":\"make_plan\",\"args\":{\"summary\":\"Fix\",\"files\":[\"a.kt\",\"b.kt\"],\"commands\":\"make test\"}}]}",
        )
        val plan = AgentPlan.from(reply.calls.single())
        assertEquals(listOf("a.kt", "b.kt"), plan.files)
        assertEquals(listOf("make test"), plan.commands)
        assertFalse(ActionKind.PLAN.automatable)
        assertThrows(ToolError::class.java) { AgentPlan.from(ToolCall(AgentPlan.TOOL, emptyMap())) }
    }

    @Test
    fun aSessionIsSavedAndReadBack() {
        val session = AgentSession(5)
        session.add("you", "Add tests\nplease")
        session.add("agent", "Done")
        val read = AgentSession.read(session.write())!!
        assertEquals("Add tests", read.title)
        assertEquals("you: Add tests\nplease\nagent: Done", read.recent(1000))
    }
}
