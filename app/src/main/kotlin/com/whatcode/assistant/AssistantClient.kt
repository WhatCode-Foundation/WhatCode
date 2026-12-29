package com.whatcode.assistant

import com.whatcode.hosting.HostHttp
import com.whatcode.hosting.HostRequest
import com.whatcode.hosting.HttpsHostHttp
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException

/**
 * Sends one prepared request to the service the person chose and reads the answer. It does nothing at all, and sends
 * nothing, while the assistant is off or not set up. The key is put only on the request to the saved address. No
 * Android here (unit tested).
 */
class AssistantClient(private val settings: AssistantSettings, private val http: HostHttp) {

    /** Blocks until the answer comes. Throws [IOException] with words for the person. */
    fun ask(
        prepared: Prepared,
        small: Boolean = false,
        maxTokens: Int? = null,
        onRetry: (attempt: Int, max: Int, reason: String) -> Unit = { _, _, _ -> },
    ): Answer = withRetry(onRetry) {
        val request = buildRequest(prepared, small, maxTokens, stream = false, extraTools = tools(small))
        val endpoint = (if (small) settings.smallEndpoint else settings.endpoint)!!
        var response = sendSafe(request, endpoint)
        // A model that cannot stop thinking refuses the request, so it is asked again the plain way.
        // The same goes for a model that takes no tools: it then writes its actions as text, which is still read.
        if (response.status == 400 && (quickOptions(small).isNotEmpty() || tools(small).isNotEmpty())) {
            response = sendSafe(buildRequest(prepared, small, maxTokens, stream = false, quick = false), endpoint)
        }
        if (response.status == 400 && hasPictures(prepared)) {
            response = sendSafe(buildRequest(withoutPictures(prepared), small, maxTokens, stream = false, quick = false), endpoint)
        }
        if (Chat.isRetryableStatus(response.status)) {
            throw RetryableHttpException(response.status, response)
        }
        Chat.parse(response)
    }

    /** Streams tokens via SSE when supported, falling back transparently to a regular JSON answer. */
    fun askStream(
        prepared: Prepared,
        small: Boolean = false,
        maxTokens: Int? = null,
        onDelta: (text: String, thinking: String) -> Unit = { _, _ -> },
        onRetry: (attempt: Int, max: Int, reason: String) -> Unit = { _, _, _ -> },
        attempts: Int = MAX_ATTEMPTS,
    ): Answer {
        val streamHttp = http as? HttpsHostHttp ?: return ask(prepared, small, maxTokens, onRetry)
        return withRetry(onRetry, cancelled = { streamHttp.isCancelled() }, attempts = attempts) {
            val request = buildRequest(prepared, small, maxTokens, stream = true)
            val endpoint = (if (small) settings.smallEndpoint else settings.endpoint)!!
            val text = StringBuilder()
            val thinking = StringBuilder()
            var finishReason: String? = null
            var usage: TokenUsage? = null
            val read: (String) -> Unit = read@{ line ->
                val delta = Chat.parseSseLine(line) ?: return@read
                if (delta.text.isNotEmpty()) text.append(delta.text)
                if (delta.thinking.isNotEmpty()) thinking.append(delta.thinking)
                if (delta.finishReason != null) finishReason = delta.finishReason
                if (delta.usage != null) usage = delta.usage
                if (delta.text.isNotEmpty() || delta.thinking.isNotEmpty()) {
                    onDelta(text.toString(), thinking.toString())
                }
            }
            val fallback = try {
                val first = streamHttp.stream(request, read)
                val second = if (first?.status == 400 && quickOptions(small).isNotEmpty()) {
                    streamHttp.stream(buildRequest(prepared, small, maxTokens, stream = true, quick = false), read)
                } else {
                    first
                }
                if (second?.status == 400 && hasPictures(prepared)) {
                    streamHttp.stream(buildRequest(withoutPictures(prepared), small, maxTokens, stream = true, quick = false), read)
                } else {
                    second
                }
            } catch (e: ConnectException) {
                if (!endpoint.local) throw e
                throw IOException("No server is answering at ${endpoint.host}. Start it, then try again.")
            } catch (e: SocketTimeoutException) {
                if (!endpoint.local) throw e
                throw IOException("The model on this phone took too long to answer. A smaller model or less text is faster.")
            }
            if (fallback != null) {
                if (Chat.isRetryableStatus(fallback.status)) {
                    throw RetryableHttpException(fallback.status, fallback)
                }
                return@withRetry Chat.parse(fallback)
            }
            val finalText = text.toString().trim()
            if (finalText.isEmpty()) throw IOException("The service sent an empty answer.")
            Answer(finalText, finishReason == "length", thinking.toString().trim(), usage)
        }
    }

