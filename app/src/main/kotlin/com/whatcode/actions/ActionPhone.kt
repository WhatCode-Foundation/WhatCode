package com.whatcode.actions

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.whatcode.R
import com.whatcode.assistant.AssistService
import com.whatcode.assistant.PersonalTools
import com.whatcode.assistant.PhoneActions
import com.whatcode.assistant.Speaker
import com.whatcode.assistant.Web
import com.whatcode.terminal.TermuxBridge
import java.util.Date
import java.util.Locale

/** The phone as the runner sees it. Every call is made on the run's own thread. */
class ActionPhone(
    private val context: Context,
    private val halted: () -> Boolean,
    private val before: ((String) -> Boolean)? = null,
) : ActionHost {

    private val main = Handler(Looper.getMainLooper())

    override fun perform(tool: String, args: Map<String, String>): String {
        fun arg(name: String) = args[name]?.takeIf { it.isNotBlank() } ?: error("$tool needs \"$name\".")
        return when (tool) {
            "ask" -> ask(arg("request"))
            "ai" -> ActionWords.model(context, "Answer in a few short sentences of plain text.", arg("prompt"))
            "open_app" -> PersonalTools.openNamed(context, arg("name"))
            "open_url" -> {
                val url = arg("url")
                require(url.startsWith("http://") || url.startsWith("https://")) { "Only web addresses are opened." }
                open(Intent(Intent.ACTION_VIEW, Uri.parse(url)), url)
                ""
            }
            "notify" -> "".also { notify(context, arg("text")) }
            "speak" -> "".also { val words = arg("text"); main.post { Speaker.say(context, words) } }
            "copy" -> "".also {
                val words = arg("text")
                main.post { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("WhatCode", words)) }
            }
            "tap" -> "".also { screen().tap(arg("text")) }
            "type" -> "".also { screen().type(arg("text")) }
            "press" -> "".also { screen().press(arg("button")) }
            "web" -> Web.fetch(Web.address(arg("url")).toString()) { halted() }.take(MAX_RESULT)
            "termux" -> termux(arg("command"))
            else -> error("There is no step called $tool.")
        }
    }

    private fun screen(): ActionAccess {
        check(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) { "The phone is locked." }
        return ActionAccess.running ?: error("Turn on accessibility for actions first.")
    }

    private fun termux(command: String): String {
        val bridge = TermuxBridge(context)
        check(bridge.installed() && bridge.permissionGranted()) { "Termux is missing or WhatCode may not run commands in it." }
        val result = bridge.runAndWait(command, TERMUX_SECONDS) ?: error("Termux did not answer in $TERMUX_SECONDS seconds.")
        check(result.exitCode == 0) { (result.errorMessage.ifBlank { result.stderr }).take(300).ifBlank { "The command failed." } }
        return result.stdout.trim().take(MAX_RESULT)
    }

    private fun ask(request: String): String {
        val app = PhoneActions.openRequest(request)
        if (app != null) return PersonalTools.openNamed(context, app)
        val answer = ActionWords.model(context, "Answer in a few short sentences of plain text. You cannot operate the phone here.", request)
        notify(context, answer)
        return answer
    }

    /** Android only lets some apps open a screen from the background; without that, a notification offers it. */
    private fun open(intent: Intent, what: String) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Settings.canDrawOverlays(context) || AssistService.running != null || ActionAccess.running != null) context.startActivity(intent)
        else notify(context, what, PendingIntent.getActivity(context, what.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE))
    }

    override fun judge(question: String): Boolean = ActionWords.yes(
        ActionWords.model(context, "Answer with the single word yes or no.", question),
    )

    override fun value(name: String): String? = when (name) {
        "battery" -> context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).toString()
        "charging" -> if (context.getSystemService(BatteryManager::class.java).isCharging) "on" else "off"
        "wifi" -> {
            val network = context.getSystemService(ConnectivityManager::class.java)
            val wifi = runCatching { network.getNetworkCapabilities(network.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }.getOrNull()
            if (wifi == true) "connected" else "disconnected"
        }
        "time" -> format("HH:mm")
        "date" -> format("yyyy-MM-dd")
        "day" -> format("EEE").lowercase()
        else -> null
    }

    private fun format(pattern: String) = java.text.SimpleDateFormat(pattern, Locale.US).format(Date())

    override fun approved(name: String): Action? = Actions.of(context).approved(name)

    override fun sleep(millis: Long) = Thread.sleep(millis)

    override fun stopped() = halted()

    override fun step(label: String): Boolean = before?.invoke(label) ?: true

    companion object {
        private const val CHANNEL = "actions"
        private const val MAX_RESULT = 8_000
        private const val TERMUX_SECONDS = 60L

        fun channel(context: Context): String {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.personal_routines), NotificationManager.IMPORTANCE_DEFAULT),
            )
            return CHANNEL
        }

        fun notify(context: Context, words: String, tap: PendingIntent? = null) {
            val note = Notification.Builder(context, channel(context))
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(context.getString(R.string.personal_routines))
                .setContentText(words)
                .setStyle(Notification.BigTextStyle().bigText(words))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build()
            context.getSystemService(NotificationManager::class.java).notify(CHANNEL, words.hashCode(), note)
        }
    }
}
