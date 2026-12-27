package com.whatcode.run

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Serves a folder over HTTP on this phone only (127.0.0.1, a port the system picks), so that a page opened in the
 * in-app web view finds its own styles, scripts and images next to it. It never leaves [root]. When [token] is
 * given, only a request that carries the cookie `wc_run=<token>` is answered, so another app on the phone cannot read
 * the folder through the port.
 *
 * With [shared], the server listens on that address instead, for other devices to reach (Share on LAN). It then needs
 * a [token], which the first request may carry in its address (`?wc_token=`) and is answered with the cookie; files
 * that tend to hold secrets ([isPrivate]) are not served, and only a few requests are answered at once.
 * No Android here (unit tested).
 */
class StaticServer(
    private val root: File,
    private val token: String? = null,
    private val shared: InetAddress? = null,
) : Closeable {

    init {
        require(shared == null || !token.isNullOrEmpty()) { "A shared server needs a token" }
    }

    private val server = ServerSocket(0, 50, shared ?: InetAddress.getByName("127.0.0.1"))
    private val open = Collections.synchronizedSet(HashSet<Socket>())
    private val pool = Executors.newCachedThreadPool { Thread(it, "static-server").apply { isDaemon = true } }
    private val base = root.canonicalFile

    @Volatile private var closed = false
    private val acceptDone = CountDownLatch(1)

    val port: Int get() = server.localPort

    init {
        pool.execute {
            try {
                while (!closed) {
                    val socket = try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }
                    if (closed) {
                        runCatching { socket.close() }
                        break
                    }
                    if (shared != null && open.size >= MAX_SHARED_REQUESTS) {
                        runCatching { socket.close() }
                        continue
                    }
                    open.add(socket)
                    runCatching { pool.execute { serve(socket) } }.onFailure { runCatching { socket.close() } }
                }
            } finally {
                acceptDone.countDown()
            }
        }
    }

    override fun close() {
        closed = true
        runCatching { server.close() }
        // Closing the sockets ends the requests that are being answered too.
        synchronized(open) { open.forEach { runCatching { it.close() } } }
        pool.shutdownNow()
        // Wait briefly so the accept thread wakes and releases the listening socket fd before close() returns.
        runCatching { acceptDone.await(1, TimeUnit.SECONDS) }
    }

    private fun serve(socket: Socket) {
        socket.use {
            it.soTimeout = 15_000
            try {
                val input = BufferedInputStream(it.getInputStream())
                val request = readHead(input) ?: return
                val out = it.getOutputStream()
                val parts = request.lineSequence().first().split(' ')
                if (parts.size < 2) return respond(out, 400, "Bad Request", "text/plain", "Bad request".toByteArray(), true)
                val head = parts[0] == "HEAD"
                val fromAddress = shared != null && token != null && addressToken(parts[1]) == token
                if (token != null && !fromAddress && !carriesToken(request, token)) {
                    return respond(out, 403, "Forbidden", "text/plain", "Forbidden".toByteArray(), head)
                }
                if (parts[0] != "GET" && !head) {
                    return respond(out, 405, "Method Not Allowed", "text/plain", "Only GET and HEAD".toByteArray(), false)
                }
                answer(out, parts[1], head, if (fromAddress) "Set-Cookie: $COOKIE=$token; Path=/; HttpOnly; SameSite=Strict\r\n" else "")
            } catch (_: IOException) {
            } finally {
                open.remove(socket)
            }
        }
    }

    private fun addressToken(target: String): String? =
        target.substringAfter('?', "").substringBefore('#').split('&')
            .firstOrNull { it.startsWith("$QUERY=") }?.substringAfter('=')

    private fun answer(out: OutputStream, target: String, head: Boolean, extra: String) {
        val file = resolve(target)
        when {
            file == null -> respond(out, 404, "Not Found", "text/plain", "Not found".toByteArray(), head)
            file.isDirectory -> {
                val index = listOf("index.html", "index.htm").map { File(file, it) }.firstOrNull { it.isFile }
                // Resolved again, so that an index that is a link to a private file is not served.
                val shown = index?.let { resolve(target.substringBefore('?').trimEnd('/') + "/" + it.name) }
                if (shown != null) send(out, shown, head, extra)
                else respond(out, 200, "OK", "text/html; charset=utf-8", listing(file, target).toByteArray(), head, extra)
            }
            else -> send(out, file, head, extra)
        }
    }

    /** True when one of the request's Cookie headers holds `wc_run=<token>`. */
    private fun carriesToken(request: String, token: String): Boolean =
        request.lineSequence().filter { it.startsWith("cookie:", ignoreCase = true) }.any { line ->
            line.substringAfter(':').split(';').any { it.trim() == "$COOKIE=$token" }
        }

    /** The file or folder a request names, or null when there is none or it lies outside the served folder. */
    internal fun resolve(target: String): File? {
        val path = try {
            URLDecoder.decode(target.substringBefore('?').substringBefore('#').replace("+", "%2B"), "UTF-8")
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (path.contains('\u0000')) return null
        val file = File(base, path.trimStart('/')).canonicalFile
        val inside = file.path == base.path || file.path.startsWith(base.path.trimEnd('/') + "/")
        if (!inside || !file.exists()) return null
        if (shared != null && file.path != base.path && file.path.removePrefix(base.path).split('/').any(::isPrivate)) return null
        return file
    }

    private fun send(out: OutputStream, file: File, head: Boolean, extra: String) {
        val length = file.length()
        out.write(header(200, "OK", mime(file.name), length, extra).toByteArray())
        if (!head) file.inputStream().use { copy(it, out) }
        out.flush()
    }

    private fun respond(out: OutputStream, code: Int, text: String, type: String, body: ByteArray, head: Boolean, extra: String = "") {
        out.write(header(code, text, type, body.size.toLong(), extra).toByteArray())
        if (!head) out.write(body)
        out.flush()
    }

    private fun header(code: Int, text: String, type: String, length: Long, extra: String) =
        "HTTP/1.1 $code $text\r\nContent-Type: $type\r\nContent-Length: $length\r\nCache-Control: no-store\r\n" +
            // The address may hold the token, so it is not passed on to other sites.
            (if (shared != null) "Referrer-Policy: no-referrer\r\n" else "") + extra + "Connection: close\r\n\r\n"

    private fun copy(input: InputStream, out: OutputStream) {
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
    }

    private fun readHead(input: InputStream): String? {
        val text = StringBuilder()
        val end = System.nanoTime() + 15_000_000_000L
        while (text.length < 16 * 1024 && System.nanoTime() < end) {
            val b = input.read()
            if (b < 0) return null
            text.append(b.toChar())
            if (text.endsWith("\r\n\r\n") || text.endsWith("\n\n")) return text.toString()
        }
        return null
    }

    private fun listing(folder: File, target: String): String {
        val shown = target.substringBefore('?').let { if (it.endsWith("/")) it else "$it/" }
        val files = (folder.listFiles() ?: emptyArray()).filter { shared == null || !isPrivate(it.name) }
        val rows = files.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) }))
            .joinToString("\n") { f ->
                val name = f.name + if (f.isDirectory) "/" else ""
                "<li><a href=\"${escape(shown)}${escape(java.net.URLEncoder.encode(f.name, "UTF-8").replace("+", "%20"))}${if (f.isDirectory) "/" else ""}\">${escape(name)}</a></li>"
            }
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>${escape(shown)}</title></head><body><h3>${escape(shown)}</h3><ul>$rows</ul></body></html>"
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    companion object {
        /** The cookie that must carry the token. */
        const val COOKIE = "wc_run"

        /** The part of a shared address that carries the token. */
        const val QUERY = "wc_token"

        private const val MAX_SHARED_REQUESTS = 32

        /** A file or folder a shared server does not hand out: hidden ones, keys and the HTTP client's variables. */
        fun isPrivate(name: String): Boolean {
            val lower = name.lowercase(Locale.ROOT)
            return lower.startsWith(".") || lower.startsWith("http-client") && lower.endsWith(".env.json") ||
                listOf(".pem", ".key", ".jks", ".keystore", ".p12").any { lower.endsWith(it) }
        }

        private val TYPES = mapOf(
            "html" to "text/html; charset=utf-8", "htm" to "text/html; charset=utf-8", "css" to "text/css; charset=utf-8",
            "js" to "text/javascript; charset=utf-8", "mjs" to "text/javascript; charset=utf-8",
            "json" to "application/json; charset=utf-8", "map" to "application/json; charset=utf-8",
            "svg" to "image/svg+xml", "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg",
            "gif" to "image/gif", "webp" to "image/webp", "ico" to "image/x-icon", "avif" to "image/avif",
            "txt" to "text/plain; charset=utf-8", "md" to "text/plain; charset=utf-8", "xml" to "application/xml; charset=utf-8",
            "wasm" to "application/wasm", "woff" to "font/woff", "woff2" to "font/woff2", "ttf" to "font/ttf", "otf" to "font/otf",
            "mp3" to "audio/mpeg", "wav" to "audio/wav", "ogg" to "audio/ogg", "mp4" to "video/mp4", "webm" to "video/webm",
            "pdf" to "application/pdf",
        )

        fun mime(name: String): String = TYPES[name.substringAfterLast('.', "").lowercase(Locale.ROOT)] ?: "application/octet-stream"
    }
}
