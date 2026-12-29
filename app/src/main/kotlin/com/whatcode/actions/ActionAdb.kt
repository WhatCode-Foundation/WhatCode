package com.whatcode.actions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Finds the port that this phone's Wireless debugging announces for [type]. It changes each time. */
class AdbDiscovery(context: Context, private val type: String, private val found: (Int) -> Unit) {

    private val nsd = context.getSystemService(NsdManager::class.java)
    private val waiting = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    @Volatile private var stopped = false

    private val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {}
        override fun onDiscoveryStopped(serviceType: String) {}
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onServiceLost(service: NsdServiceInfo) {}
        override fun onServiceFound(service: NsdServiceInfo) {
            synchronized(waiting) { waiting.addLast(service) }
            resolveNext()
        }
    }

    /** Android resolves only one service at a time. */
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        val service = synchronized(waiting) {
            if (resolving || stopped) return
            waiting.removeFirstOrNull()?.also { resolving = true } ?: return
        }
        nsd.resolveService(service, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = done()

            override fun onServiceResolved(info: NsdServiceInfo) {
                // Other phones on the network announce the same service.
                val here = runCatching { NetworkInterface.getByInetAddress(info.host) != null }.getOrDefault(false)
                if (here && !stopped) found(info.port)
                done()
            }

            private fun done() {
                synchronized(waiting) { resolving = false }
                resolveNext()
            }
        })
    }

    fun start() = nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)

    fun stop() {
        stopped = true
        runCatching { nsd.stopServiceDiscovery(listener) }
    }
}

/**
 * WhatCode's own way to the rights of adb, on Android 11 and later: paired once with Wireless debugging, it starts
 * [ActionShellServer] there. After a restart of the phone it turns Wireless debugging on again by itself.
 */
object ActionAdb {

    private const val PAIRING = "action_adb"
    private const val RETRY = 30_000L

    @Volatile private var failed: Pair<Long, String>? = null

    val supported get() = Build.VERSION.SDK_INT >= 30

    private fun prefs(context: Context) = context.getSharedPreferences(PAIRING, Context.MODE_PRIVATE)

    fun paired(context: Context): Boolean = supported && prefs(context).getBoolean("paired", false)

    /** Blocks. */
    fun pair(context: Context, port: Int, code: String) {
        AdbClient.pair(port, code, AdbKey.of(context))
        retry()
        prefs(context).edit().putBoolean("paired", true).apply()
    }

    /** Forgets that the last start failed, after the person changed something. */
    fun retry() {
        failed = null
    }

    /** Stops the helper, if one is running. */
    fun stop(context: Context) {
        val app = context.applicationContext
        val port = prefs(app).getInt("port", 0)
        val token = prefs(app).getString("token", null) ?: return
        Thread { runCatching { ActionShellServer.call(port, token, emptyList()) } }.start()
    }

    private fun mayChangeSettings(context: Context) =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Null when Android does not let the app read it. */
    private fun isOn(context: Context): Boolean? =
        runCatching { Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1 }.getOrNull()

    /** Wireless debugging is on, and WhatCode is able to turn it off. */
    fun canTurnOff(context: Context): Boolean = supported && mayChangeSettings(context) && isOn(context) == true

    /** Wireless debugging is off and WhatCode will not turn it on, so a stopped helper cannot be started. */
    fun switchedOff(context: Context): Boolean =
        isOn(context) == false && !(ActionShell.automatic(context) && mayChangeSettings(context))

    fun turnOff(context: Context) {
        if (canTurnOff(context)) Settings.Global.putInt(context.contentResolver, "adb_wifi_enabled", 0)
    }

    /** Stops the helper and no longer uses the pairing. The phone keeps the key until the person removes it there. */
    fun forget(context: Context) {
        stop(context)
        prefs(context).edit().clear().apply()
    }

    private fun version(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime

    private fun call(context: Context, command: List<String>): ActionShellServer.Reply {
        val token = prefs(context).getString("token", null) ?: error("The helper has not been started.")
        return ActionShellServer.call(prefs(context).getInt("port", 0), token, command)
    }

    /** Whether the helper of this build answers, without starting or stopping anything. Blocks. */
    fun running(context: Context): Boolean = runCatching { call(context, listOf("true")).version == version(context) }.getOrDefault(false)

    /** Whether the helper of this build answers. An older one is asked to stop. */
    private fun alive(context: Context): Boolean {
        val reply = runCatching { call(context, listOf("true")) }.getOrNull() ?: return false
        if (reply.version == version(context)) return true
        runCatching { call(context, emptyList()) }
        return false
    }

    /** Starts the helper if it is not running. Blocks; never call it on the main thread. */
    @Synchronized
    fun ensure(context: Context) {
        if (alive(context)) return
        // A repeating trigger must not try again every few seconds.
        failed?.let { (at, why) -> if (SystemClock.elapsedRealtime() - at < RETRY) error(why) }
        try {
            start(context)
            failed = null
        } catch (e: Exception) {
            val why = "Wireless debugging: ${e.message ?: e.javaClass.simpleName}"
            failed = SystemClock.elapsedRealtime() to why
            throw IllegalStateException(why, e)
        }
    }

    fun run(context: Context, command: List<String>): ActionShellServer.Reply = call(context, command)

    private fun onWifi(context: Context): Boolean {
        val networks = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        return networks.allNetworks.any { networks.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
    }

    private fun turnOn(context: Context) {
        if (!ActionShell.automatic(context) || !mayChangeSettings(context) || isOn(context) == true) return
        Settings.Global.putInt(context.contentResolver, "adb_wifi_enabled", 1)
    }

    private fun connectPort(context: Context): Int? {
        val latch = CountDownLatch(1)
        var port: Int? = null
        val discovery = AdbDiscovery(context, "_adb-tls-connect._tcp") {
            port = it
            latch.countDown()
        }
        discovery.start()
        try {
            latch.await(8, TimeUnit.SECONDS)
        } finally {
            discovery.stop()
        }
        return port
    }

    private fun start(context: Context) {
        check(onWifi(context)) { "connect to a Wi-Fi network to start it." }
        turnOn(context)
        val adb = connectPort(context) ?: error("it is off. Turn it on in Developer options, and allow this network.")
        val random = SecureRandom()
        val token = ByteArray(32).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val port = 20_000 + random.nextInt(40_000)
        prefs(context).edit().putInt("port", port).putString("token", token).apply()
        val apk = context.applicationInfo.sourceDir
        // setsid and the sleep let it outlive the connection that started it.
        AdbClient.shell(
            adb,
            "WHATCODE_PORT=$port WHATCODE_TOKEN=$token WHATCODE_VERSION=${version(context)} CLASSPATH='$apk' " +
                "setsid app_process /system/bin --nice-name=whatcode_shell ${ActionShellServer::class.java.name} " +
                "</dev/null >/dev/null 2>&1 & sleep 1",
            AdbKey.of(context),
        )
        var tries = 0
        while (!alive(context)) {
            check(++tries < 40) { "the helper did not start." }
            Thread.sleep(250)
        }
        // With this it can turn Wireless debugging on again after a restart.
        runCatching { call(context, listOf("pm", "grant", context.packageName, Manifest.permission.WRITE_SECURE_SETTINGS)) }
    }
}
