package com.whatcode.assistant

import com.whatcode.terminal.ProcessTree
import com.whatcode.plugins.runtime.JsEngineFactory
import com.whatcode.plugins.runtime.JsStatus
import com.whatcode.plugins.runtime.PluginLimits
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Runs code and commands for the assistant, and can stop them from any thread. Code runs in the plugins' script engine,
 * which has no files or network and a time and memory limit. No Android here (unit tested).
 */
class Sandbox(private val engines: JsEngineFactory) {

    @Volatile private var stopper: (() -> Unit)? = null
    @Volatile var stopped = false
        private set

    fun stop() {
        stopped = true
        stopper?.invoke()
    }

    fun code(source: String): String {
        if (stopped) return "Stopped."
        val engine = engines.create(LIMITS) ?: throw ToolError("Running code is not possible on this phone.")
        engine.use {
            stopper = { it.interrupt() }
            try {
                if (stopped) return "Stopped."
                var outcome = it.prepare(PRELUDE, TIME_MS)
                if (outcome.status == JsStatus.OK) outcome = it.run("assistant.js", source, false, TIME_MS)
                val failure = if (outcome.status == JsStatus.OK) "" else "\n${outcome.status}: ${outcome.text}"
                // An engine stopped by a limit cannot be asked for what it printed.
                val printed = if (outcome.status.stopsEngine) "" else it.turn("", TIME_MS).text
                return (printed + failure).trim().ifEmpty { "(it printed nothing)" }
            } finally {
                stopper = null
            }
        }
    }

    /** Runs [argv] with only [env], and gives back what it printed, cut to a limit. */
    fun process(argv: List<String>, env: Map<String, String>, timeoutMs: Long = 60_000, keepEnd: Boolean = false): String {
        if (stopped) return "Stopped."
        val builder = ProcessBuilder(argv).redirectErrorStream(true)
        builder.environment().clear()
        builder.environment().putAll(env)
        val mark = ProcessTree.tag(builder.environment())
        val process = try {
            builder.start()
        } catch (e: IOException) {
            throw ToolError("Could not start: ${e.message}")
        }
        val end = {
            ProcessTree.kill(mark)
            process.destroyForcibly()
        }
        stopper = { end() }
        if (stopped) end()
        runCatching { process.outputStream.close() }
        val out = ByteArrayOutputStream()
        val reader = Thread {
            val buffer = ByteArray(4096)
            runCatching {
                while (true) {
                    val n = process.inputStream.read(buffer)
                    if (n < 0) break
                    synchronized(out) {
                        if (keepEnd || out.size() < MAX_OUTPUT) out.write(buffer, 0, n)
                        if (keepEnd && out.size() > 2 * MAX_OUTPUT) {
                            val last = out.toByteArray()
                            out.reset()
                            out.write(last, last.size - MAX_OUTPUT, MAX_OUTPUT)
                        }
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            val done = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!done) {
                end()
                process.waitFor(2, TimeUnit.SECONDS)
            }
            reader.join(1_000)
            val text = synchronized(out) { out.toString("UTF-8") }
            val end = when {
                stopped -> "Stopped."
                !done -> "Stopped after ${timeoutMs / 1000} seconds."
                else -> "Exit code ${process.exitValue()}."
            }
            return "$text\n$end".trim()
        } finally {
            stopper = null
        }
    }

    private companion object {
        const val TIME_MS = 5_000L
        const val MAX_OUTPUT = 16_000
        val LIMITS = PluginLimits(timeMs = 5_000, memoryMb = 32, callsPerSecond = 1)
        const val PRELUDE = "(function(){var out=[],size=0;function print(){var s=Array.prototype.map.call(arguments," +
            "function(v){try{return typeof v==='object'?JSON.stringify(v):String(v)}catch(e){return String(v)}}).join(' ');" +
            "if(size<16000){out.push(s.slice(0,16000));size+=s.length}}" +
            "globalThis.console={log:print,info:print,warn:print,error:print,debug:print};" +
            "return function(input,mode){if(mode==='message')return '';if(mode==='rejection'){print('Unhandled: '+input);return ''}" +
            "var r=out.join('\\n');out=[];size=0;return r}})()"
    }
}
