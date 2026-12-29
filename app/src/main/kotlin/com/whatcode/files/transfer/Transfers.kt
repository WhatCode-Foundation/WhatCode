package com.whatcode.files.transfer

import com.whatcode.files.FileNames
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Copying and moving between the phone, Termux and remote servers. Each place is a [TransferStore]; [Transfers.run]
 * takes a tree from one into another. No Android here (unit tested).
 */

/** One file or folder. [size] is -1 when it is not known; [isSpecial] is a pipe, a device, a socket or a broken link. */
data class TransferItem(
    val path: String,
    val name: String,
    val isDir: Boolean,
    val size: Long = -1,
    val isLink: Boolean = false,
    val isSpecial: Boolean = false,
)

/** Where files are. Every call blocks and throws an [IOException] in words when it fails. */
interface TransferStore : Closeable {
    /** Everything in [folder]; it throws rather than give only a part of it. */
    fun list(folder: String): List<TransferItem>
    fun child(folder: String, name: String): String
    fun makeFolder(path: String)

    /** Writes the bytes of the file at [path] to [out]. */
    fun fetch(path: String, out: OutputStream, stop: () -> Boolean)

    /** Makes the file at [path] with the content of [file]. [moved] counts the bytes as they go. */
    fun put(path: String, file: File, stop: () -> Boolean, moved: (Long) -> Unit)
    fun rename(from: String, to: String)

    /** Deletes [item] with everything in it; a link is removed, never what it leads to. */
    fun delete(item: TransferItem)

    /** The file on this phone that [path] is, when it is one the app can read and write itself. */
    fun localFile(path: String): File? = null

    override fun close() {}
}

enum class TransferClash { KEEP_BOTH, REPLACE, SKIP }

/** What a transfer came to: [done] arrived, [skipped] had a taken name, [leftOut] links or special files were not copied. */
class TransferResult(val done: List<TransferItem>, val skipped: Int, val leftOut: Int, val failure: String?)

object Transfers {

    private class Node(val item: TransferItem, val children: List<Node>)

    private const val MAX_DEPTH = 64

    /** How many of [items] have their name in [folder] of [to] already. */
    fun taken(to: TransferStore, folder: String, items: List<TransferItem>): Int {
        val names = to.list(folder).mapTo(HashSet()) { it.name }
        return items.count { it.name in names }
    }

    /**
     * Puts [items] of [from] into [folder] of [to]. [same] says both are one place, and [staging] is a folder for files
     * that pass through the phone. With [move] an item is deleted at the source only when all of it arrived.
     * [progress] gets the name of the file at hand, the bytes done and the bytes in all.
     */
    fun run(
        from: TransferStore,
        to: TransferStore,
        same: Boolean,
        items: List<TransferItem>,
        folder: String,
        clash: TransferClash,
        move: Boolean,
        staging: File,
        stop: () -> Boolean = { false },
        progress: (String, Long, Long) -> Unit = { _, _, _ -> },
    ): TransferResult {
        val done = ArrayList<TransferItem>()
        var skipped = 0
        var leftOut = 0
        var bytes = 0L
        return try {
            val names = to.list(folder).associateByTo(HashMap()) { it.name }
            for (item in items) {
                check(stop)
                checkName(item.name)
                val target = to.child(folder, item.name)
                if (same && item.isDir && !item.isLink && (folder == item.path || folder.startsWith(item.path.trimEnd('/') + "/"))) {
                    throw IOException("${item.name} can't be put inside itself.")
                }
                val itself = same && target == item.path
                // Moving something to where it is changes nothing.
                if (move && itself) {
                    done.add(item)
                    continue
                }
                val there = names[item.name]
                if (there != null && clash == TransferClash.SKIP && !itself) {
                    skipped++
                    continue
                }
                val replace = there != null && clash == TransferClash.REPLACE && !itself
                if (replace && same && item.path.startsWith(target.trimEnd('/') + "/")) {
                    throw IOException("${item.name} is inside the folder it would replace.")
                }
                val name = FileNames.unique(item.name, item.isDir) { it in names }
                val dest = to.child(folder, name)
                if (move && same) {
                    to.rename(item.path, dest)
                } else {
                    val missing = intArrayOf(0)
                    val tree = plan(from, item, 0, missing, stop)
                    if (tree == null) {
                        leftOut += missing[0]
                        continue
                    }
                    val total = size(tree)
                    var copied = 0L
                    var made = false
                    try {
                        copy(from, to, tree, dest, staging, stop, { made = true }) { file, more ->
                            copied += more
                            progress(file, bytes + copied, bytes + total)
                        }
                    } catch (e: Exception) {
                        // Only what this copy made is taken away again.
                        if (made) runCatching { to.delete(TransferItem(dest, name, item.isDir)) }
                        throw e
                    }
                    bytes += total
                    leftOut += missing[0]
                    // The source stays when something in it could not come along.
                    if (move && missing[0] == 0) from.delete(item)
                }
                var at = name
                if (replace) {
                    // The new one is complete, so the old one can go and the new one take its name.
                    to.delete(there!!)
                    to.rename(dest, target)
                    at = item.name
                }
                names[at] = TransferItem(to.child(folder, at), at, item.isDir)
                done.add(item)
            }
            TransferResult(done, skipped, leftOut, null)
        } catch (e: Exception) {
            TransferResult(done, skipped, leftOut, if (stop()) "Cancelled" else e.message ?: e.javaClass.simpleName)
        }
    }

