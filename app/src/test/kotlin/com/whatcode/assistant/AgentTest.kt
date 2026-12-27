package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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
        session.add("think", "Plan first")
        session.add("tool", "Read(a.kt)\nRead 3 lines", "Input:\npath: a.kt\n\nOutput:\nline1")
        session.add("agent", "Done")
        session.addUsage(TokenUsage(120, 45))
        val read = AgentSession.read(session.write())!!
        assertEquals("Add tests", read.title)
        assertEquals("you: Add tests\nplease\ntool: Read(a.kt)\nRead 3 lines\nagent: Done", read.recent(1000))
        assertEquals("Input:\npath: a.kt\n\nOutput:\nline1", read.lines[2].detail)
        assertEquals(120, read.promptTokens)
        assertEquals(45, read.completionTokens)
        assertEquals(165, read.totalTokens)
    }

    @Test
    fun proposedUiSchemaIsValidated() {
        val raw = """{"type":"card","children":[{"type":"text","text":"Counter","style":"title"},{"type":"button","label":"Add","action":"add","kind":"primary"}]}"""
        val parsed = com.whatcode.plugins.ui.UiParser.parse(com.whatcode.lsp.Json.parse(raw))
        assertTrue(parsed.document != null)
        val bad = com.whatcode.plugins.ui.UiParser.parse(com.whatcode.lsp.Json.parse("""{"type":"nope"}"""))
        assertTrue(bad.document == null && bad.error != null)
    }

    @Test
    fun multimodalMessagesEncodeImageUrlParts() {
        val body = com.whatcode.lsp.Json.parse(
            Chat.body(
                "vision-model",
                listOf(ChatMessage("user", "Check this", listOf("data:image/jpeg;base64,AAAA"))),
            ),
        ) as Map<*, *>
        val msg = (body["messages"] as List<*>).single() as Map<*, *>
        val parts = msg["content"] as List<*>
        assertEquals(2, parts.size)
        assertEquals("text", (parts[0] as Map<*, *>)["type"])
        assertEquals("image_url", (parts[1] as Map<*, *>)["type"])
        assertEquals("data:image/jpeg;base64,AAAA", ((parts[1] as Map<*, *>)["image_url"] as Map<*, *>)["url"])
    }

    @Test
    fun webLayoutToolIsInWebTools() {
        assertTrue("web_layout" in WEB_TOOLS)
        val sub = SubAgent(SubAgent.Kind.WEB, "Check page", strong = true)
        assertTrue(sub.system(vision = true).contains("attached visually"))
        assertTrue(sub.system(vision = false).contains("web_layout"))
    }

    @Test
    fun sseStreamingChunksAndUsageAreParsed() {
        val chunk = Chat.parseSseLine("""data: {"choices":[{"delta":{"reasoning_content":"Think","content":"Hi"},"finish_reason":null}]}""")!!
        assertEquals("Think", chunk.thinking)
        assertEquals("Hi", chunk.text)
        val usage = Chat.parseSseLine("""data: {"choices":[],"usage":{"prompt_tokens":100,"completion_tokens":25}}""")!!
        assertEquals(TokenUsage(100, 25), usage.usage)
        assertTrue(Chat.parseSseLine("data: [DONE]")!!.done)
        assertTrue(Chat.isRetryableStatus(429))
        assertTrue(Chat.isRetryableStatus(503))
        assertFalse(Chat.isRetryableStatus(400))
    }

    @Test
    fun thinkingTagsAndFencedActionsAreParsed() {
        val reply = Protocol.parse(
            "<think>Need to inspect Main.kt first.</think>\nSure, checking now.\n```json\n{\"say\":\"Reading Main.kt\",\"actions\":[{\"tool\":\"read_file\",\"args\":{\"path\":\"Main.kt\"}}]}\n```",
        )
        assertEquals("Need to inspect Main.kt first.", reply.thinking)
        assertEquals("Reading Main.kt", reply.say)
        assertEquals(1, reply.calls.size)
        assertEquals("read_file", reply.calls.single().tool)
        assertFalse(reply.broken)
    }

    @Test
    fun reasoningFieldsAreReadFromChatAnswers() {
        val body = """{"choices":[{"message":{"role":"assistant","reasoning_content":"Check the file","content":"{\"say\":\"ok\",\"actions\":[]}"},"finish_reason":"stop"}]}"""
        val answer = Chat.parse(com.whatcode.hosting.HostResponse(200, body))
        assertEquals("Check the file", answer.thinking)
        assertEquals("""{"say":"ok","actions":[]}""", answer.text)
    }

    @Test
    fun engineEmitsThinkingAndIgnoresDoneWhenRequested() {
        val thoughts = ArrayList<String>()
        var round = 0
        val stage = object : Stage {
            override fun plan(call: ToolCall) = Step(ActionKind.MEMORY, call.tool, "") { "ok" }.also { it.free = true }
            override fun ask(step: Step) = Decision.ACCEPT
            override fun model(messages: List<ChatMessage>): Answer = when (round++) {
                0 -> Answer("""{"say":"Editing","done":true,"actions":[{"tool":"edit_file","args":{"path":"a.kt"}}]}""", false, "Let me edit")
                else -> Answer("""{"say":"All done","actions":[]}""", false)
            }
            override fun say(text: String) {}
            override fun working(title: String) {}
            override fun think(text: String) { thoughts.add(text) }
        }
        val perms = Permissions(object : com.whatcode.settings.ValueStore {
            val m = HashMap<String, Any?>()
            override fun get(key: String) = m[key]
            override fun put(key: String, value: Any?) { if (value == null) m.remove(key) else m[key] = value }
        })
        Engine(stage, perms, trustDone = false).run("sys", "req", "host")
        assertEquals(2, round)
        assertEquals(listOf("Let me edit"), thoughts)
    }

    @Test
    fun commandsThatCanLoseWorkAreNoticed() {
        for (command in listOf("rm -rf build", "make && mv a b", "git reset --hard", "echo x > a")) {
            assertTrue(command, AgentPlan.destructive(command))
        }
        assertFalse(AgentPlan.destructive("./gradlew test"))
        assertFalse(AgentPlan.destructive("npm run format"))
    }
}
