package com.whatcode.hosting

import com.whatcode.assistant.Endpoint
import android.content.Context
import com.whatcode.remote.KeystoreLock
import com.whatcode.remote.RemoteStore
import com.whatcode.settings.ValueStore
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/** One saved file of the app as a [ValueStore]: a Boolean is kept as one, an Int as an Int, anything else as text. */
fun savedValues(context: Context, file: String): ValueStore {
    val prefs = context.applicationContext.getSharedPreferences(file, Context.MODE_PRIVATE)
    return object : ValueStore {
        override fun get(key: String): Any? = prefs.all[key]
        override fun put(key: String, value: Any?) {
            val e = prefs.edit()
            when (value) {
                null -> e.remove(key)
                is Boolean -> e.putBoolean(key, value)
                is Int -> e.putInt(key, value)
                else -> e.putString(key, value.toString())
            }
            e.apply()
        }
    }
}

/** The saved choices, with the tokens in the file that is left out of every backup and locked in the Android Keystore. */
fun hostSettings(context: Context): HostSettings =
    HostSettings(savedValues(context, HostSettings.FILE), savedValues(context, RemoteStore.PRIVATE_FILE), KeystoreLock())

/**
 * Requests over https. Redirects are not followed, so that a token never goes to an address it was not meant for.
 * [readTimeoutMs] is how long to wait for an answer; [cancel] ends a request that is waiting.
 */
class HttpsHostHttp(
    private val readTimeoutMs: Int = TIMEOUT_MS,
    /** Also allows plain http to a server on this phone, for the assistant's local models. */
    private val loopbackHttp: Boolean = false,
) : HostHttp {

    @Volatile private var live: HttpURLConnection? = null
    @Volatile private var cancelled = false

    /** Ends the request that is running, if any: its [send] or [stream] then throws. */
    fun cancel() {
        cancelled = true
        live?.disconnect()
    }

    fun isCancelled(): Boolean = cancelled

    private fun open(request: HostRequest): HttpURLConnection {
        val local = loopbackHttp && Endpoint.parse(request.url)?.local == true
        if (!local && !request.url.startsWith("https://")) throw IOException("Only https is used.")
        val url = URL(request.url)
        // A request to this phone must not leave it through a proxy.
        val c = (if (local) url.openConnection(Proxy.NO_PROXY) else url.openConnection()) as HttpURLConnection
        live = c
        c.instanceFollowRedirects = false
        c.connectTimeout = TIMEOUT_MS
        c.readTimeout = readTimeoutMs
        c.requestMethod = request.method
        for ((name, value) in request.headers) c.setRequestProperty(name, value)
        if (request.body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(request.body.toByteArray(Charsets.UTF_8)) }
        }
        return c
    }

    /**
     * Streams a response line by line when the server returns `text/event-stream`.
     * Returns null if streaming succeeded; otherwise returns the complete [HostResponse] for fallback parsing.
     */
    fun stream(request: HostRequest, onLine: (String) -> Unit): HostResponse? {
        val c = open(request)
        try {
            val status = c.responseCode
            val contentType = c.contentType.orEmpty().lowercase()
            if (status in 200..299 && "text/event-stream" in contentType) {
                val reader = c.inputStream.bufferedReader(Charsets.UTF_8)
                reader.use {
                    var bytes = 0
                    while (!cancelled) {
                        val line = it.readLine() ?: break
                        bytes += line.length
                        if (bytes > MAX_BYTES) throw IOException("The streamed answer is too large.")
                        onLine(line)
                    }
                }
                return null
            }
            val stream = if (status >= 400) c.errorStream else c.inputStream
            val out = ByteArrayOutputStream()
            stream?.use {
                val buffer = ByteArray(8192)
                while (true) {
                    val n = it.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > MAX_BYTES) throw IOException("The answer is too large.")
                }
            }
            return HostResponse(status, out.toString("UTF-8"))
        } finally {
            live = null
            c.disconnect()
        }
    }

    override fun send(request: HostRequest): HostResponse {
        val c = open(request)
        try {
            val status = c.responseCode
            val stream = if (status >= 400) c.errorStream else c.inputStream
            val out = ByteArrayOutputStream()
            stream?.use {
                val buffer = ByteArray(8192)
                while (true) {
                    val n = it.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > MAX_BYTES) throw IOException("The answer is too large.")
                }
            }
            return HostResponse(status, out.toString("UTF-8"), c.getHeaderField("Location"))
        } finally {
            live = null
            c.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 20_000
        const val MAX_BYTES = 4_000_000
    }
}