    /** What is to be copied, looked at before anything is written. Null for an item that can't be copied at all. */
    private fun plan(from: TransferStore, item: TransferItem, depth: Int, missing: IntArray, stop: () -> Boolean): Node? {
        check(stop)
        // Links to folders are not followed: they can lead anywhere, also back to where they are.
        if (item.isSpecial || (item.isLink && item.isDir)) {
            missing[0]++
            return null
        }
        if (!item.isDir) return Node(item, emptyList())
        if (depth >= MAX_DEPTH) throw IOException("The folders are nested too deep.")
        val children = from.list(item.path).mapNotNull {
            checkName(it.name)
            plan(from, it, depth + 1, missing, stop)
        }
        return Node(item, children)
    }

    private fun size(node: Node): Long =
        if (node.item.isDir) node.children.sumOf { size(it) } else node.item.size.coerceAtLeast(0)

    private fun copy(
        from: TransferStore,
        to: TransferStore,
        node: Node,
        dest: String,
        staging: File,
        stop: () -> Boolean,
        made: () -> Unit,
        moved: (String, Long) -> Unit,
    ) {
        check(stop)
        val item = node.item
        if (item.isDir) {
            to.makeFolder(dest)
            made()
            for (child in node.children) copy(from, to, child, to.child(dest, child.item.name), staging, stop, {}, moved)
            return
        }
        moved(item.name, 0)
        val source = from.localFile(item.path)
        val target = to.localFile(dest)
        if (source != null) {
            to.put(dest, source, stop) { moved(item.name, it) }
            made()
            return
        }
        // Straight into a part file when the destination is the phone, else through the staging folder.
        val part = if (target != null) File(target.path + ".wcpart") else File.createTempFile("transfer", null, staging)
        try {
            part.outputStream().use { out -> from.fetch(item.path, Counting(out, stop) { moved(item.name, it) }, stop) }
            check(stop)
            if (!item.isLink && item.size >= 0 && part.length() != item.size) {
                throw IOException("${item.name} did not arrive whole, or changed while it was copied.")
            }
            if (target != null) {
                if (!part.renameTo(target)) throw IOException("Couldn't write ${item.name}.")
            } else {
                to.put(dest, part, stop) {}
            }
            made()
        } finally {
            part.delete()
        }
    }

    /** A server must not be able to name a file so that it lands outside the folder. */
    private fun checkName(name: String) {
        if (name.isEmpty() || name == "." || name == ".." || '/' in name || '\u0000' in name) {
            throw IOException("\"$name\" is not a name that can be copied.")
        }
    }

    private fun check(stop: () -> Boolean) {
        if (stop()) throw IOException("Cancelled")
    }

    private class Counting(private val out: OutputStream, private val stop: () -> Boolean, private val moved: (Long) -> Unit) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (stop()) throw IOException("Cancelled")
            out.write(b, off, len)
            moved(len.toLong())
        }

        override fun flush() = out.flush()
    }
}
