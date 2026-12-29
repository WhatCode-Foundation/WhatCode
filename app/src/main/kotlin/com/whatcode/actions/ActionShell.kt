package com.whatcode.actions

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/** Runs inside Shizuku, with the rights of adb. It only runs what [ActionShell] sends. */
class ActionShellService : IActionShell.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    /** The exit code on the first line, then the output. */
    override fun run(command: Array<String>): String {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val watchdog = Thread {
            if (!runCatching { process.waitFor(TIMEOUT, TimeUnit.SECONDS) }.getOrDefault(true)) process.destroyForcibly()
        }.apply { start() }
        val output = StringBuilder()
        process.inputStream.bufferedReader().use { reader ->
            val buffer = CharArray(8_192)
            while (true) {
                val size = reader.read(buffer)
                if (size < 0) break
                // Read to the end, but keep only what fits through to the app.
                if (output.length < MAX_CHARS) output.append(buffer, 0, minOf(size, MAX_CHARS - output.length))
            }
        }
        val code = process.waitFor()
        watchdog.interrupt()
        return "$code\n$output"
    }

    private companion object {
        const val TIMEOUT = 30L
        const val MAX_CHARS = 200_000
    }
}

/**
 * The optional way to control the screen and to notice notifications, messages and opened apps: through the Shizuku
 * app, so that WhatCode itself declares none of the permissions that get an installation blocked.
 */
object ActionShell {

    const val PACKAGE = "moe.shizuku.privileged.api"

    @Volatile private var shell: IActionShell? = null
    private var connected = CountDownLatch(1)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            shell = IActionShell.Stub.asInterface(binder)
            connected.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            shell = null
        }
    }

    fun running(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun ready(): Boolean =
        running() && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    /** Blocks; never call it on the main thread. */
    @Synchronized
    fun run(context: Context, vararg command: String): String {
        check(ready()) { "This needs Shizuku: start it and allow WhatCode." }
        val service = shell?.takeIf { it.asBinder().pingBinder() } ?: bind(context)
        val answer = service.run(arrayOf(*command))
        val output = answer.substringAfter('\n')
        check(answer.substringBefore('\n') == "0") { output.trim().take(300).ifEmpty { "The command failed." } }
        return output
    }

    private fun bind(context: Context): IActionShell {
        connected = CountDownLatch(1)
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        @Suppress("DEPRECATION")
        val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, ActionShellService::class.java.name))
            .daemon(false)
            .processNameSuffix("shell")
            // A new build of the app replaces the service of the old one.
            .version((info.lastUpdateTime / 1000).toInt())
        Shizuku.bindUserService(args, connection)
        connected.await(10, TimeUnit.SECONDS)
        return shell ?: error("Shizuku did not answer.")
    }
}
