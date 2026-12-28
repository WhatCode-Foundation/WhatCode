package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickReplyTest {
    private fun effort(host: String, model: String) = QuickReply.options(host, model)["reasoning_effort"]

    @Test
    fun eachServiceGetsItsOwnWords() {
        assertEquals(mapOf("reasoning" to mapOf("effort" to "none")), QuickReply.options("openrouter.ai", "qwen/qwen3"))
        assertEquals("none", effort("api.openai.com", "gpt-5.1"))
        assertEquals("minimal", effort("api.openai.com", "gpt-5-mini"))
        assertEquals("none", effort("generativelanguage.googleapis.com", "models/gemini-2.5-flash"))
        assertEquals("minimal", effort("generativelanguage.googleapis.com", "gemini-3.8-flash"))
        assertEquals("none", effort("api.groq.com", "qwen/qwen3.8-27b"))
    }

    @Test
    fun whatIsNotKnownGetsNothing() {
        assertEquals(emptyMap<String, Any>(), QuickReply.options("example.com", "gpt-5.1"))
        assertEquals(emptyMap<String, Any>(), QuickReply.options("api.openai.com", "gpt-4o"))
    }
}
