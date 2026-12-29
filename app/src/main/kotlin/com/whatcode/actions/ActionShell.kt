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
        val (code, output) = ActionCommand.run(command)
        return "$code\n$output"
    }
}

/**
 * The way to control the screen and to notice notifications, messages and opened apps with the rights of adb, so that
 * WhatCode itself declares none of the permissions that get an installation blocked. Its own pairing with Wireless
 * debugging ([ActionAdb]) comes first, the Shizuku app second.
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

    fun shizukuRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    private fun shizukuReady(): Boolean =
        shizukuRunning() && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    /** Cheap enough for the main thread: a paired helper is only started when something runs. */
    fun ready(context: Context): Boolean = ActionAdb.paired(context) || shizukuReady()

    /** Blocks; never call it on the main thread. */
    @Synchronized
    fun run(context: Context, vararg command: String): String {
        if (ActionAdb.paired(context)) {
            val helper = runCatching { ActionAdb.ensure(context) }
            if (helper.isSuccess) {
                val reply = ActionAdb.run(context, command.toList())
                return checked(reply.code.toString(), reply.output)
            }
            // Shizuku only when the helper could not be started, so that nothing runs twice.
            if (!shizukuReady()) throw helper.exceptionOrNull()!!
        }
        check(shizukuReady()) { "Connect Wireless debugging or Shizuku for actions first." }
        val service = shell?.takeIf { it.asBinder().pingBinder() } ?: bind(context)
        val answer = service.run(arrayOf(*command))
        return checked(answer.substringBefore('\n'), answer.substringAfter('\n'))
    }

    private fun checked(code: String, output: String): String {
        check(code == "0") { output.trim().take(300).ifEmpty { "The command failed." } }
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
