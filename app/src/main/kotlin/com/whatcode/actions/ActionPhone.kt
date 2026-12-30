package com.whatcode.actions

import com.whatcode.ui.setPackSmallIcon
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
            "input" -> ActionPrompt.askText(context, arg("question"), emptyList(), halted) ?: error("Nothing was answered.")
            "choose" -> {
                val choices = arg("options").split('\n', ',').map { it.trim().trim('[', ']', '"') }.filter { it.isNotEmpty() }
                ActionPrompt.askText(context, arg("question"), choices, halted) ?: error("Nothing was picked.")
            }
            "confirm" -> if (ActionPrompt.ask(context, arg("question"), "", halted)) "yes" else "no"
            "scroll" -> "".also { screen().scroll(arg("direction")) }
            "swipe" -> "".also { screen().swipe(arg("direction")) }
            "long_press" -> "".also { screen().longPress(arg("text")) }
            "volume" -> "".also { ActionDevice.volume(context, arg("level"), args["stream"].orEmpty()) }
            "flashlight" -> "".also { ActionDevice.flashlight(context, args["state"].orEmpty()) }
            "brightness" -> "".also { ActionDevice.brightness(context, arg("level")) }
            "file_read" -> ActionDevice.read(context, arg("path"))
            "file_write" -> "".also { ActionDevice.write(context, arg("path"), args["text"].orEmpty(), append = false) }
            "file_append" -> "".also { ActionDevice.write(context, arg("path"), args["text"].orEmpty(), append = true) }
            "file_delete" -> "".also { ActionDevice.delete(context, arg("path")) }
            "file_list" -> ActionDevice.list(context, arg("path"))
            "clipboard" -> ActionDevice.clipboard(context, halted)
            "http" -> ActionDevice.http(arg("url"), args["method"].orEmpty(), args["body"].orEmpty(), args["type"].orEmpty()).take(MAX_RESULT)
            else -> error("There is no step called $tool.")
        }
    }

    fun screen(): ActionScreen {
        check(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) { "The phone is locked." }
        check(ActionShell.ready(context)) { "Set up Screen control in Settings first, or turn it on there." }
        return ActionScreen(context)
    }

    private fun termux(command: String): String {
        val bridge = TermuxBridge(context)
        check(bridge.installed() && bridge.permissionGranted()) { "Termux is missing or WhatCode may not run commands in it." }
        val result = bridge.runAndWait(command, TERMUX_SECONDS) ?: error("Termux did not answer in $TERMUX_SECONDS seconds.")
        check(result.exitCode == 0) { (result.errorMessage.ifBlank { result.stderr }).take(300).ifBlank { "The command failed." } }
        return result.stdout.trim().take(MAX_RESULT)
    }

    private fun ask(request: String): String {
        val answer = ActionAgent(context, this, halted).carryOut(request)
        if (answer.isNotBlank()) notify(context, answer)
        return answer
    }

    /** Android only lets some apps open a screen from the background; without that, a notification offers it. */
    private fun open(intent: Intent, what: String) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Settings.canDrawOverlays(context) || AssistService.running != null) context.startActivity(intent)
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

    override fun step(label: String): Boolean = before?.invoke(label)?.let { it && !halted() } ?: true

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
                .setPackSmallIcon(android.R.drawable.ic_popup_reminder)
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
