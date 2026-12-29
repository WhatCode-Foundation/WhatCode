package com.whatcode.assistant

import com.whatcode.hosting.HostResponse
import com.whatcode.lsp.Json
import java.io.IOException

class ChatMessage(val role: String, val content: String, val imageDataUrls: List<String> = emptyList())

/** Token counts returned by a chat completion service. */
data class TokenUsage(val prompt: Int, val completion: Int) {
    val total: Int get() = prompt + completion

    operator fun plus(other: TokenUsage): TokenUsage = TokenUsage(prompt + other.prompt, completion + other.completion)
}

/** One streamed chunk from a server-sent event (`data: {...}`). */
class SseDelta(
    val text: String = "",
    val thinking: String = "",
    val finishReason: String? = null,
    val usage: TokenUsage? = null,
    val done: Boolean = false,
)

/** What the service answered. [cut] is true when it stopped because it ran out of room, so the text may end early. */
class Answer(
    val text: String,
    val cut: Boolean,
    val thinking: String = "",
    val usage: TokenUsage? = null,
)

/** The chat completion format that most services accept: how a request is written and how an answer is read. No Android here (unit tested). */
object Chat {

    private const val ACT = "act"

    /** One function that carries the reply object the instructions describe, so that [Protocol] reads both ways alike. */
    val ACT_TOOL: Map<String, Any> = mapOf(
        "type" to "function",
        "function" to mapOf(
            "name" to ACT,
            "description" to "Do things for the person. Call this whenever the reply has actions.",
            "parameters" to mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "say" to mapOf("type" to "string", "description" to "Words for the person."),
                    "actions" to mapOf(
                        "type" to "array",
                        "items" to mapOf(
                            "type" to "object",
                            "properties" to mapOf("tool" to mapOf("type" to "string"), "args" to mapOf("type" to "object")),
                            "required" to listOf("tool"),
                        ),
                    ),
                    "done" to mapOf("type" to "boolean"),
                ),
                "required" to listOf("actions"),
            ),
        ),
    )

    /** The reply object for the calls in [message], or null when it made none that can be read. */
    private fun called(message: Map<*, *>?, words: String): String? {
        val calls = message?.get("tool_calls") as? List<*> ?: return null
        var say = words
        var done = false
        val actions = ArrayList<Any?>()
        for (call in calls) {
            val function = (call as? Map<*, *>)?.get("function") as? Map<*, *> ?: continue
            val raw = function["arguments"]
            val args = (raw as? Map<*, *>)
                ?: (raw as? String)?.let { runCatching { Json.parse(it) }.getOrNull() as? Map<*, *> }
                ?: continue
            val name = function["name"] as? String ?: continue
            if (name == ACT) {
                (args["say"] as? String)?.takeIf { it.isNotBlank() }?.let { say = it }
                done = done || args["done"] == true
                actions.addAll(args["actions"] as? List<*> ?: emptyList<Any?>())
            } else {
                // Some models call a tool by its own name instead.
                actions.add(mapOf("tool" to name, "args" to args))
            }
        }
        if (actions.isEmpty() && say.isEmpty()) return null
        return Json.write(mapOf("say" to say, "actions" to actions, "done" to done))
    }

    /** The body of a request. Only the model and the messages are sent: nothing about the phone, the person or the app. */
    fun body(
        model: String,
        messages: List<ChatMessage>,
        maxTokens: Int? = null,
        stream: Boolean = false,
        extra: Map<String, Any> = emptyMap(),
    ): String {
        val base = LinkedHashMap<String, Any>()
        base["model"] = model
        base["messages"] = messages.map { m ->
            val contentValue: Any = if (m.imageDataUrls.isEmpty()) {
                m.content
            } else {
                buildList {
                    add(mapOf("type" to "text", "text" to m.content))
                    for (url in m.imageDataUrls) {
                        add(mapOf("type" to "image_url", "image_url" to mapOf("url" to url)))
                    }
                }
            }
            mapOf("role" to m.role, "content" to contentValue)
        }
        base["stream"] = stream
        if (stream) base["stream_options"] = mapOf("include_usage" to true)
        if (maxTokens != null) base["max_tokens"] = maxTokens
        base.putAll(extra)
        return Json.write(base)
    }

    /** Parses one SSE `data: ...` line. Returns null for empty lines, comments, or unreadable chunks. */
    fun parseSseLine(line: String): SseDelta? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("data:")) return null
        val payload = trimmed.removePrefix("data:").trim()
        if (payload == "[DONE]") return SseDelta(done = true)
        val parsed = runCatching { Json.parse(payload) }.getOrNull() as? Map<*, *> ?: return null
        val usage = parseUsage(parsed["usage"])
        val choice = (parsed["choices"] as? List<*>)?.firstOrNull() as? Map<*, *>
        if (choice == null) {
            return if (usage != null) SseDelta(usage = usage) else null
        }
        val delta = choice["delta"] as? Map<*, *>
        val (text, partThinking) = extractContent(delta?.get("content"))
        val fieldThinking = listOf("reasoning_content", "reasoning", "thinking")
            .mapNotNull { (delta?.get(it) as? String)?.takeIf(String::isNotEmpty) }
            .joinToString("")
        val thinking = fieldThinking + partThinking
        val finishReason = choice["finish_reason"] as? String
        return SseDelta(text = text, thinking = thinking, finishReason = finishReason, usage = usage)
    }

    /** The answer in [response], or an [IOException] with words for the person. */
    fun parse(response: HostResponse): Answer {
        val parsed = try {
            Json.parse(response.body)
        } catch (_: Json.ParseException) {
            null
        }
        if (response.status !in 200..299) throw IOException(explain(response.status, parsed))
        val root = parsed as? Map<*, *>
        val choice = (root?.get("choices") as? List<*>)?.firstOrNull() as? Map<*, *>
            ?: throw IOException("The service sent an answer that could not be read.")
        val message = choice["message"] as? Map<*, *>
        val (contentText, partThinking) = extractContent(message?.get("content"))
        val fieldThinking = listOf("reasoning_content", "reasoning", "thinking")
            .mapNotNull { (message?.get(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }
            .joinToString("\n\n")
        val thinking = listOf(fieldThinking, partThinking).filter { it.isNotEmpty() }.joinToString("\n\n")
        val text = called(message, contentText.trim()) ?: contentText.trim()
        if (text.isEmpty()) throw IOException("The service sent an empty answer.")
        return Answer(text, choice["finish_reason"] == "length", thinking, parseUsage(root["usage"]))
    }

    private fun parseUsage(raw: Any?): TokenUsage? {
        val map = raw as? Map<*, *> ?: return null
        val prompt = (map["prompt_tokens"] as? Number)?.toInt() ?: return null
        val completion = (map["completion_tokens"] as? Number)?.toInt() ?: return null
        return TokenUsage(prompt.coerceAtLeast(0), completion.coerceAtLeast(0))
    }

    /** Extracts visible text and any structured thinking/reasoning parts from message content. */
    private fun extractContent(content: Any?): Pair<String, String> = when (content) {
        is String -> content to ""
        is List<*> -> {
            val text = StringBuilder()
            val thought = StringBuilder()
            for (item in content) {
                val part = item as? Map<*, *> ?: continue
                val type = (part["type"] as? String).orEmpty().lowercase()
                val chunk = (part["text"] as? String) ?: (part["thinking"] as? String) ?: ""
                if (type == "thinking" || type == "reasoning") {
                    if (chunk.isNotEmpty()) thought.append(chunk)
                } else {
                    text.append(chunk)
                }
            }
            text.toString() to thought.toString().trim()
        }
        else -> "" to ""
    }

    /** True for HTTP status codes worth retrying briefly (rate limit or gateway errors). */
    fun isRetryableStatus(status: Int): Boolean = status == 429 || status == 502 || status == 503 || status == 504

    private fun explain(status: Int, body: Any?): String {
        val words = when (status) {
            301, 302, 307, 308 -> "The address has moved. Check it in the assistant's settings."
            400 -> "The service did not accept the request."
            401 -> "The service refused the key."
            403 -> "The service refused this. The key may lack a permission."
            404 -> "Not found. Check the address and the name of the model."
            413 -> "The text was too long for the service. Lower the most text sent in the settings."
            429 -> "Too many requests, or the quota is used up. Try again later."
            in 500..599 -> "The service had a problem (error $status). Try again later."
            else -> "The service answered with error $status."
        }
        val said = said(body)
        return if (said.isEmpty()) words else "$words\n$said"
    }

    /** The service's own words: an `error` that is a text or has a `message`. */
    private fun said(body: Any?): String {
        val map = body as? Map<*, *> ?: return ""
        val error = map["error"]
        val text = when (error) {
            is String -> error
            is Map<*, *> -> error["message"] as? String ?: ""
            else -> map["message"] as? String ?: ""
        }
        return text.trim().take(500)
    }
}
