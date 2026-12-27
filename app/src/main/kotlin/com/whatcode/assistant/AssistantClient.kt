package com.whatcode.assistant

import com.whatcode.hosting.HostHttp
import com.whatcode.hosting.HostRequest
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
    fun ask(prepared: Prepared, small: Boolean = false, maxTokens: Int? = null): Answer {
        settings.missing()?.let { throw IOException(it) }
        val endpoint = (if (small) settings.smallEndpoint else settings.endpoint) ?: throw IOException("The address is not set.")
        val headers = linkedMapOf(
            "Content-Type" to "application/json",
            "Accept" to "application/json",
            "User-Agent" to "WhatCode",
        )
        if (!endpoint.local) headers["Authorization"] = "Bearer " + (settings.key() ?: throw IOException("The key is not set."))
        val model = if (small) settings.smallModel.ifEmpty { settings.model } else settings.model
        val request = HostRequest("POST", endpoint.chatUrl, headers, Chat.body(model, prepared.messages, maxTokens))
        val response = try {
            http.send(request)
        } catch (e: ConnectException) {
            if (!endpoint.local) throw e
            throw IOException("No server is answering at ${endpoint.host}. Start it, then try again.")
        } catch (e: SocketTimeoutException) {
            if (!endpoint.local) throw e
            throw IOException("The model on this phone took too long to answer. A smaller model or less text is faster.")
        }
        return Chat.parse(response)
    }
}
