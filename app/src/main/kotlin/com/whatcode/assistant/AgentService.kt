package com.whatcode.assistant

import com.whatcode.ui.setPackSmallIcon
import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.whatcode.ErrorLog
import com.whatcode.MainActivity
import com.whatcode.R

/**
 * Keeps the app and the processor awake while the agent works, so that leaving the app does not stop the task. The
 * notification says what it does, and a second one tells when it needs the person or has finished.
 */
class AgentService : Service() {

    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        channels(this)
        val note = notification(this, ONGOING, getString(R.string.agent_bg_working), AgentRun.working.orEmpty())
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID, note)
        }
        if (lock == null) {
            lock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "whatcode:agent").apply { acquire(MAX_AWAKE_MS) }
        }
        up = true
        if (AgentRun.working == null) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        up = false
        lock?.let { if (it.isHeld) it.release() }
        lock = null
        super.onDestroy()
    }

    companion object {
        private const val ID = 61
        private const val NOTICE_ID = 62
        private const val ONGOING = "agent"
        private const val NOTICE = "agent_notice"
        private const val MAX_AWAKE_MS = 2 * 60 * 60 * 1000L
        private const val REQ_NOTIFICATIONS = 4103

        private var up = false
        private var shown = ""
        private var told = false

        /** A task starts, while the app is on screen. Main thread. */
        fun start(context: Context) {
            val activity = Assistant.activity()
            if (Build.VERSION.SDK_INT >= 33 && activity != null &&
                activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }
            shown = ""
            told = false
            context.getSystemService(NotificationManager::class.java).cancel(NOTICE_ID)
            runCatching { context.startForegroundService(Intent(context, AgentService::class.java)) }
                .onFailure { ErrorLog.log(context, "Keeping the agent running", it) }
        }

        /** Something about the task changed. Main thread. */
        fun sync(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val working = AgentRun.working
            if (working == null) {
                if (up) {
                    if (!visible()) tell(context, R.string.agent_bg_finished, AgentRun.lastError.orEmpty())
                    up = false
                    context.stopService(Intent(context, AgentService::class.java))
                }
                return
            }
            val waiting = AgentRun.pending != null || AgentRun.asking != null
            if (waiting && !told && !visible()) {
                told = true
                tell(context, R.string.agent_bg_needs_you, AgentRun.pending?.step?.title ?: AgentRun.asking?.current?.text.orEmpty())
            }
            if (!waiting) {
                told = false
                manager.cancel(NOTICE_ID)
            }
            if (up && working != shown) {
                shown = working
                manager.notify(ID, notification(context, ONGOING, context.getString(R.string.agent_bg_working), working))
            }
        }

        private fun visible(): Boolean {
            val state = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(state)
            return state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }

        private fun tell(context: Context, title: Int, text: String) {
            channels(context)
            context.getSystemService(NotificationManager::class.java)
                .notify(NOTICE_ID, notification(context, NOTICE, context.getString(title), text))
        }

        private fun channels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(ONGOING, context.getString(R.string.agent_bg_channel), NotificationManager.IMPORTANCE_LOW),
            )
            manager.createNotificationChannel(
                NotificationChannel(NOTICE, context.getString(R.string.agent_bg_channel_notice), NotificationManager.IMPORTANCE_HIGH),
            )
        }

        private fun notification(context: Context, channel: String, title: String, text: String): Notification {
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return Notification.Builder(context, channel)
                .setPackSmallIcon(com.whatcode.R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(channel == ONGOING)
                .setAutoCancel(channel == NOTICE)
                .setOnlyAlertOnce(true)
                .build()
        }
    }
}
