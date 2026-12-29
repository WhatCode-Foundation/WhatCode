package com.whatcode.terminal

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/** What a request to the file view came to. */
sealed class FsResult<out T> {
    class Ok<T>(val value: T) : FsResult<T>()
    class Failed(val failure: FsFailure) : FsResult<Nothing>()
}

/**
 * The first [data] bytes of a file of [size] bytes; [complete] is false when the file goes on past them. [modified] is
 * when the file was last changed, as it was when the reading began.
 */
class FsFileBytes(val data: ByteArray, val size: Long, val complete: Boolean, val modified: Long = 0)

/**
 * The app's side of the terminal server's file view: one WebSocket to `/fs`, one request at a time, all on a thread of
 * its own, so the main thread never waits for the network. Every method returns at once and calls [done] on that
 * worker thread (the caller posts to the main thread). The connection is made when the first request needs it and is
 * made again, once, if it was lost; [close] ends it, and a later request opens a new one.
 */
class FsClient(
    private val endpoint: () -> Endpoint?,
    private val maxMessage: Long = MAX_MESSAGE,
) {
    private val work = Executors.newSingleThreadExecutor { Thread(it, "termux-files").apply { isDaemon = true } }

    // Only the worker thread uses these two.
    private var socket: WebSocket? = null
    private var next = 1L

    @Volatile private var open: WebSocket? = null

    /** Where Termux lives: its home folder, its program folder and its temporary folder. */
    fun info(done: (FsResult<FsInfo>) -> Unit) = async(done) { ask("info").then(FsProtocol::info) }

    fun list(path: String, done: (FsResult<FsListing>) -> Unit) = async(done) { ask("list", path).then(FsProtocol::listing) }

    fun stat(path: String, done: (FsResult<FsStat>) -> Unit) = async(done) { ask("stat", path).then(FsProtocol::stat) }

    /**
     * The first [limit] bytes of the file at [path], fetched in pieces. Setting [cancelled] stops it between two pieces
     * (the answer is then a `cancelled` failure).
     */
    fun read(path: String, limit: Long, cancelled: AtomicBoolean, done: (FsResult<FsFileBytes>) -> Unit) =
        async(done) { readPieces(path, limit, cancelled) }

    private fun readPieces(path: String, limit: Long, cancelled: AtomicBoolean): FsResult<FsFileBytes> {
        val all = ByteArrayOutputStream()
        var offset = 0L
        var modified: Long? = null
        while (true) {
            if (cancelled.get()) return FsResult.Failed(FsFailure("cancelled", "Cancelled"))
            val want = minOf(PIECE, limit - offset)
            val piece = when (val r = ask("read", path, offset, want).then(FsProtocol::chunk)) {
                is FsResult.Failed -> return r
                is FsResult.Ok -> r.value
            }
            // Taken from the first piece, so a change made while reading is still noticed by the next save.
            if (modified == null) modified = piece.modified
            all.write(piece.data)
            offset += piece.length
            // An empty piece ends it too, so a file that shrank while it was read cannot keep this going.
            if (piece.eof || piece.length == 0 || offset >= limit) {
                return FsResult.Ok(
                    FsFileBytes(all.toByteArray(), piece.size, piece.eof || offset >= piece.size, modified ?: 0),
                )
            }
        }
    }

    /**
     * Replaces the file at [path] with [data] (see [FsSave]). [expect] is the `modified` time it had when it was
     * opened, and the save fails with `changed` if it is different now; 0 saves without looking.
     */
    fun save(path: String, data: ByteArray, expect: Long, cancelled: AtomicBoolean, done: (FsResult<FsSaved>) -> Unit) =
        async(done) {
            val token = UUID.randomUUID().toString()
            FsSave.run(
                write = { fields -> ask("write", path, fields = fields) },
                abort = { ask("abort", path, fields = mapOf("upload" to token)) },
                data = data,
                expect = expect,
                token = token,
                cancelled = cancelled,
            )
        }

    /** Writes the whole file at [path] to [out], piece by piece, however large it is. */
    fun download(path: String, out: OutputStream, stop: () -> Boolean, done: (FsResult<Unit>) -> Unit) =
        async(done) { downloadPieces(path, out, stop) }

    private fun downloadPieces(path: String, out: OutputStream, stop: () -> Boolean): FsResult<Unit> {
        var offset = 0L
        while (true) {
            if (stop()) return FsResult.Failed(FsFailure("cancelled", "Cancelled"))
            val piece = when (val r = ask("read", path, offset, PIECE).then(FsProtocol::chunk)) {
                is FsResult.Failed -> return r
                is FsResult.Ok -> r.value
            }
            try {
                out.write(piece.data)
            } catch (e: IOException) {
                return FsResult.Failed(FsFailure("failed", e.message.orEmpty()))
            }
            offset += piece.length
            if (piece.eof) return FsResult.Ok(Unit)
            if (piece.length == 0) {
                return if (offset >= piece.size) FsResult.Ok(Unit)
                else FsResult.Failed(FsFailure("failed", "The file could not be read to its end"))
            }
        }
    }

    /** Makes or replaces the file at [path] with the content of [file], through a part file as [save] does. */
    fun upload(path: String, file: File, stop: () -> Boolean, moved: (Long) -> Unit, done: (FsResult<Unit>) -> Unit) =
        async(done) { uploadPieces(path, file, stop, moved) }

    private fun uploadPieces(path: String, file: File, stop: () -> Boolean, moved: (Long) -> Unit): FsResult<Unit> {
        val token = UUID.randomUUID().toString()
        fun failed(failure: FsFailure): FsResult.Failed {
            // When it is not known whether the commit happened, nothing more is asked of the server.
            if (failure.code != "unsure") ask("abort", path, fields = mapOf("upload" to token))
            return FsResult.Failed(failure)
        }
        var offset = 0L
        try {
            file.inputStream().use { input ->
                val buffer = ByteArray(PIECE.toInt())
                while (true) {
                    if (stop()) return failed(FsFailure("cancelled", "Cancelled"))
                    val n = input.read(buffer)
                    if (n < 0) break
                    val data = Base64.getEncoder().encodeToString(buffer.copyOf(n))
                    val r = ask("write", path, fields = mapOf("data" to data, "offset" to offset, "upload" to token))
                    if (r is FsResult.Failed) return failed(r.failure)
                    offset += n
                    moved(n.toLong())
                }
            }
        } catch (e: IOException) {
            return failed(FsFailure("failed", e.message.orEmpty()))
        }
        val last = mapOf("data" to "", "offset" to offset, "upload" to token, "commit" to true, "expect" to 0L)
        return when (val r = ask("write", path, fields = last)) {
            is FsResult.Failed -> failed(r.failure)
            is FsResult.Ok -> FsResult.Ok(Unit)
        }
    }

    /** Makes an empty file, or with [dir] a folder. The answer is its path. */
    fun create(path: String, dir: Boolean, done: (FsResult<String>) -> Unit) =
        async(done) { ask("create", path, fields = mapOf("dir" to dir)).then(FsProtocol::changedPath) }

    /** Moves or renames. The answer is the path it ended up at, which differs from [dest] when both were kept. */
    fun move(path: String, dest: String, clash: FsClash, done: (FsResult<String>) -> Unit) =
        async(done) { ask("move", path, fields = mapOf("dest" to dest, "clash" to clash.word)).then(FsProtocol::changedPath) }

    fun copy(path: String, dest: String, clash: FsClash, done: (FsResult<String>) -> Unit) =
        async(done) { ask("copy", path, fields = mapOf("dest" to dest, "clash" to clash.word)).then(FsProtocol::changedPath) }

    /** Deletes for good; [trash] is the way that can be undone. */
    fun delete(path: String, done: (FsResult<String>) -> Unit) =
        async(done) { ask("delete", path).then(FsProtocol::changedPath) }

    /** Sets the permissions from octal digits such as `755`. */
    fun chmod(path: String, mode: String, done: (FsResult<String>) -> Unit) =
        async(done) { ask("chmod", path, fields = mapOf("mode" to mode)).then(FsProtocol::changedPath) }

    fun trash(path: String, done: (FsResult<FsTrashItem>) -> Unit) =
        async(done) { ask("trash", path).then(FsProtocol::trashed) }

    fun trashList(done: (FsResult<FsTrash>) -> Unit) = async(done) { ask("trashlist").then(FsProtocol::trash) }

    /** Puts a trashed item back where it was, or into the folder [dest] when one is given. */
    fun restore(item: String, dest: String, clash: FsClash, done: (FsResult<String>) -> Unit) = async(done) {
        ask("restore", fields = mapOf("item" to item, "dest" to dest, "clash" to clash.word)).then(FsProtocol::changedPath)
    }

    /** Removes one item from the Trash for good, or all of them when [item] is empty. The answer says how many went. */
    fun trashDelete(item: String, done: (FsResult<Int>) -> Unit) =
        async(done) { ask("trashdelete", fields = mapOf("item" to item)).then(FsProtocol::count) }

    /** Ends the connection, which the server then no longer counts as a client. A later request opens a new one. */
    fun close() {
        val ws = open
        open = null
        if (ws != null) Thread { runCatching { ws.close() } }.start()
    }

    /** Ends the connection and the thread, for good. */
    fun shutdown() {
        close()
        work.shutdown()
    }

    private fun <T> async(done: (FsResult<T>) -> Unit, block: () -> FsResult<T>) {
        try {
            work.execute {
                val result = try {
                    block()
                } catch (e: RuntimeException) {
                    FsResult.Failed(FsFailure("failed", e.message.orEmpty()))
                }
                done(result)
            }
        } catch (_: RejectedExecutionException) {
            done(FsResult.Failed(FsFailure("failed", "The file view was shut down")))
        }
    }

    /**
     * One request and its answer; a transport problem or an answer that says no is a failure. Worker thread only.
     * A request that must not be done twice goes on a new connection, so a dead old one cannot spoil it, and is never
     * sent again.
     */
    private fun ask(
        op: String,
        path: String = "",
        offset: Long = 0,
        length: Long = 0,
        fields: Map<String, Any?> = emptyMap(),
    ): FsResult<FsReply> {
        val repeatable = FsProtocol.safeToRepeat(op, fields)
        if (!repeatable) drop()
        var retried = false
        while (true) {
            var sent = false
            try {
                val ws = socket ?: connect()
                ws.setReadTimeout(FsProtocol.timeoutMs(op))
                val id = next++
                sent = true
                ws.sendText(FsProtocol.request(id, op, path, offset, length, fields))
                while (true) {
                    val message = ws.read() ?: throw IOException("The connection closed")
                    if (message.binary) continue
                    val reply = FsProtocol.parse(message.data.toString(Charsets.UTF_8)) ?: continue
                    if (reply.id != id) continue
                    return if (reply.ok) FsResult.Ok(reply) else FsResult.Failed(reply.failure ?: FsFailure("failed", ""))
                }
            } catch (e: WebSocketRefused) {
                drop()
                // A server with no file view answers the upgrade with "not found"; a wrong secret is "forbidden".
                val code = if (e.status == 404) "old" else "offline"
                return FsResult.Failed(FsFailure(code, e.message.orEmpty()))
            } catch (e: IOException) {
                drop()
                if (!repeatable && sent) return FsResult.Failed(FsFailure("unsure", e.message.orEmpty()))
                // A connection that sat unused may have been closed by the server: try once on a new one.
                if (!repeatable || retried || e is NoServer) return FsResult.Failed(FsFailure("offline", e.message.orEmpty()))
                retried = true
            }
        }
    }

    private class NoServer : IOException("The server is not running")

    private fun connect(): WebSocket {
        val at = endpoint() ?: throw NoServer()
        val ws = WebSocket.connect(at.port, FsProtocol.path(at.token), maxMessage = maxMessage)
        socket = ws
        open = ws
        return ws
    }

    private fun drop() {
        val ws = socket
        socket = null
        open = null
        if (ws != null) runCatching { ws.close() }
    }

    private fun <T> FsResult<FsReply>.then(parse: (FsReply) -> T?): FsResult<T> = when (this) {
        is FsResult.Failed -> this
        is FsResult.Ok -> parse(value)?.let { FsResult.Ok(it) } ?: FsResult.Failed(FsFailure("protocol", "Unreadable answer"))
    }

    companion object {
        /** A folder of 20 000 things (the most the server lists) is about 5 MB of text. */
        const val MAX_MESSAGE = 32L * 1024 * 1024

        /** The size of one piece of a file asked for; the server may give less. */
        const val PIECE = 256L * 1024
    }
}
