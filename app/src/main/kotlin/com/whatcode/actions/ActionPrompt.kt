package com.whatcode.actions

import android.app.AlertDialog
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.WindowManager
import android.widget.EditText
import com.whatcode.R
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * A yes or no question from a run, over whatever app is on screen: a box when the phone lets WhatCode draw one, and a
 * notification with two buttons otherwise.
 */
object ActionPrompt {

    private class Waiting {
        val latch = CountDownLatch(1)
        val yes = AtomicBoolean(false)
        @Volatile var text: String? = null
    }

    private val waiting = ConcurrentHashMap<Int, Waiting>()
    private val ids = AtomicInteger(System.currentTimeMillis().toInt())
    private const val TAG = "action_ask"

    fun answer(id: Int, yes: Boolean) {
        val asked = waiting[id] ?: return
        asked.yes.set(yes)
        asked.latch.countDown()
    }

    fun reply(id: Int, text: String) {
        val asked = waiting[id] ?: return
        asked.text = text
        asked.latch.countDown()
    }

    /**
     * Blocks the run's thread until something is typed or picked from [choices]; null when nothing was in ten minutes.
     */
    fun askText(context: Context, title: String, choices: List<String>, halted: () -> Boolean): String? {
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        var dialog: AlertDialog? = null
        val manager = app.getSystemService(NotificationManager::class.java)
        val locked = app.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val access = ActionAccess.running
        return await(halted) { id ->
            if (!locked && (access != null || Settings.canDrawOverlays(app))) {
                main.post {
                    val themed = ContextThemeWrapper(access ?: app, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    val field = EditText(themed)
                    val builder = AlertDialog.Builder(themed).setTitle(title).setCancelable(false)
                        .setNegativeButton(R.string.action_stop) { _, _ -> answer(id, false) }
                    if (choices.isEmpty()) {
                        builder.setView(field).setPositiveButton(R.string.action_step_on) { _, _ -> reply(id, field.text.toString()) }
                    } else {
                        builder.setItems(choices.toTypedArray()) { _, pick -> reply(id, choices[pick]) }
                    }
                    val made = builder.create()
                    made.window?.setType(
                        if (access != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                        else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    )
                    if (runCatching { made.show() }.isSuccess) dialog = made else typed(app, id, title, choices)
                }
            } else {
                typed(app, id, title, choices)
            }
        }.also {
            main.post { dialog?.dismiss() }
            last.get()?.let { id -> manager.cancel(TAG, id) }
        }?.text
    }

    private val last = ThreadLocal<Int>()

    /** Registers a question, shows it with [show] and waits for its answer. */
    private fun await(halted: () -> Boolean, show: (Int) -> Unit): Waiting? {
        val id = ids.incrementAndGet()
        val asked = Waiting()
        waiting[id] = asked
        last.set(id)
        try {
            show(id)
            var waited = 0
            while (!asked.latch.await(500, TimeUnit.MILLISECONDS)) {
                if (halted() || ++waited >= 1_200) return null
            }
            return asked
        } finally {
            waiting.remove(id)
        }
    }

    /** A value that an activity reads for a run, such as the clipboard. */
    fun fetch(halted: () -> Boolean, start: (Int) -> Unit): String? = await(halted, start)?.text

    private fun typed(context: Context, id: Int, title: String, choices: List<String>) {
        val intent = Intent(context, ActionReceiver::class.java).setAction(ActionReceiver.REPLY)
            .setData(Uri.fromParts("reply", "$id", null)).putExtra(ActionReceiver.ID, id)
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        val input = RemoteInput.Builder(ActionReceiver.TEXT).setLabel(title)
        if (choices.isNotEmpty()) input.setChoices(choices.toTypedArray<CharSequence>())
        val button = Notification.Action.Builder(null, context.getString(R.string.action_answer), pending)
            .addRemoteInput(input.build()).build()
        val words = choices.joinToString("\n")
        val note = Notification.Builder(context, ActionPhone.channel(context))
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(words)
            .setStyle(Notification.BigTextStyle().bigText(words))
            .addAction(button)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(TAG, id, note)
    }

    /** Blocks the run's thread. No answer in ten minutes, or a stopped run, counts as no. */
    fun ask(context: Context, title: String, message: String, halted: () -> Boolean): Boolean {
        val app = context.applicationContext
        val id = ids.incrementAndGet()
        val asked = Waiting()
        waiting[id] = asked
        val main = Handler(Looper.getMainLooper())
        var dialog: AlertDialog? = null
        val locked = app.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val access = ActionAccess.running
        val manager = app.getSystemService(NotificationManager::class.java)
        if (!locked && (access != null || Settings.canDrawOverlays(app))) {
            main.post {
                val themed = ContextThemeWrapper(access ?: app, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                val made = AlertDialog.Builder(themed)
                    .setTitle(title)
                    .setMessage(message)
                    .setCancelable(false)
                    .setPositiveButton(R.string.action_step_on) { _, _ -> answer(id, true) }
                    .setNegativeButton(R.string.action_stop) { _, _ -> answer(id, false) }
                    .create()
                made.window?.setType(
                    if (access != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                    else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                )
                if (runCatching { made.show() }.isSuccess) dialog = made else note(app, id, title, message)
            }
        } else {
            note(app, id, title, message)
        }
        try {
            var waited = 0
            while (!asked.latch.await(500, TimeUnit.MILLISECONDS)) {
                if (halted() || ++waited >= 1_200) return false
            }
            return asked.yes.get()
        } finally {
            waiting.remove(id)
            main.post { dialog?.dismiss() }
            manager.cancel(TAG, id)
        }
    }

    private fun note(context: Context, id: Int, title: String, message: String) {
        fun button(label: Int, yes: Boolean): Notification.Action {
            val intent = Intent(context, ActionReceiver::class.java).setAction(ActionReceiver.ANSWER)
                .setData(Uri.fromParts("answer", "$id/$yes", null))
                .putExtra(ActionReceiver.ID, id).putExtra(ActionReceiver.YES, yes)
            val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_IMMUTABLE)
            return Notification.Action.Builder(null, context.getString(label), pending).build()
        }
        val note = Notification.Builder(context, ActionPhone.channel(context))
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .addAction(button(R.string.action_step_on, true))
            .addAction(button(R.string.action_stop, false))
            .build()
        context.getSystemService(NotificationManager::class.java).notify(TAG, id, note)
    }
}
