package com.whatcode.plugins.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioCallsTest {

    private val heard = mutableListOf<String>()
    private val surface = object : AudioSurface {
        override fun speak(plugin: String, text: String): String? = null.also { heard.add(text) }
        override fun tone(name: String): String? = null.also { heard.add(name) }
        override fun stop(plugin: String) {
            heard.add("stop")
        }
    }
    private val limiter = AudioLimiter { 0L }

    private fun call(method: String, args: Map<String, Any?> = emptyMap()) = AudioCalls.run(method, args, "p", surface, limiter)

    @Test
    fun speaksPlaysAndStops() {
        assertTrue(call("audio.speak", mapOf("text" to " Done ")) is ApiResult.Ok)
        assertTrue(call("audio.tone", mapOf("name" to "success")) is ApiResult.Ok)
        assertTrue(call("audio.stop") is ApiResult.Ok)
        assertEquals(listOf("Done", "success", "stop"), heard)
    }

    @Test
    fun refusesWhatItCannotPlayAndTooMany() {
        assertTrue(call("audio.speak", mapOf("text" to "")) is ApiResult.Err)
        assertTrue(call("audio.tone", mapOf("name" to "siren")) is ApiResult.Err)
        repeat(AudioLimiter.PER_MINUTE) { call("audio.tone", mapOf("name" to "notice")) }
        assertTrue(call("audio.tone", mapOf("name" to "notice")) is ApiResult.Err)
        assertEquals(AudioLimiter.PER_MINUTE, heard.size)
    }
}
