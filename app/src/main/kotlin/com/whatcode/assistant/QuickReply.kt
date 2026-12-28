package com.whatcode.assistant

/**
 * What to add to a request so that the model answers without thinking first, or with as little as it allows. Each
 * service words this differently, and one that is not known here gets nothing. No Android here (unit tested).
 */
object QuickReply {

    private val LATER_GPT = Regex("^gpt-(5\\.[1-9]|[6-9])")
    private val O_SERIES = Regex("^o[1-9]")

    fun options(host: String, model: String): Map<String, Any> {
        val name = model.lowercase().removePrefix("models/")
        val effort = when (host.substringBefore('/').substringBefore(':')) {
            "openrouter.ai" -> return mapOf("reasoning" to mapOf("effort" to "none"))
            "api.openai.com" -> when {
                "pro" in name || "chat" in name -> null
                LATER_GPT.containsMatchIn(name) -> "none"
                name.startsWith("gpt-5") -> "minimal"
                O_SERIES.containsMatchIn(name) -> "low"
                else -> null
            }
            "generativelanguage.googleapis.com" -> when {
                "pro" in name -> "low"
                name.startsWith("gemini-2.5") -> "none"
                name.startsWith("gemini-3") -> "minimal"
                else -> null
            }
            "api.groq.com" -> when {
                "qwen" in name -> "none"
                "gpt-oss" in name -> "low"
                else -> null
            }
            else -> null
        }
        return if (effort == null) emptyMap() else mapOf("reasoning_effort" to effort)
    }
}
