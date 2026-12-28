package com.whatcode.assistant

import java.io.File

/**
 * What a session looked like before each of its requests: the conversation, and each file as it was before the agent
 * first wrote or deleted it for that request. Changes made by commands are not kept. No Android here (unit tested).
 */
class Checkpoints(private val dir: File) {

    class Point(val number: Int, val request: String, val time: Long, val files: Int)

    private fun numbers(): List<Int> = dir.list().orEmpty().mapNotNull { it.toIntOrNull() }.sorted()

    private fun folder(number: Int) = File(dir, number.toString())

    /** Records the state before [request] and returns the number of the new checkpoint. */
    @Synchronized
    fun begin(request: String, session: String, chat: String?): Int {
        val number = (numbers().lastOrNull() ?: 0) + 1
        val at = folder(number).apply { mkdirs() }
        File(at, "request").writeText(request.take(MAX_REQUEST))
        File(at, "session").writeText(session)
        if (chat != null) File(at, "chat").writeText(chat)
        numbers().dropLast(MOST).forEach { folder(it).deleteRecursively() }
        return number
    }

    /** Keeps what [file] held before checkpoint [number]'s first change to it; null when it did not exist. */
    @Synchronized
    fun keep(number: Int, file: File, bytes: ByteArray?) {
        val at = folder(number)
        if (!at.isDirectory) return
        val names = paths(at)
        if (names.any { it.second == file.path }) return
        val next = names.size
        if (bytes != null) File(at, "$next.bytes").writeBytes(bytes)
        File(at, "$next.path").writeText(file.path)
    }

    private fun paths(at: File): List<Pair<Int, String>> = at.list().orEmpty()
        .filter { it.endsWith(".path") }
        .mapNotNull { name -> name.removeSuffix(".path").toIntOrNull()?.let { it to File(at, name).readText() } }

    /** Newest first. */
    @Synchronized
    fun list(): List<Point> = numbers().reversed().map {
        val at = folder(it)
        val request = File(at, "request")
        Point(it, runCatching { request.readText() }.getOrDefault(""), request.lastModified(), paths(at).size)
    }

    /**
     * Puts every file the agent changed from checkpoint [number] on back to what it was then. Returns how many files
     * were put back and how many could not be.
     */
    @Synchronized
    fun restoreCode(number: Int): Pair<Int, Int> {
        // The newest first, so that the oldest kept content of a file is the one that stays.
        val wanted = LinkedHashMap<String, File?>()
        for (n in numbers().filter { it >= number }.reversed()) {
            val at = folder(n)
            for ((index, path) in paths(at)) wanted[path] = File(at, "$index.bytes").takeIf { it.isFile }
        }
        var failed = 0
        for ((path, kept) in wanted) {
            val done = runCatching {
                val file = File(path)
                if (kept == null) {
                    check(!file.isFile || file.delete())
                } else {
                    file.parentFile?.mkdirs()
                    kept.copyTo(file, overwrite = true)
                }
            }
            if (done.isFailure) failed++
        }
        return (wanted.size - failed) to failed
    }

    fun session(number: Int): String? = File(folder(number), "session").takeIf { it.isFile }?.readText()

    fun chat(number: Int): String? = File(folder(number), "chat").takeIf { it.isFile }?.readText()

    private companion object {
        const val MOST = 20
        const val MAX_REQUEST = 4_000
    }
}
