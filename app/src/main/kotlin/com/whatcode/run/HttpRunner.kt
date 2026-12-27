package com.whatcode.run

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Timer
import java.util.TimerTask

/** The answer to one request. [truncated] is true when the body was longer than the limit and was cut there. */
class HttpResult(
    val status: Int,
    val message: String,
    val headers: List<Pair<String, String>>,
    val body: ByteArray,
    val truncated: Boolean,
    val millis: Long,
)

class HttpFailure(message: String) : Exception(message)

/**
 * Sends one request, once. [run] blocks and is for a background thread; [cancel] may be called from any thread. The
 * whole exchange has [timeoutMs], and no more than [maxBytes] of the answer are kept. Redirects are shown, not
 * followed, so a header with a key in it never goes to another address.
 */
class HttpRunner(private val timeoutMs: Int = TIMEOUT_MS, private val maxBytes: Int = MAX_BYTES) {
    @Volatile private var connection: HttpURLConnection? = null
    @Volatile private var cancelled = false
    @Volatile private var timedOut = false

    fun cancel() {
        cancelled = true
        connection?.disconnect()
    }

    fun run(request: HttpRequest): HttpResult {
        val url = check(request.url)
        val started = System.nanoTime()
        val timer = Timer(true)
        try {
            val c = url.openConnection() as HttpURLConnection
            connection = c
            if (cancelled) throw HttpFailure("Cancelled")
            timer.schedule(object : TimerTask() {
                override fun run() {
                    timedOut = true
                    c.disconnect()
                }
            }, timeoutMs.toLong())
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.requestMethod = request.method
            for ((name, value) in request.headers) c.addRequestProperty(name, value)
            if (request.body.isNotEmpty()) {
                if (request.headers.none { it.first.equals("Content-Type", ignoreCase = true) }) {
                    val start = request.body.trimStart()
                    val type = if (start.startsWith("{") || start.startsWith("[")) "application/json" else "text/plain; charset=utf-8"
                    c.setRequestProperty("Content-Type", type)
                }
                val bytes = request.body.toByteArray(Charsets.UTF_8)
                c.doOutput = true
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val status = c.responseCode
            if (status < 0) throw HttpFailure("The server did not answer with HTTP")
            val body = ByteArrayOutputStream()
            var truncated = false
            val stream = if (status >= 400) c.errorStream else c.inputStream
            stream?.use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (cancelled || timedOut) break
                    val room = maxBytes - body.size()
                    body.write(buffer, 0, minOf(n, room))
                    if (n > room) {
                        truncated = true
                        break
                    }
                }
            }
            if (cancelled) throw HttpFailure("Cancelled")
            if (timedOut) throw HttpFailure(tooLong())
            val headers = c.headerFields.entries.filter { it.key != null }.flatMap { (k, v) -> v.map { k to it } }
            val millis = (System.nanoTime() - started) / 1_000_000
            return HttpResult(status, c.responseMessage.orEmpty(), headers, body.toByteArray(), truncated, millis)
        } catch (e: HttpFailure) {
            throw e
        } catch (e: Exception) {
            throw HttpFailure(
                when {
                    cancelled -> "Cancelled"
                    timedOut || e is java.net.SocketTimeoutException -> tooLong()
                    e is java.net.UnknownHostException -> "No server was found at ${url.host}"
                    // Only the kind of failure: a message of the platform can repeat the address or a header.
                    else -> "The request failed (${e.javaClass.simpleName})"
                },
            )
        } finally {
            timer.cancel()
            connection?.disconnect()
        }
    }

    private fun tooLong() = "No complete answer within ${timeoutMs / 1000} seconds"

    companion object {
        const val TIMEOUT_MS = 30_000
        const val MAX_BYTES = 2 * 1024 * 1024
        private val LOCAL = setOf("localhost", "127.0.0.1")

        /** The address as a URL, or why it may not be asked. */
        fun check(address: String): URL {
            val full = if ("://" in address) address else "https://$address"
            val url = runCatching { URL(full) }.getOrNull()
                ?: throw HttpFailure("This is not an address")
            when (url.protocol.lowercase()) {
                "https" -> {}
                "http" -> if (url.host.lowercase() !in LOCAL) {
                    throw HttpFailure("Plain http is allowed only to this phone (localhost or 127.0.0.1). Use https.")
                }
                else -> throw HttpFailure("Only http and https addresses can be asked")
            }
            if (url.host.isEmpty()) throw HttpFailure("This address has no host")
            return url
        }
    }
}
