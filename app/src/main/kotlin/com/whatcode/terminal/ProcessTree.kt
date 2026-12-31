package com.whatcode.terminal

import java.io.File
import java.util.UUID

/**
 * Ends a program together with everything it started. Destroying a process reaches only that one, so each program is
 * given a mark in its environment, which its children inherit, and every process carrying the mark is ended.
 */
object ProcessTree {

    private const val NAME = "WHATCODE_RUN"

    /** Marks [env], the environment of a program about to start, and returns the mark. */
    fun tag(env: MutableMap<String, String>): String {
        val mark = UUID.randomUUID().toString()
        env[NAME] = mark
        return mark
    }

    /** Ends every process marked [mark], looking again for those started while it was ending the others. */
    fun kill(mark: String, proc: File = File("/proc"), signal: (Int) -> Unit = { android.os.Process.killProcess(it) }) {
        val entry = "$NAME=$mark"
        repeat(3) {
            val found = proc.listFiles().orEmpty().mapNotNull { dir ->
                val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
                val env = runCatching { File(dir, "environ").readText() }.getOrNull() ?: return@mapNotNull null
                pid.takeIf { entry in env.split('\u0000') }
            }
            if (found.isEmpty()) return
            found.forEach { runCatching { signal(it) } }
        }
    }
}
