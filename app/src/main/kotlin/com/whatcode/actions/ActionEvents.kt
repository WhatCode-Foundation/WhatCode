package com.whatcode.actions

import com.whatcode.ui.setPackSmallIcon
import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import android.Manifest
import android.app.Notification
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import com.whatcode.R

/** Starts the approved actions that an event of the phone sets off. */
object ActionSignals {

    fun send(context: Context, type: String, event: Map<String, String>) {
        val store = Actions.of(context)
        for (action in store.all()) {
            if (store.approved(action.name) == null) continue
            if (action.triggers.any { ActionTriggers.matches(it, type, event) }) {
                // "level" and "before" are the phone's own; anything else may be written by someone else.
                ActionEngine.fromEvent(context, action, if (type == "battery") emptyMap() else event - "state")
            }
        }
    }
}

/**
 * Listens for battery, charging, Wi-Fi and Bluetooth events while an approved action waits for one. Android keeps a
 * notification up for as long as it does.
 */
class ActionListenerService : Service() {

    private var level = -1
    private var wifi: Boolean? = null
    private val watch by lazy { ActionWatch(this) }
    private val shell by lazy { ActionShellWatch(this) }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    val now = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / scale
                    val before = level
                    level = now
                    if (before >= 0 && before != now) ActionSignals.send(context, "battery", mapOf("before" to "$before", "level" to "$now"))
                }
                Intent.ACTION_POWER_CONNECTED -> ActionSignals.send(context, "charging", mapOf("state" to "on"))
                Intent.ACTION_POWER_DISCONNECTED -> ActionSignals.send(context, "charging", mapOf("state" to "off"))
                Intent.ACTION_USER_PRESENT -> ActionSignals.send(context, "unlock", emptyMap())
                BluetoothDevice.ACTION_ACL_CONNECTED -> bluetooth(context, intent, "connected")
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> bluetooth(context, intent, "disconnected")
            }
        }
    }

    private fun bluetooth(context: Context, intent: Intent, state: String) {
        @Suppress("DEPRECATION")
        val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
        val name = runCatching { device?.name }.getOrNull().orEmpty()
        ActionSignals.send(context, "bluetooth", mapOf("state" to state, "name" to name))
    }

    private val networks = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = changed(true)
        override fun onLost(network: Network) = changed(false)
    }

    private fun changed(connected: Boolean) {
        val before = wifi
        wifi = connected
        if (before != null && before != connected) {
            ActionSignals.send(this, "wifi", mapOf("state" to if (connected) "connected" else "disconnected"))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        foreground(false)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else registerReceiver(receiver, filter)
        val connectivity = getSystemService(ConnectivityManager::class.java)
        // Known from the start, so that registering does not count as connecting.
        wifi = connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        connectivity.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), networks,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val store = Actions.of(this)
        val located = store.all().any { action -> store.approved(action.name) != null && action.triggers.any { it.type == "location" } }
        foreground(located)
        watch.start()
        watch.locate(located)
        shell.watch(store.all().filter { store.approved(it.name) != null }.flatMap { action -> action.triggers.map { it.type } }.toSet())
        return START_STICKY
    }

    private fun foreground(located: Boolean) {
        val note = Notification.Builder(this, ActionPhone.channel(this))
            .setPackSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle(getString(R.string.action_listening))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT < 34) return startForeground(ID, note)
        val plain = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        // Android refuses the location type while the permission for it is missing.
        val typed = located && runCatching { startForeground(ID, note, plain or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) }.isSuccess
        if (!typed) startForeground(ID, note, plain)
    }

    override fun onDestroy() {
        watch.stop()
        shell.stop()
        runCatching { unregisterReceiver(receiver) }
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networks) }
        super.onDestroy()
    }

    companion object {
        private const val ID = 7431
        private val LISTENED = setOf("battery", "charging", "wifi", "bluetooth", "headphones", "location", "unlock", "app", "notification", "sms")

        /** Runs the service exactly while an approved action needs it. */
        fun sync(context: Context) {
            val app = context.applicationContext
            val store = Actions.of(app)
            // With Screen control off there is nothing to wait for in these.
            val off = if (ActionShell.enabled(app)) emptySet() else setOf("app", "notification", "sms")
            val needed = Tools.on(Tool.ASSISTANT) && store.all().any { action -> store.approved(action.name) != null && action.triggers.any { it.type in LISTENED - off } }
            val intent = Intent(app, ActionListenerService::class.java)
            if (!needed) {
                app.stopService(intent)
                return
            }
            // Refused when the app may not start a service right now; the next sync tries again.
            runCatching { app.startForegroundService(intent) }
        }

        fun bluetoothAllowed(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }
}
