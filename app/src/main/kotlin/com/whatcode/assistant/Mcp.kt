package com.whatcode.assistant

import com.whatcode.terminal.ProcessTree
import com.whatcode.lsp.Json
import java.io.BufferedReader
import java.io.Closeable
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** How messages reach one MCP server. */
interface McpWire : Closeable {
    /** Sends a request and returns its result. Throws [IOException] with words for the person. */
    fun request(method: String, params: Map<String, Any?>): Any?

    fun notify(method: String)
}

private const val MCP_VERSION = "2025-06-18"
private const val MCP_WAIT_MS = 60_000
private const val MCP_MOST_CHARS = 2_000_000

/** The JSON-RPC message [text] when it answers request [id]; null for anything else. */
private fun answerTo(text: String, id: Int): Map<*, *>? {
    val map = runCatching { Json.parse(text) }.getOrNull() as? Map<*, *> ?: return null
    return map.takeIf { "method" !in it && (it["id"] as? Number)?.toInt() == id }
}

private fun resultOf(answer: Map<*, *>): Any? {
    val error = answer["error"] as? Map<*, *>
    if (error != null) throw IOException("The server says: ${error["message"]}")
    return answer["result"]
}

private fun message(id: Int?, method: String, params: Map<String, Any?>?): String = Json.write(
    buildMap {
        put("jsonrpc", "2.0")
        if (id != null) put("id", id)
        put("method", method)
        if (params != null) put("params", params)
    },
)

/** A server reached over HTTP, which answers with JSON or with a stream of events. */
class McpHttp(private val url: String, private val headers: Map<String, String>) : McpWire {

    private var session: String? = null
    private var last = 0

    @Synchronized
    override fun request(method: String, params: Map<String, Any?>): Any? {
        val id = ++last
        val answer = post(message(id, method, params), id) ?: throw IOException("The server sent no answer.")
        return resultOf(answer)
    }

    @Synchronized
    override fun notify(method: String) {
        post(message(null, method, null), null)
    }

    private fun post(body: String, id: Int?): Map<*, *>? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = MCP_WAIT_MS
            connection.readTimeout = MCP_WAIT_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json, text/event-stream")
            connection.setRequestProperty("MCP-Protocol-Version", MCP_VERSION)
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            session?.let { connection.setRequestProperty("Mcp-Session-Id", it) }
            connection.outputStream.use { it.write(body.toByteArray()) }
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("The server answered $status.")
            connection.getHeaderField("Mcp-Session-Id")?.let { session = it }
            if (id == null) return null
            val events = "event-stream" in connection.contentType.orEmpty()
            return connection.inputStream.bufferedReader().use { reader ->
                if (events) readEvents(reader, id) else answerTo(readMost(reader), id)
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Reads events until the one that answers request [id]; null when the stream ends without it. */
    private fun readEvents(reader: BufferedReader, id: Int): Map<*, *>? {
        val data = StringBuilder()
        while (true) {
            val line = reader.readLine()
            if (line != null && line.startsWith("data:")) {
                if (data.length < MCP_MOST_CHARS) data.append(line.removePrefix("data:").trim())
            } else if (line.isNullOrEmpty()) {
                val answer = answerTo(data.toString(), id)
                if (answer != null || line == null) return answer
                data.setLength(0)
            }
        }
    }

    private fun readMost(reader: BufferedReader): String {
        val out = StringBuilder()
        val buffer = CharArray(8192)
        while (out.length < MCP_MOST_CHARS) {
            val n = reader.read(buffer)
            if (n < 0) break
            out.append(buffer, 0, n)
        }
        return out.toString()
    }

    override fun close() {}
}

/** A server that runs as a program and speaks over its input and output, one message to a line. */
class McpStdio(private val process: Process, private val mark: String) : McpWire {

    private val lines = LinkedBlockingQueue<String>()
    private var last = 0

    init {
        Thread {
            runCatching { process.inputStream.bufferedReader().forEachLine { lines.put(it) } }
            lines.put(END)
        }.apply { isDaemon = true; start() }
        // What it logs is read and dropped, or it would stop when the pipe is full.
        Thread {
            runCatching {
                val buffer = ByteArray(4096)
                while (process.errorStream.read(buffer) >= 0) Unit
            }
        }.apply { isDaemon = true; start() }
    }

    private fun send(text: String) {
        process.outputStream.write((text + "\n").toByteArray())
        process.outputStream.flush()
    }

