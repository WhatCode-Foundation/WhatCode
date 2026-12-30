package com.whatcode.background

import com.whatcode.ui.setPackSmallIcon
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.whatcode.ui.ui
import com.whatcode.R
import com.whatcode.ErrorLog
import com.whatcode.MainActivity
import com.whatcode.run.LanShare
import com.whatcode.run.LanShareActivity
import com.whatcode.run.PreviewShare
import com.whatcode.terminal.terminalSettings
import java.util.concurrent.Executors

/**
 * Keeps the app's process alive while terminal sessions, preview servers or long jobs run, with a notification that
 * says what is being kept. It ends itself a few seconds after the last of them has ended. It starts nothing and holds
 * nothing of its own: [BackgroundKeeper] decides when it runs.
 */
class BackgroundService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor { Thread(it, "background-service").apply { isDaemon = true } }
    private var shownText = ""
    private var emptyLooks = 0

    private val poll = object : Runnable {
        override fun run() {
            work.execute {
                if (PreviewShare.share != null) PreviewShare.dropIfMoved(LanShare.cards())
                val load = try {
                    BackgroundKeeper.measure(applicationContext)
                } catch (e: Exception) {
                    ErrorLog.log(applicationContext, "Looking at what runs in the background", e)
                    BackgroundKeeper.lastLoad
                }
                main.post { updated(load) }
            }
            main.postDelayed(this, POLL_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // Without the notification nothing would show that the page is shared.
            PreviewShare.stop()
            BackgroundKeeper.letGo()
            end()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_COPY || intent?.action == ACTION_UNSHARE) {
            if (intent.action == ACTION_UNSHARE) PreviewShare.stop() else PreviewShare.share?.let {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Address", it.url))
            }
            if (running) updated(BackgroundKeeper.lastLoad) else stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            emptyLooks = 0
            val text = ui(BackgroundLogic.summary(BackgroundKeeper.lastLoad))
            shownText = key(text)
            val n = notification(text)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, n)
            }
            main.postDelayed(poll, POLL_MS)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        work.shutdown()
        super.onDestroy()
    }

    private fun updated(load: Load) {
        if (!running) return
        if (!terminalSettings(this).keepAlive) {
            end()
            return
        }
        if (load.isEmpty) {
            // One empty look can be a session between two states; end after two in a row.
            if (++emptyLooks >= 2) end()
            return
        }
        emptyLooks = 0
        val text = ui(BackgroundLogic.summary(load))
        if (key(text) != shownText) {
            shownText = key(text)
            runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text)) }
        }
    }

    /** What the notification shows, to tell when it has to be made again. */
    private fun key(text: String) = "$text|${PreviewShare.share?.url}|${PreviewShare.current() != null}"

    private fun end() {
        running = false
        main.removeCallbacks(poll)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(text: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.bg_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                description = getString(R.string.bg_channel_desc)
                setShowBadge(false)
            }
        )
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, BackgroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(words: String, intent: PendingIntent) = Notification.Action.Builder(null, words, intent).build()
        fun command(request: Int, name: String) = PendingIntent.getService(
            this, request, Intent(this, BackgroundService::class.java).setAction(name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val share = PreviewShare.share
        val builder = Notification.Builder(this, CHANNEL)
            .setPackSmallIcon(com.whatcode.R.drawable.ic_notification)
            .setContentTitle(getString(R.string.bg_notif_title))
            .setContentText(share?.url ?: getString(R.string.bg_notif_keeping, text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (share != null) {
            // The address opens the files, so it is not shown on the lock screen.
            builder.setVisibility(Notification.VISIBILITY_PRIVATE)
                .setStyle(Notification.BigTextStyle().bigText(getString(R.string.bg_notif_sharing, share.url, text)))
                .addAction(action(getString(R.string.bg_action_copy_address), command(2, ACTION_COPY)))
                .addAction(action(getString(R.string.bg_action_stop_sharing), command(3, ACTION_UNSHARE)))
        } else if (PreviewShare.current() != null) {
            val ask = PendingIntent.getActivity(
                this, 4, Intent(this, LanShareActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(action(getString(R.string.bg_action_share_lan), ask))
        }
        return builder.addAction(action(getString(R.string.bg_action_stop_keeping), stop)).build()
    }

    companion object {
        private const val CHANNEL = "background"
        private const val NOTIFICATION_ID = 41
        private const val POLL_MS = 5000L
        const val ACTION_STOP = "com.whatcode.background.STOP"
        private const val ACTION_COPY = "com.whatcode.background.COPY_ADDRESS"
        private const val ACTION_UNSHARE = "com.whatcode.background.STOP_SHARING"

        /** True while the service is up. */
        @Volatile var running = false
            private set
    }
}
