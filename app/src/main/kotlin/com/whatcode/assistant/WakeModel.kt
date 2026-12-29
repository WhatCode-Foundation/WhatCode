package com.whatcode.assistant

import android.content.Context
import com.whatcode.R
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URL
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

/** The offline speech model for the wake phrase. Each language names its own in its strings. */
object WakeModel {

    private const val LIMIT = 600L * 1024 * 1024

    /** How many times in a row the connection may fail without bringing anything before giving up. */
    private const val TRIES = 5

    private fun url(context: Context) = context.getString(R.string.asst_wake_model_url)

    fun folder(context: Context) = File(context.filesDir, "wake/" + url(context).substringAfterLast('/').removeSuffix(".zip"))

    fun ready(context: Context) = folder(context).isDirectory

    /** True while the model is being downloaded. */
    @Volatile
    var running = false

    /** Bytes received and the size of the download (-1 when not told), or null before the first of them. */
    @Volatile
    var progress: LongArray? = null
        private set

    /**
     * Downloads and unpacks the model. Takes a while, so not on the main thread. What has arrived is kept when the
     * connection drops, and the next try, also a later one, carries on from there.
     */
    fun download(context: Context) {
        val target = folder(context)
        val zip = File(target.path + ".zip.part")
        zip.parentFile?.mkdirs()
        try {
            fetchAll(url(context), zip)
            unpack(zip, target)
        } finally {
            progress = null
        }
    }

    private fun fetchAll(address: String, to: File) {
        var failures = 0
        while (true) {
            val had = to.length()
            try {
                if (fetch(address, to)) return
            } catch (e: Refused) {
                throw e
            } catch (e: IOException) {
                failures = if (to.length() > had) 1 else failures + 1
                if (failures >= TRIES) throw e
                Thread.sleep(2000L * failures)
            }
        }
    }

    /** An answer that asking again would not change. */
    private class Refused(message: String) : IOException(message)

    /** Adds what is still missing to [to]. True when it is whole, false to start again from the beginning. */
    private fun fetch(address: String, to: File): Boolean {
        val had = to.length()
        val connection = URL(address).openConnection() as HttpsURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 60_000
        // Compressed on the way, the length and the range would not be those of the file.
        connection.setRequestProperty("Accept-Encoding", "identity")
        if (had > 0) connection.setRequestProperty("Range", "bytes=$had-")
        try {
            val code = connection.responseCode
            if (code == 416) {
                to.delete()
                return false
            }
            if (code != 200 && code != 206) {
                if (code in 400..499) throw Refused("HTTP $code")
                throw IOException("HTTP $code")
            }
            // A server that ignores the range sends the whole file again.
            val resumed = code == 206
            var received = if (resumed) had else 0L
            val length = connection.contentLengthLong
            val size = if (length < 0) -1L else received + length
            FileOutputStream(to, resumed).use { out ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        received += read
                        if (received > LIMIT) throw Refused("The model is too large")
                        out.write(buffer, 0, read)
                        progress = longArrayOf(received, size)
                    }
                }
            }
            if (size > 0 && received < size) throw IOException("The download stopped early")
            return true
        } finally {
            connection.disconnect()
        }
    }

    private fun unpack(zipFile: File, target: File) {
        val part = File(target.path + ".part")
        part.deleteRecursively()
        if (!part.mkdirs()) throw IOException("Could not make ${part.path}")
        try {
            var total = 0L
            val root = part.canonicalPath + File.separator
            ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    // The zip holds one folder named after the model; what is inside it is kept.
                    val name = entry.name.substringAfter('/')
                    if (entry.isDirectory || name.isEmpty()) continue
                    val file = File(part, name)
                    if (!file.canonicalPath.startsWith(root)) throw IOException("Bad path in the model")
                    file.parentFile?.mkdirs()
                    file.outputStream().use { out ->
                        while (true) {
                            val read = zip.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > LIMIT) throw IOException("The model is too large")
                            out.write(buffer, 0, read)
                        }
                    }
                }
            }
            if (total == 0L || !part.renameTo(target)) throw IOException("The model could not be unpacked")
            zipFile.delete()
        } catch (e: ZipException) {
            // A broken file would fail the same way for good.
            zipFile.delete()
            throw e
        } finally {
            part.deleteRecursively()
        }
    }
}
