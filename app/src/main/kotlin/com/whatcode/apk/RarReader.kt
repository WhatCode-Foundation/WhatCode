package com.whatcode.apk

import java.io.File
import java.io.IOException
import java.io.InputStream

/** A password-protected RAR, which this app cannot open yet. Not a [PasswordException], so that no password is asked. */
class RarLockedException : IOException("Password-protected RAR archives aren't supported yet.")

/** The entry points of the RAR reader in rar/ (libwcrar.so). Only [RarReader] calls them. */
internal object RarNative {
    init {
        val path = System.getProperty("rar.path")
        if (path != null) System.load(path) else System.loadLibrary("wcrar")
    }

    external fun open(path: ByteArray): Long
    external fun next(handle: Long, info: LongArray): ByteArray?
    external fun read(handle: Long, buffer: ByteArray, off: Int, len: Int): Int
    external fun close(handle: Long)
}

/** RAR 4 and 5 through libarchive: read from the start, one file (not split into volumes), no passwords. Experimental. */
internal class RarReader(private val file: File) : ArchiveReader() {
    private var cached: List<ArchiveItem>? = null

    /** Calls [onItem] for each file and folder, in order, until it returns false. Links and the like are left out. */
    private fun walk(onItem: (ArchiveItem, Long) -> Boolean) {
        val info = LongArray(3)
        var handle = 0L
        try {
            handle = RarNative.open(file.absolutePath.toByteArray())
            var index = 0
            while (true) {
                val name = RarNative.next(handle, info) ?: break
                val flags = info[2].toInt()
                if (flags and SPECIAL != 0) continue
                val item = ArchiveItem(
                    index++, String(name, Charsets.UTF_8), flags and FOLDER != 0, info[0], -1L, info[1] * 1000L,
                    encrypted = flags and ENCRYPTED != 0,
                )
                if (!onItem(item, handle)) break
            }
        } catch (e: IOException) {
            // libarchive says "encrypted" or "encryption" when the names themselves are locked.
            if (e.message.orEmpty().contains("encrypt", ignoreCase = true)) throw RarLockedException()
            throw e
        } finally {
            if (handle != 0L) RarNative.close(handle)
        }
    }

    override fun list(): List<ArchiveItem> {
        cached?.let { return it }
        val out = ArrayList<ArchiveItem>()
        walk { item, _ -> out.add(item) }
        cached = out
        return out
    }

    override fun visit(wanted: Set<Int>?, onItem: (ArchiveItem, () -> InputStream) -> Boolean) {
        // Said before anything is written, so a locked archive is never half extracted.
        if (list().any { it.encrypted && (wanted == null || it.index in wanted) }) throw RarLockedException()
        walk { item, handle ->
            if (wanted != null && item.index !in wanted) return@walk true
            onItem(item) { EntryStream(handle) }
        }
    }

    override fun close() = Unit

    /** What the current entry holds; good until the next entry is read. */
    private class EntryStream(private val handle: Long) : InputStream() {
        private var closed = false

        override fun read(): Int {
            val one = ByteArray(1)
            while (true) {
                val n = read(one, 0, 1)
                if (n < 0) return -1
                if (n > 0) return one[0].toInt() and 0xFF
            }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (closed) throw IOException("Stream closed")
            return RarNative.read(handle, b, off, len)
        }

        override fun close() {
            closed = true
        }
    }

    private companion object {
        const val FOLDER = 1
        const val ENCRYPTED = 2
        const val SPECIAL = 4
    }
}
