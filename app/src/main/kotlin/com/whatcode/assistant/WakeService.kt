package com.whatcode.assistant

import com.whatcode.ui.setPackSmallIcon
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.whatcode.ErrorLog
import com.whatcode.R
import com.whatcode.settings.AssistantActivity

/** Keeps the app listening for the wake phrase, with a notification that says so. */
class WakeService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            assistantSettings(this).wake = false
            Wake.sync(this)
            return START_NOT_STICKY
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 30) startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(ID, notification())
            Wake.start(applicationContext)
        }.onFailure {
            ErrorLog.log(applicationContext, "Listening for the wake phrase", it)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // Ended by the system: listening that moved elsewhere is left alone.
        if (Wake.inService(this)) Wake.stop()
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.asst_wake_group), NotificationManager.IMPORTANCE_LOW),
        )
        val page = PendingIntent.getActivity(this, 0, Intent(this, AssistantActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, WakeService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setPackSmallIcon(R.drawable.asst_ic_mic)
            .setContentTitle(getString(R.string.asst_wake_listening))
            .setContentIntent(page)
            .addAction(Notification.Action.Builder(null, getString(R.string.asst_wake_stop), stop).build())
            .setOngoing(true)
            .build()
    }

    private companion object {
        const val ACTION_STOP = "com.whatcode.wake.STOP"
        const val CHANNEL = "wake"
        const val ID = 4207
    }
}
