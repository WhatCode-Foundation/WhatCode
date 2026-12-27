package com.whatcode.plugins.api

/** Makes the sounds of plugins. */
interface AudioSurface {
    /** Reads [text] aloud. Returns why it could not, or null when it started. */
    fun speak(plugin: String, text: String): String?

    /** Plays the short sound called [name]. Returns why it could not, or null when it played. */
    fun tone(name: String): String?

    /** Plays the sound file. Returns why it could not. */
    fun play(plugin: String, file: java.io.File): String? = "Files cannot be played here."

    /** Records the microphone into [file] for at most [seconds]. Returns why it could not. */
    fun record(plugin: String, file: java.io.File, seconds: Int): String? = "Sound cannot be recorded here."

    fun stopRecording(plugin: String): String? = "Sound cannot be recorded here."

    /** Stops what [plugin] is saying, playing or recording. */
    fun stop(plugin: String)
}

/** How many sounds one plugin may make in a minute. */
class AudioLimiter(private val clock: () -> Long) {
    private val times = ArrayDeque<Long>()

    @Synchronized
    fun take(): Boolean {
        val now = clock()
        while (times.isNotEmpty() && now - times.first() >= 60_000L) times.removeFirst()
        if (times.size >= PER_MINUTE) return false
        times.addLast(now)
        return true
    }

    companion object {
        const val PER_MINUTE = 30
    }
}

/** `whatcode.audio.speak`, `tone` and `stop`. No Android here (unit tested). */
object AudioCalls {

    const val PERMISSION = "audio.play"
    const val MAX_TEXT = 1_000
    val TONES = listOf("success", "error", "notice")

    fun run(method: String, args: Any?, plugin: String, surface: AudioSurface?, limiter: AudioLimiter): ApiResult {
        val map = args as? Map<*, *> ?: emptyMap<Any, Any?>()
        if (surface == null) return ApiResult.Err(ApiError.UNAVAILABLE, "Sounds cannot be played here.")
        fun played(failure: String?) = failure?.let { ApiResult.Err(ApiError.UNAVAILABLE, it) } ?: ApiResult.Ok()
        fun tooMany() = ApiResult.Err(ApiError.QUOTA_EXCEEDED, "A plugin can make ${AudioLimiter.PER_MINUTE} sounds a minute.")
        return when (method) {
            "audio.speak" -> {
                val text = (map["text"] as? String)?.trim().orEmpty()
                if (text.isEmpty() || text.length > MAX_TEXT) return ApiResult.invalid("\"text\" is 1 to $MAX_TEXT characters.")
                if (!limiter.take()) return tooMany()
                played(surface.speak(plugin, text))
            }
            "audio.tone" -> {
                val name = map["name"] as? String
                if (name !in TONES) return ApiResult.invalid("\"name\" is one of ${TONES.joinToString()}.")
                if (!limiter.take()) return tooMany()
                played(surface.tone(name!!))
            }
            "audio.stop" -> {
                surface.stop(plugin)
                ApiResult.Ok()
            }
            else -> ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call of that name.")
        }
    }
}
