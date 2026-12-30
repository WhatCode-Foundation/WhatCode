package com.whatcode.assistant

import com.whatcode.ui.setPackSmallIcon
import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.whatcode.MainActivity
import com.whatcode.R

/** To-do reminders, kept as system alarms so that they arrive while the app is closed. */
object Reminders {

    private const val CHANNEL = "todo_reminders"
    private const val EXTRA_ID = "todo"
    private const val DUE = "com.whatcode.reminder.DUE"
    private const val AGAIN = "com.whatcode.reminder.AGAIN"
    private const val DONE = "com.whatcode.reminder.DONE"
    private const val SNOOZE = "com.whatcode.reminder.SNOOZE"

    fun exact(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun pending(context: Context, id: Long, action: String) = PendingIntent.getBroadcast(
        context, id.toInt(), Intent(context, ReminderReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun alarm(context: Context, at: Long, intent: PendingIntent) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        if (exact(context)) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
    }

    private fun dismiss(context: Context, id: Long) = context.getSystemService(NotificationManager::class.java).cancel(CHANNEL, id.toInt())

    fun cancel(context: Context, id: Long) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        alarms.cancel(pending(context, id, DUE))
        alarms.cancel(pending(context, id, AGAIN))
        dismiss(context, id)
    }

    /** Makes the alarms match the list. One that came due while the phone was off is shown now. */
    fun sync(context: Context) {
        val app = context.applicationContext
        for (todo in PersonalStore.of(app).todos()) {
            if (todo.done || !Tools.on(Tool.ASSISTANT)) {
                cancel(app, todo.id)
                continue
            }
            todo.snooze?.let { alarm(app, maxOf(it, System.currentTimeMillis() + 1_000), pending(app, todo.id, AGAIN)) }
            val due = todo.due ?: continue
            if (due > System.currentTimeMillis()) alarm(app, due, pending(app, todo.id, DUE))
            else if (!todo.notified) fire(app, todo.id)
        }
    }

    fun receive(context: Context, intent: Intent) {
        if (!Tools.on(Tool.ASSISTANT)) return
        val id = intent.getLongExtra(EXTRA_ID, -1L)
        val store = PersonalStore.of(context)
        when (intent.action) {
            DUE -> if (id >= 0) fire(context, id)
            AGAIN -> {
                store.snooze(id, null)
                show(context, id)
            }
            DONE -> {
                store.snooze(id, null)
                // A repeating one keeps its next time; a single one is ticked off.
                if (store.todo(id)?.repeat?.isEmpty() == true) store.setDone(id, true)
                context.getSystemService(AlarmManager::class.java).cancel(pending(context, id, AGAIN))
                dismiss(context, id)
            }
            SNOOZE -> {
                store.snooze(id, System.currentTimeMillis() + assistantSettings(context).snoozeMinutes * 60_000L)
                dismiss(context, id)
                sync(context)
            }
            else -> sync(context)
        }
    }

    /** Shows the reminder at its own time and sets the next one of a repeating to-do. */
    private fun fire(context: Context, id: Long) {
        val store = PersonalStore.of(context)
        val todo = store.todo(id) ?: return
        val due = todo.due ?: return
        if (todo.done || !show(context, id)) return
        val next = Personal.next(due, todo.repeat, System.currentTimeMillis())
        store.shown(id, next)
        if (next != null) alarm(context, next, pending(context, id, DUE))
    }

    private fun show(context: Context, id: Long): Boolean {
        val todo = PersonalStore.of(context).todo(id) ?: return false
        if (todo.done || !allowed(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.personal_channel), NotificationManager.IMPORTANCE_HIGH),
        )
        val open = PendingIntent.getActivity(context, 0, MainActivity.assistantIntent(context), PendingIntent.FLAG_IMMUTABLE)
        fun action(label: Int, name: String) =
            Notification.Action.Builder(null, context.getString(label), pending(context, id, name)).build()
        val notification = Notification.Builder(context, CHANNEL)
            .setPackSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(context.getString(R.string.personal_reminder))
            .setContentText(todo.text)
            .setStyle(Notification.BigTextStyle().bigText(todo.text))
            .setContentIntent(open)
            .addAction(action(R.string.personal_done, DONE))
            .addAction(action(R.string.personal_snooze, SNOOZE))
            .setAutoCancel(true)
            .build()
        manager.notify(CHANNEL, id.toInt(), notification)
        return true
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Reminders.receive(context, intent)
}
