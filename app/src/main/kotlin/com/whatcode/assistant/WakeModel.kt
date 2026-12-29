package com.whatcode.assistant

import java.io.FilterInputStream
import android.content.Context
import com.whatcode.R
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

/** The offline speech model for the wake phrase. Each language names its own in its strings. */
object WakeModel {

    private const val LIMIT = 600L * 1024 * 1024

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

    /** Downloads and unpacks the model. Takes a while, so not on the main thread. */
    fun download(context: Context) {
        val target = folder(context)
        val part = File(target.path + ".part")
        part.deleteRecursively()
        if (!part.mkdirs()) throw IOException("Could not make ${part.path}")
        val connection = URL(url(context)).openConnection() as HttpsURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 60_000
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            var total = 0L
            val size = connection.contentLengthLong
            var received = 0L
            val counted = object : FilterInputStream(connection.inputStream) {
                override fun read(): Int = super.read().also { if (it >= 0) progress = longArrayOf(++received, size) }

                override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
                    if (it > 0) {
                        received += it
                        progress = longArrayOf(received, size)
                    }
                }
            }
            val root = part.canonicalPath + File.separator
            ZipInputStream(counted.buffered()).use { zip ->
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
        } finally {
            connection.disconnect()
            part.deleteRecursively()
            progress = null
        }
    }
}
