package com.whatcode.assistant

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

    fun exact(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun alarm(context: Context, id: Long) = PendingIntent.getBroadcast(
        context, id.toInt(), Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun cancel(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(alarm(context, id))
        context.getSystemService(NotificationManager::class.java).cancel(CHANNEL, id.toInt())
    }

    /** Makes the alarms match the list. One that came due while the phone was off is shown now. */
    fun sync(context: Context) {
        val app = context.applicationContext
        val store = PersonalStore.of(app)
        val alarms = app.getSystemService(AlarmManager::class.java)
        for (todo in store.todos()) {
            val due = todo.due ?: continue
            when {
                todo.done -> cancel(app, todo.id)
                due <= System.currentTimeMillis() -> if (!todo.notified) show(app, todo.id)
                exact(app) -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, alarm(app, todo.id))
                else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, alarm(app, todo.id))
            }
        }
    }

    fun receive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1L)
        if (id < 0) sync(context) else show(context, id)
    }

    private fun show(context: Context, id: Long) {
        val store = PersonalStore.of(context)
        val todo = store.todo(id) ?: return
        if (todo.done || !allowed(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.personal_channel), NotificationManager.IMPORTANCE_HIGH),
        )
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(context.getString(R.string.personal_reminder))
            .setContentText(todo.text)
            .setStyle(Notification.BigTextStyle().bigText(todo.text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(CHANNEL, id.toInt(), notification)
        store.setNotified(id)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Reminders.receive(context, intent)
}
