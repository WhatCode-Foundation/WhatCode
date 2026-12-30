package com.whatcode.actions

import com.whatcode.ui.setPackSmallIcon
import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.whatcode.R

/** The notification of each run, with its Stop button. */
object ActionService {

    private const val TAG = "action_run"

    fun showRun(context: Context, name: String) {
        val stop = PendingIntent.getBroadcast(
            context, name.hashCode(), Intent(context, ActionReceiver::class.java).setAction(ActionReceiver.STOP).putExtra(ActionReceiver.NAME, name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val note = Notification.Builder(context, ActionPhone.channel(context))
            .setPackSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle(context.getString(R.string.action_running, name))
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.action_stop), stop).build())
            .build()
        context.getSystemService(NotificationManager::class.java).notify(TAG, name.hashCode(), note)
    }

    fun hideRun(context: Context, name: String) = context.getSystemService(NotificationManager::class.java).cancel(TAG, name.hashCode())
}

/** Time triggers, kept as system alarms. */
object ActionAlarms {

    private fun intent(context: Context, name: String) = PendingIntent.getBroadcast(
        context, name.lowercase().hashCode(),
        Intent(context, ActionReceiver::class.java).setAction(ActionReceiver.TIME).setData(android.net.Uri.fromParts("action", name.lowercase(), null)).putExtra(ActionReceiver.NAME, name),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Makes the alarms match the approved actions. */
    fun sync(context: Context) {
        val app = context.applicationContext
        val alarms = app.getSystemService(AlarmManager::class.java)
        val prefs = app.getSharedPreferences("actions", Context.MODE_PRIVATE)
        prefs.getStringSet("alarms", emptySet()).orEmpty().forEach { alarms.cancel(intent(app, it)) }
        if (!Tools.on(Tool.ASSISTANT)) {
            prefs.edit().remove("alarms").apply()
            ActionListenerService.sync(app)
            return
        }
        val store = Actions.of(app)
        val set = HashSet<String>()
        val now = System.currentTimeMillis()
        for (action in store.all()) {
            if (store.approved(action.name) == null) continue
            // A one-time action whose moment passed while the phone was off runs now.
            val missed = action.once && action.triggers.any { it.type == "at" && ActionTriggers.moment(it.args["at"].orEmpty())?.let { t -> t <= now } == true }
            if (missed) {
                ActionEngine.startTriggered(app, action)
                continue
            }
            val at = action.triggers.mapNotNull {
                when (it.type) {
                    "time" -> ActionTriggers.nextTime(it.args["at"].orEmpty(), it.args["days"].orEmpty(), now)
                    "at" -> ActionTriggers.moment(it.args["at"].orEmpty())?.takeIf { t -> t > now }
                    "sun" -> ActionSun.next(it.args, now)
                    else -> null
                }
            }.minOrNull() ?: continue
            val pending = intent(app, action.name)
            if (android.os.Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
            set.add(action.name)
        }
        prefs.edit().putStringSet("alarms", set).apply()
        ActionListenerService.sync(app)
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val name = intent.getStringExtra(NAME).orEmpty()
        when (intent.action) {
            STOP -> ActionEngine.stop(name)
            ANSWER -> ActionPrompt.answer(intent.getIntExtra(ID, 0), intent.getBooleanExtra(YES, false))
            REPLY -> ActionPrompt.reply(
                intent.getIntExtra(ID, 0), android.app.RemoteInput.getResultsFromIntent(intent)?.getCharSequence(TEXT)?.toString().orEmpty(),
            )
            Intent.ACTION_BOOT_COMPLETED -> {
                ActionSignals.send(context, "boot", emptyMap())
                ActionAlarms.sync(context)
            }
            TIME -> {
                Actions.of(context).approved(name)?.let { ActionEngine.startTriggered(context, it) }
                ActionAlarms.sync(context)
            }
            else -> ActionAlarms.sync(context)
        }
    }

    companion object {
        const val NAME = "name"
        const val ID = "id"
        const val YES = "yes"
        const val ANSWER = "com.whatcode.action.ANSWER"
        const val STOP = "com.whatcode.action.STOP"
        const val TIME = "com.whatcode.action.TIME"
        const val REPLY = "com.whatcode.action.REPLY"
        const val TEXT = "text"
    }
}
