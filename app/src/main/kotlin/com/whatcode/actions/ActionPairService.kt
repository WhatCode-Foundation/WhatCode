package com.whatcode.actions

import com.whatcode.ui.setPackSmallIcon
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import com.whatcode.R
import kotlin.concurrent.thread

/**
 * Pairs with Wireless debugging. Android closes the dialog that shows the code when the person leaves it, so the code is
 * typed into this notification.
 * Only started on Android 11 and later.
 */
class ActionPairService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var discovery: AdbDiscovery? = null
    @Volatile private var port = 0
    private var busy = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val code = intent?.let { RemoteInput.getResultsFromIntent(it) }?.getCharSequence(CODE)?.toString()?.trim()
        when {
            busy -> foreground(getString(R.string.action_pairing), false)
            !code.isNullOrEmpty() && port != 0 -> pair(code)
            else -> foreground(getString(if (port == 0) R.string.action_pair_open else R.string.action_pair_code), port != 0)
        }
        if (discovery == null) {
            discovery = AdbDiscovery(this, "_adb-tls-pairing._tcp") {
                handler.post {
                    port = it
                    if (!busy && discovery != null) foreground(getString(R.string.action_pair_code), true)
                }
            }.apply { start() }
            handler.postDelayed({ stopSelf() }, 600_000)
        }
        return START_NOT_STICKY
    }

    private fun pair(code: String) {
        busy = true
        foreground(getString(R.string.action_pairing), false)
        val at = port
        thread {
            val paired = runCatching {
                ActionAdb.pair(this, at, code)
                ActionShell.setEnabled(this, true)
            }
            val started = paired.mapCatching { ActionAdb.ensure(this) }
            handler.post {
                busy = false
                if (paired.isFailure) {
                    foreground(getString(R.string.action_pair_failed), true)
                } else {
                    val text = started.exceptionOrNull()?.message ?: getString(R.string.action_paired)
                    // Its own number, so that it stays when the service goes.
                    getSystemService(NotificationManager::class.java).notify(ID + 1, notification(text, false, false))
                    ActionListenerService.sync(this)
                    stopSelf()
                }
            }
        }
    }

    private fun action(label: Int, intent: PendingIntent) = Notification.Action.Builder(null, getString(label), intent)

    private fun notification(text: String, input: Boolean, ongoing: Boolean): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.action_pair_title), NotificationManager.IMPORTANCE_HIGH))
        val builder = Notification.Builder(this, CHANNEL)
            .setPackSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle(getString(R.string.action_pair_title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOnlyAlertOnce(!input)
            .setOngoing(ongoing)
        val settings = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        builder.setContentIntent(PendingIntent.getActivity(this, 0, settings, PendingIntent.FLAG_IMMUTABLE))
        if (input) {
            val reply = PendingIntent.getService(
                this, 1, Intent(this, ActionPairService::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
            )
            builder.addAction(
                action(R.string.action_pair_enter, reply)
                    .addRemoteInput(RemoteInput.Builder(CODE).setLabel(getString(R.string.action_pair_code_hint)).build()).build(),
            )
        }
        if (ongoing) {
            val stop = PendingIntent.getService(this, 2, Intent(this, ActionPairService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(action(R.string.action_pair_cancel, stop).build())
        }
        return builder.build()
    }

    private fun foreground(text: String, input: Boolean) {
        val shown = notification(text, input, true)
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, shown, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, shown)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        discovery?.stop()
        discovery = null
        super.onDestroy()
    }

    companion object {
        private const val ID = 7440
        private const val CHANNEL = "action_pair"
        private const val CODE = "code"
        private const val STOP = "com.whatcode.actions.STOP_PAIRING"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, ActionPairService::class.java))
        }
    }
}