    private fun hasPictures(prepared: Prepared) = prepared.messages.any { it.imageDataUrls.isNotEmpty() }

    /** For a model that takes no pictures: the same words, and a line so that it does not answer as if it saw one. */
    private fun withoutPictures(prepared: Prepared) = Prepared(
        prepared.title,
        prepared.messages.map {
            if (it.imageDataUrls.isEmpty()) it
            else ChatMessage(it.role, it.content + "\n\n(The picture could not be sent to this model. You cannot see it.)")
        },
        prepared.notes,
        prepared.kind,
    )

    private fun buildRequest(prepared: Prepared, small: Boolean, maxTokens: Int?, stream: Boolean, quick: Boolean = true,
        extraTools: Map<String, Any> = emptyMap(),
    ): HostRequest {
        settings.missing()?.let { throw IOException(it) }
        val endpoint = (if (small) settings.smallEndpoint else settings.endpoint) ?: throw IOException("The address is not set.")
        val headers = linkedMapOf(
            "Content-Type" to "application/json",
            "Accept" to if (stream) "text/event-stream, application/json" else "application/json",
            "User-Agent" to "WhatCode",
        )
        if (!endpoint.local) headers["Authorization"] = "Bearer " + (settings.key() ?: throw IOException("The key is not set."))
        val extra = (if (quick) quickOptions(small) else emptyMap()) + (if (quick) extraTools else emptyMap())
        return HostRequest("POST", endpoint.chatUrl, headers, Chat.body(modelFor(small), prepared.messages, maxTokens, stream, extra))
    }

    /** The Assistant is offered a real function for its actions. Streamed answers and the Agent keep to text. */
    private fun tools(small: Boolean): Map<String, Any> =
        if (settings.agent || small) emptyMap() else mapOf("tools" to listOf(Chat.ACT_TOOL))

    private fun modelFor(small: Boolean) = if (small) settings.smallModel.ifEmpty { settings.model } else settings.model

    /** Only the Assistant is kept from thinking; the Agent's longer work may need it. */
    private fun quickOptions(small: Boolean): Map<String, Any> {
        val endpoint = (if (small) settings.smallEndpoint else settings.endpoint) ?: return emptyMap()
        return if (settings.agent) emptyMap() else QuickReply.options(endpoint.host, modelFor(small))
    }

    private fun sendSafe(request: HostRequest, endpoint: Endpoint) = try {
        http.send(request)
    } catch (e: ConnectException) {
        if (!endpoint.local) throw e
        throw IOException("No server is answering at ${endpoint.host}. Start it, then try again.")
    } catch (e: SocketTimeoutException) {
        if (!endpoint.local) throw e
        throw IOException("The model on this phone took too long to answer. A smaller model or less text is faster.")
    }

    private fun withRetry(
        onRetry: (attempt: Int, max: Int, reason: String) -> Unit,
        cancelled: () -> Boolean = { false },
        attempts: Int = MAX_ATTEMPTS,
        block: () -> Answer,
    ): Answer {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: RetryableHttpException) {
                attempt++
                if (attempt >= attempts || cancelled()) return Chat.parse(e.response)
                val reason = if (e.status == 429) "Rate limited" else "Server error ${e.status}"
                onRetry(attempt, attempts - 1, reason)
                sleepQuietly(BACKOFF_MS[attempt - 1], cancelled)
                if (cancelled()) throw IOException("Cancelled.")
            } catch (e: SocketTimeoutException) {
                attempt++
                if (attempt >= attempts || cancelled()) throw e
                onRetry(attempt, attempts - 1, "No reply in time")
                sleepQuietly(BACKOFF_MS[attempt - 1], cancelled)
                if (cancelled()) throw IOException("Cancelled.")
            }
        }
    }

    private fun sleepQuietly(ms: Long, cancelled: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end && !cancelled()) {
            try {
                Thread.sleep(minOf(100L, end - System.currentTimeMillis()).coerceAtLeast(1L))
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private class RetryableHttpException(val status: Int, val response: com.whatcode.hosting.HostResponse) : IOException("HTTP $status")

    companion object {
        private const val MAX_ATTEMPTS = 3
        private val BACKOFF_MS = longArrayOf(1_200L, 3_000L)
    }
}
