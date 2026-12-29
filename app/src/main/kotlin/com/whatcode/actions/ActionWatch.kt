package com.whatcode.actions

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Looper
import android.provider.Telephony
import android.telephony.TelephonyManager

/** "sms" triggers. */
class ActionSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        // A long message comes in parts.
        Telephony.Sms.Intents.getMessagesFromIntent(intent).orEmpty().groupBy { it.originatingAddress.orEmpty() }.forEach { (from, parts) ->
            ActionSignals.send(context, "sms", mapOf("from" to from, "text" to parts.joinToString("") { it.messageBody.orEmpty() }))
        }
    }
}

/** "call" triggers: an incoming call that rings. */
class ActionCallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        if (intent.getStringExtra(TelephonyManager.EXTRA_STATE) != TelephonyManager.EXTRA_STATE_RINGING) return
        // With the call log allowed, Android sends this twice; only one of the two has the number.
        val numbers = context.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED
        if (numbers && !intent.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)) return
        ActionSignals.send(context, "call", mapOf("from" to intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).orEmpty()))
    }
}

/** The position and the headphones, watched by [ActionListenerService] while an action waits for them. */
class ActionWatch(private val context: Context) {

    /** What was last known for each place trigger: whether the phone was there. */
    private val there = HashMap<String, Boolean>()
    private var locating = false
    private var listening = false
    private var headphones = false

    private val locations = object : LocationListener {
        override fun onLocationChanged(location: Location) = moved(location)
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = changed()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = changed()
    }

    private fun plugged(): Boolean = context.getSystemService(AudioManager::class.java)
        .getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONES }

    private fun changed() {
        val now = plugged()
        if (now == headphones) return
        headphones = now
        ActionSignals.send(context, "headphones", mapOf("state" to if (now) "connected" else "disconnected"))
    }

    private fun moved(location: Location) {
        val store = Actions.of(context)
        for (action in store.all()) {
            if (store.approved(action.name) == null) continue
            for (trigger in action.triggers.filter { it.type == "location" }) {
                val latitude = trigger.args["lat"]?.toDoubleOrNull() ?: continue
                val longitude = trigger.args["lon"]?.toDoubleOrNull() ?: continue
                val result = FloatArray(1)
                Location.distanceBetween(latitude, longitude, location.latitude, location.longitude, result)
                val key = action.name + trigger.args
                val was = there[key]
                val radius = trigger.args["radius"]?.toFloatOrNull() ?: 200f
                val now = ActionTriggers.inside(was, result[0], radius, location.accuracy)
                there[key] = now
                // The first position only says where things stand.
                if (was == null || was == now) continue
                if (now == (trigger.args["when"] != "leave")) ActionEngine.fromEvent(context, action, emptyMap())
            }
        }
    }

    fun start() {
        if (listening) return
        listening = true
        headphones = plugged()
        context.getSystemService(AudioManager::class.java).registerAudioDeviceCallback(devices, null)
    }

    fun locate(wanted: Boolean) {
        val manager = context.getSystemService(LocationManager::class.java)
        if (!wanted) {
            if (locating) manager.removeUpdates(locations)
            locating = false
            return
        }
        if (locating || context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (provider in manager.allProviders) {
                manager.requestLocationUpdates(provider, EVERY, METRES, locations, Looper.getMainLooper())
                locating = true
            }
        }
    }

    fun stop() {
        locate(false)
        if (listening) context.getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(devices)
        listening = false
    }

    companion object {
        private const val EVERY = 60_000L
        private const val METRES = 25f
        private val HEADPHONES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLE_HEADSET,
        )

        /** The last position the phone knows, or null when it knows none or may not say. */
        fun last(context: Context): Location? {
            if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
            val manager = context.getSystemService(LocationManager::class.java)
            return manager.allProviders.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
        }
    }
}
