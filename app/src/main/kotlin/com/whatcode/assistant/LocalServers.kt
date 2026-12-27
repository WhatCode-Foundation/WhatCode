package com.whatcode.assistant

import com.whatcode.hosting.HostHttp
import com.whatcode.hosting.HostRequest
import com.whatcode.lsp.Json
import java.io.IOException

/**
 * Finds OpenAI-compatible model servers on this phone, such as llama-server or Ollama running in the built-in Linux
 * or in Termux: both share the phone's own 127.0.0.1. No Android here (unit tested).
 */
object LocalServers {

    /** llama-server, Ollama, LM Studio and llama-cpp-python use these unless told otherwise. */
    val PORTS = listOf(8080, 11434, 1234, 8000)

    /** The most text sent to a small model, which holds far less than a large service does. */
    const val LOCAL_CHARS = 6_000

    /** A server that answered. [loading] means it is up but its model is not ready yet. */
    class Server(val address: String, val models: List<String>, val loading: Boolean = false)

    fun address(port: Int) = "http://127.0.0.1:$port/v1"

    /** The server at [address], or null when nothing there talks like one. Blocks. */
    fun probe(http: HostHttp, address: String): Server? {
        val endpoint = Endpoint.parse(address)?.takeIf { it.local } ?: return null
        val response = try {
            http.send(HostRequest("GET", endpoint.text + "/models", mapOf("Accept" to "application/json", "User-Agent" to "WhatCode")))
        } catch (_: IOException) {
            return null
        }
        val body = try {
            Json.parse(response.body) as? Map<*, *>
        } catch (_: Json.ParseException) {
            null
        } ?: return null
        // llama-server answers this while it is still reading its model.
        if (response.status == 503 && body["error"] != null) return Server(endpoint.text, emptyList(), loading = true)
        if (response.status != 200) return null
        val data = body["data"] as? List<*>
        if (data == null && body["object"] != "list") return null
        val ids = data.orEmpty().mapNotNull { (it as? Map<*, *>)?.get("id") as? String }
        // Models that only make embeddings cannot chat, so they go last.
        return Server(endpoint.text, ids.map(::modelName).distinct().sortedBy { "embed" in it.lowercase() })
    }

    /** Probes [ports] at the same time and gives what answered, in the order of [ports]. Blocks: not for the screen's thread. */
    fun scan(http: () -> HostHttp, ports: List<Int> = PORTS): List<Server> {
        val found = arrayOfNulls<Server>(ports.size)
        val threads = ports.mapIndexed { i, port -> Thread { found[i] = probe(http(), address(port)) }.apply { start() } }
        threads.forEach { it.join() }
        return found.filterNotNull()
    }

    /**
     * [id] as a name that can be saved. llama-server may name its model by the whole path of the file, which can hold
     * spaces; it serves that one model whatever is asked for.
     */
    fun modelName(id: String): String {
        if (AssistantSettings.isModel(id)) return id
        val file = id.substringAfterLast('/').filterNot { it.isWhitespace() || it < ' ' }.take(AssistantSettings.MAX_MODEL)
        return file.ifEmpty { "local-model" }
    }
}
