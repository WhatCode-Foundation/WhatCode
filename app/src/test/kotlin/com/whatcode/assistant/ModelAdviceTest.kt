package com.whatcode.assistant

import com.whatcode.assistant.ModelAdvice.Fit
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelAdviceTest {

    @Test
    fun judgesByName() {
        for (name in listOf("gpt-4o-mini", "gpt-4.1-nano", "llama-3.3-70b-versatile", "mistral-small-latest", "grok-4-fast-non-reasoning")) {
            assertEquals(name, Fit.RECOMMENDED, ModelAdvice.fit(name))
        }
        for (name in listOf("o3-mini", "openai/o1", "deepseek-reasoner", "deepseek-r1:8b", "qwen3:8b", "gemini-2.0-flash-thinking-exp")) {
            assertEquals(name, Fit.THINKING, ModelAdvice.fit(name))
        }
        for (name in listOf("text-embedding-3-small", "whisper-1", "gpt-4o-mini-tts")) {
            assertEquals(name, Fit.NOT_CHAT, ModelAdvice.fit(name))
        }
        assertEquals(Fit.OTHER, ModelAdvice.fit("some-model"))
    }

    @Test
    fun putsRecommendedFirst() {
        assertEquals(
            listOf("gpt-4o-mini", "some-model", "o3", "whisper-1"),
            ModelAdvice.sorted(listOf("o3", "some-model", "whisper-1", "gpt-4o-mini")),
        )
    }
}