    @Synchronized
    override fun request(method: String, params: Map<String, Any?>): Any? {
        val id = ++last
        send(message(id, method, params))
        val until = System.currentTimeMillis() + MCP_WAIT_MS
        while (true) {
            val line = lines.poll((until - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                ?: throw IOException("The server did not answer in time.")
            if (line === END) {
                lines.put(END)
                throw IOException("The server's program ended.")
            }
            answerTo(line, id)?.let { return resultOf(it) }
            // A question of the server's own is turned down, so that it does not wait for us.
            val asked = runCatching { Json.parse(line) }.getOrNull() as? Map<*, *>
            val theirs = asked?.get("id")
            if (theirs != null && "method" in asked) {
                val number = (theirs as? Number)?.toLong() ?: theirs
                send(
                    Json.write(
                        mapOf("jsonrpc" to "2.0", "id" to number, "error" to mapOf("code" to -32601, "message" to "Not supported")),
                    ),
                )
            }
        }
    }

    @Synchronized
    override fun notify(method: String) = send(message(null, method, null))

    override fun close() {
        ProcessTree.kill(mark)
        process.destroyForcibly()
    }

    private companion object {
        val END = String(charArrayOf('e', 'n', 'd'))
    }
}

/** One tool a server offers. [schema] is the JSON schema of its arguments. */
class McpTool(val server: String, val name: String, val description: String, val schema: Map<*, *>, val wire: McpWire) {

    val id: String get() = "$PREFIX$server/$name"

    /** As the system message lists it. */
    fun line(): String {
        val required = (schema["required"] as? List<*>).orEmpty().map { it.toString() }.toSet()
        val args = (schema["properties"] as? Map<*, *>).orEmpty().entries.joinToString { (key, value) ->
            val type = (value as? Map<*, *>)?.get("type") ?: "any"
            "$key: $type" + if (key.toString() in required) "" else " (optional)"
        }
        return "$id {$args}: ${description.replace('\n', ' ').take(300)}"
    }

    /** The arguments of [call] in the types the schema asks for. */
    fun arguments(call: ToolCall): Map<String, Any?> {
        val properties = (schema["properties"] as? Map<*, *>).orEmpty()
        val given: Map<*, *> = call.raw.ifEmpty { call.args }
        return given.entries.associate { (key, value) ->
            val type = (properties[key] as? Map<*, *>)?.get("type")
            // A model that wrote a number or a list as text.
            val read = if (value is String && type != null && type != "string") {
                runCatching { Json.parse(value) }.getOrDefault(value)
            } else {
                value
            }
            key.toString() to whole(read)
        }
    }

    /** JSON numbers are read as doubles; whole ones are sent back without a fraction. */
    private fun whole(value: Any?): Any? = when (value) {
        is Double -> if (value % 1.0 == 0.0 && value >= -9e15 && value <= 9e15) value.toLong() else value
        is List<*> -> value.map { whole(it) }
        is Map<*, *> -> value.mapValues { whole(it.value) }
        else -> value
    }

    fun call(call: ToolCall): String {
        val result = wire.request("tools/call", mapOf("name" to name, "arguments" to arguments(call))) as? Map<*, *>
            ?: throw ToolError("The server sent no result.")
        val words = (result["content"] as? List<*>).orEmpty().joinToString("\n") { part ->
            val map = part as? Map<*, *>
            map?.get("text") as? String ?: "[${map?.get("type")} content, not shown]"
        }.ifEmpty { result["structuredContent"]?.let { Json.write(it) } ?: "Done." }
        if (result["isError"] == true) throw ToolError(words)
        return words
    }

    companion object {
        const val PREFIX = "mcp:"
        private const val MOST_TOOLS = 100

        /** Shakes hands with a server and returns its tools. */
        fun list(server: String, wire: McpWire): List<McpTool> {
            wire.request(
                "initialize",
                mapOf(
                    "protocolVersion" to MCP_VERSION,
                    "capabilities" to emptyMap<String, Any>(),
                    "clientInfo" to mapOf("name" to "WhatCode", "version" to "1"),
                ),
            )
            wire.notify("notifications/initialized")
            val tools = ArrayList<McpTool>()
            var cursor: Any? = null
            do {
                val params: Map<String, Any?> = if (cursor == null) emptyMap() else mapOf("cursor" to cursor)
                val page = wire.request("tools/list", params) as? Map<*, *> ?: break
                for (entry in (page["tools"] as? List<*>).orEmpty()) {
                    val tool = entry as? Map<*, *> ?: continue
                    val name = tool["name"] as? String ?: continue
                    val schema = tool["inputSchema"] as? Map<*, *> ?: emptyMap<Any, Any>()
                    tools.add(McpTool(server, name, tool["description"] as? String ?: "", schema, wire))
                }
                cursor = page["nextCursor"]
            } while (cursor != null && tools.size < MOST_TOOLS)
            return tools.take(MOST_TOOLS)
        }
    }
}
