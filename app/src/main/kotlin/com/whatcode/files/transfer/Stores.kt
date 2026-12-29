package com.whatcode.files.transfer

import com.whatcode.files.FileOps
import com.whatcode.remote.RemoteClient
import com.whatcode.remote.RemoteEntry
import com.whatcode.remote.RemoteJobs
import com.whatcode.remote.RemotePaths
import com.whatcode.remote.RemoteSession
import com.whatcode.remote.Transfer
import com.whatcode.terminal.Endpoint
import com.whatcode.terminal.FsClient
import com.whatcode.terminal.FsResult
import com.whatcode.termuxfiles.TermuxPaths
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch

/** The phone's own storage. */
class PhoneStore : TransferStore {
    override fun list(folder: String): List<TransferItem> {
        val kids = File(folder).listFiles() ?: throw IOException("Couldn't read $folder.")
        return kids.map { item(it) }
    }

    override fun child(folder: String, name: String): String = File(folder, name).path

    override fun makeFolder(path: String) {
        if (!File(path).mkdir()) throw IOException("Couldn't make the folder ${File(path).name}.")
    }

    override fun fetch(path: String, out: OutputStream, stop: () -> Boolean) {
        File(path).inputStream().use { it.copyTo(out) }
    }

    override fun put(path: String, file: File, stop: () -> Boolean, moved: (Long) -> Unit) {
        val part = File("$path.wcpart")
        try {
            file.inputStream().use { input ->
                part.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (stop()) throw IOException("Cancelled")
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        moved(n.toLong())
                    }
                }
            }
            if (!part.renameTo(File(path))) throw IOException("Couldn't write ${File(path).name}.")
        } finally {
            part.delete()
        }
    }

    override fun rename(from: String, to: String) {
        if (!File(from).renameTo(File(to))) throw IOException("Couldn't rename ${File(from).name}.")
    }

    override fun delete(item: TransferItem) = FileOps.delete(File(item.path))

    override fun localFile(path: String): File = File(path)

    companion object {
        fun item(file: File): TransferItem {
            val dir = file.isDirectory
            val link = Files.isSymbolicLink(file.toPath())
            return TransferItem(file.path, file.name, dir, if (file.isFile) file.length() else -1, link, !dir && !file.isFile)
        }
    }
}

/** A server, over the app's connection to it. */
class ServerStore(private val session: RemoteSession) : TransferStore {
    override fun list(folder: String): List<TransferItem> = session.run(retry = true) { client -> client.list(folder) }.map { item(it) }

    override fun child(folder: String, name: String): String = RemotePaths.child(folder, name)

    override fun makeFolder(path: String) = session.run { it.makeFolder(path) }

    override fun fetch(path: String, out: OutputStream, stop: () -> Boolean) = session.run { it.download(path, out, transfer(stop)) }

    override fun put(path: String, file: File, stop: () -> Boolean, moved: (Long) -> Unit) = session.run { client: RemoteClient ->
        val input = object : FilterInputStream(file.inputStream()) {
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) moved(it.toLong()) }
        }
        input.use { client.upload(path, it, transfer(stop)) }
    }

    override fun rename(from: String, to: String) = session.run { it.rename(from, to) }

    override fun delete(item: TransferItem) = session.run { client ->
        // A new listing is not needed: a link is removed itself, a folder with what it holds.
        RemoteJobs.deleteTree(client, RemoteEntry(item.name, item.path, item.isDir, item.size, 0, item.isLink))
    }

    private fun transfer(stop: () -> Boolean) = object : Transfer {
        override val cancelled: Boolean get() = stop()
    }

    companion object {
        fun item(e: RemoteEntry) = TransferItem(e.path, e.name, e.isFolder, if (e.isFolder) -1 else e.size, e.isLink)
    }
}

/** Termux, through the file view of the terminal server there. */
class TermuxStore(endpoint: () -> Endpoint?) : TransferStore {
    private val client = FsClient(endpoint)

    /** Waits for the answer to one request; never call it on the main thread. */
    private fun <T> await(ask: ((FsResult<T>) -> Unit) -> Unit): T {
        val latch = CountDownLatch(1)
        var answer: FsResult<T>? = null
        ask { answer = it; latch.countDown() }
        latch.await()
        return when (val r = answer!!) {
            is FsResult.Ok -> r.value
            is FsResult.Failed -> throw IOException(r.failure.words())
        }
    }

    override fun list(folder: String): List<TransferItem> {
        val listing = await { done -> client.list(folder, done) }
        if (listing.truncated) throw IOException("$folder holds too many things to copy or move safely.")
        return listing.entries.map {
            TransferItem(
                TermuxPaths.child(listing.path, it.name), it.name, it.isDir,
                if (it.isFile && !it.isLink) it.size else -1, it.isLink, !it.isDir && !it.isFile,
            )
        }
    }

    override fun child(folder: String, name: String): String = TermuxPaths.child(folder, name)

    override fun makeFolder(path: String) {
        await<String> { client.create(path, true, it) }
    }

    override fun fetch(path: String, out: OutputStream, stop: () -> Boolean) {
        await<Unit> { client.download(path, out, { stop() }, it) }
    }

    override fun put(path: String, file: File, stop: () -> Boolean, moved: (Long) -> Unit) {
        await<Unit> { client.upload(path, file, stop, moved, it) }
    }

    override fun rename(from: String, to: String) {
        await<String> { client.move(from, to, com.whatcode.terminal.FsClash.FAIL, it) }
    }

    override fun delete(item: TransferItem) {
        await<String> { client.delete(item.path, it) }
    }

    override fun close() = client.shutdown()
}
