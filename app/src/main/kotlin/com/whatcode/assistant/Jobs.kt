package com.whatcode.assistant

import com.whatcode.terminal.ProcessTree
import java.io.IOException

/**
 * Commands the agent leaves running, such as a development server. Their output is kept up to a limit, and each says
 * once that it has ended. No Android here (unit tested).
 */
class Jobs {

    private class Job(val id: Int, val command: String, val process: Process, val mark: String) {
        private val out = StringBuilder()
        /** How much of all the output was thrown away, and how much of it the model has read. */
        private var dropped = 0L
        private var read = 0L
        @Volatile var exit: Int? = null
        var told = false

        @Synchronized
        fun add(text: String) {
            out.append(text)
            if (out.length > MOST_KEPT) {
                val gone = out.length - MOST_KEPT
                out.delete(0, gone)
                dropped += gone
            }
        }

        /** What arrived since the last call. */
        @Synchronized
        fun fresh(): String {
            val from = (read - dropped).coerceAtLeast(0).toInt().coerceAtMost(out.length)
            read = dropped + out.length
            return out.substring(from)
        }

        @Synchronized
        fun end(): String = out.toString().takeLast(END_SHOWN)

        val state: String get() = exit?.let { "ended with exit code $it" } ?: "running"
    }

    private val jobs = LinkedHashMap<Int, Job>()
    private var last = 0

    /** Called, on a thread of its own, when a command ends. */
    @Volatile var ended: (Int, String) -> Unit = { _, _ -> }

    /** Starts [argv] with only [env] and returns its number. */
    @Synchronized
    fun start(command: String, argv: List<String>, env: Map<String, String>): Int {
        if (jobs.values.count { it.exit == null } >= MOST_RUNNING) {
            throw ToolError("No more than $MOST_RUNNING commands run in the background. Stop one first.")
        }
        val builder = ProcessBuilder(argv).redirectErrorStream(true)
        builder.environment().clear()
        builder.environment().putAll(env)
        val mark = ProcessTree.tag(builder.environment())
        val process = try {
            builder.start()
        } catch (e: IOException) {
            throw ToolError("Could not start: ${e.message}")
        }
        runCatching { process.outputStream.close() }
        val job = Job(++last, command, process, mark)
        jobs[job.id] = job
        Thread {
            val reader = process.inputStream.reader()
            val buffer = CharArray(4096)
            runCatching {
                while (true) {
                    val n = reader.read(buffer)
                    if (n < 0) break
                    job.add(String(buffer, 0, n))
                }
            }
            job.exit = runCatching { process.waitFor() }.getOrDefault(-1)
            if (synchronized(this) { jobs[job.id] === job }) ended(job.id, job.command)
        }.apply { isDaemon = true; start() }
        return job.id
    }

    private fun job(id: String): Job = synchronized(this) { jobs[id.trim().toIntOrNull()] }
        ?: throw ToolError("There is no background command with that number.")

    /** The new output of a command, after waiting up to [seconds] for it to end. */
    fun output(id: String, seconds: Int, stopped: () -> Boolean): String {
        val job = job(id)
        val until = System.currentTimeMillis() + seconds.coerceIn(0, MOST_WAIT) * 1000L
        while (job.exit == null && System.currentTimeMillis() < until && !stopped()) Thread.sleep(100)
        if (job.exit != null) job.told = true
        return "Command ${job.id} is ${job.state}.\n" + job.fresh().ifEmpty { "(no new output)" }
    }

    fun stop(id: String): String {
        val job = job(id)
        job.told = true
        end(job)
        return "Command ${job.id} was stopped."
    }

    /** Words about each command that ended and has not been reported. */
    @Synchronized
    fun notices(): List<String> = jobs.values.filter { it.exit != null && !it.told }.map {
        it.told = true
        "Notice from the app: background command ${it.id} (${it.command.take(200)}) ${it.state}.\n" +
            Protocol.data("End of its output", it.end())
    }

    @Synchronized
    fun stopAll() {
        jobs.values.forEach { end(it) }
        jobs.clear()
    }

    private fun end(job: Job) {
        ProcessTree.kill(job.mark)
        job.process.destroyForcibly()
    }

    private companion object {
        const val MOST_RUNNING = 5
        const val MOST_KEPT = 32_000
        const val END_SHOWN = 2_000
        const val MOST_WAIT = 120
    }
}
