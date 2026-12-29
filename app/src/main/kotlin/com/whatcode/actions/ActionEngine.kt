package com.whatcode.actions

import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.whatcode.R
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Runs actions on their own threads, one run of an action at a time. */
object ActionEngine {

    private val running = ConcurrentHashMap<String, AtomicBoolean>()
    private val last = ConcurrentHashMap<String, Long>()

    val busy: Boolean get() = running.isNotEmpty()

    fun running(name: String): Boolean = running.containsKey(name.lowercase())

    fun stop(name: String) {
        running[name.lowercase()]?.set(true)
    }

    fun stopAll() = running.values.forEach { it.set(true) }

    /** An event that keeps coming starts its action at most once in the time set for it. */
    fun fromEvent(context: Context, action: Action, given: Map<String, String>) {
        val key = action.name.lowercase()
        val now = System.currentTimeMillis()
        if (now - (last[key] ?: 0L) < TweakSettings(context)[Tweaks.ACTION_COOLDOWN] * 1000L) return
        last[key] = now
        startTriggered(context, action, given)
    }

    /** A run that a trigger set off; a one-time action is deleted as it starts. */
    fun startTriggered(context: Context, action: Action, given: Map<String, String> = emptyMap()) {
        if (!Tools.on(Tool.ASSISTANT)) return
        if (action.once) Actions.of(context).delete(action.name)
        start(context, action, given)
    }

    /** [before] is for a test run: it is asked before each block, on the run's thread. */
    fun start(context: Context, action: Action, given: Map<String, String> = emptyMap(), before: ((String) -> Boolean)? = null) {
        val app = context.applicationContext
        val key = action.name.lowercase()
        val flag = AtomicBoolean(false)
        if (running.putIfAbsent(key, flag) != null) return
        ActionService.showRun(app, action.name)
        Thread {
            try {
                val saved = TweakSettings(app)
                val limits = ActionLimits(saved[Tweaks.ACTION_STEPS], saved[Tweaks.ACTION_LOOPS], saved[Tweaks.ACTION_DEPTH], saved[Tweaks.ACTION_WAIT])
                val result = ActionRunner(ActionPhone(app, flag::get, before), limits).run(action, given)
                Actions.of(app).record(System.currentTimeMillis(), action.name, result)
                if (!result.ok) ActionPhone.notify(app, action.name + ": " + result.log.lastOrNull().orEmpty())
                if (before != null) Handler(Looper.getMainLooper()).post {
                    Toast.makeText(app, app.getString(R.string.action_test_done, result.log.lastOrNull().orEmpty()), Toast.LENGTH_LONG).show()
                }
            } finally {
                running.remove(key)
                ActionService.hideRun(app, action.name)
            }
        }.start()
    }
}
