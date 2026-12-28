package com.whatcode.assistant

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import com.whatcode.ErrorLog

/** Holds back what needs an unlocked phone until it is unlocked. */
object LockGate {

    enum class Slot { LAUNCH, APPROVAL }

    private val waiting = Slot.values().associateWith { Waiting<() -> Unit>() }
    private var listening = false

    fun locked(context: Context) = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** Runs [action] now, or keeps it for the next unlock when the phone is locked. */
    fun run(context: Context, slot: Slot, action: () -> Unit) {
        if (!locked(context)) return action()
        val app = context.applicationContext
        val millis = assistantSettings(app).lockWaitMinutes * 60_000L
        waiting.getValue(slot).put(action, SystemClock.elapsedRealtime(), millis)
        listen(app)
    }

    fun clear(slot: Slot) = waiting.getValue(slot).clear()

    @Synchronized
    private fun listen(app: Context) {
        if (listening) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                for (held in waiting.values) {
                    val action = held.take(SystemClock.elapsedRealtime()) ?: continue
                    runCatching(action).onFailure { ErrorLog.log(app, "Doing what waited for the unlock", it) }
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(receiver, filter)
        listening = true
    }
}
