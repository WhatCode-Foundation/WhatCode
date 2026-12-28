package com.whatcode.assistant

/**
 * Which models suit the Assistant: quick ones that follow tool calls without thinking first. A service only lists names,
 * so this is judged from the name. No Android here (unit tested).
 */
object ModelAdvice {

    enum class Fit { RECOMMENDED, OTHER, THINKING, NOT_CHAT }

    private val NOT_CHAT = Regex("embed|whisper|tts|transcri|speech|audio|realtime|image|dall-?e|moderation|guard|rerank|ocr")
    private val SAYS_NO_THINKING = Regex("non-?(thinking|reasoning)|no-?think")
    private val THINKING = Regex("think|reason|deepseek-r|qwq|magistral|gpt-oss|gpt-5|qwen-?3|(^|[/:_-])(o[1-9]|r1)($|[.:_-])")
    private val TOOLS = Regex(
        "gpt-4o|gpt-4\\.1|llama-?3\\.[1-9]|llama-?4|qwen-?2\\.5|mistral|ministral|haiku|flash-lite|gemini-2\\.0-flash|command-r|non-?reasoning|hermes",
    )

    fun fit(name: String): Fit {
        val low = name.lowercase()
        return when {
            NOT_CHAT.containsMatchIn(low) -> Fit.NOT_CHAT
            !SAYS_NO_THINKING.containsMatchIn(low) && THINKING.containsMatchIn(low) -> Fit.THINKING
            TOOLS.containsMatchIn(low) -> Fit.RECOMMENDED
            else -> Fit.OTHER
        }
    }

    /** [names] with the recommended ones first and the unsuited ones last; the order within each group is kept. */
    fun sorted(names: List<String>): List<String> = names.sortedBy { fit(it) }
}
