package com.whatcode.plugins

import com.whatcode.ui.setPackSmallIcon
import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.os.Build
import com.whatcode.MainActivity
import com.whatcode.R
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import com.whatcode.plugins.api.TerminalSurface
import com.whatcode.plugins.api.TermRun
import com.whatcode.terminal.TerminalHub
import com.whatcode.terminal.JobClient
import com.whatcode.terminal.BuiltinEnv
import com.whatcode.lsp.jobEnvironmentFor
import com.whatcode.lsp.followJob
import com.whatcode.lsp.ensureTerminalServer
import com.whatcode.lsp.TermuxJobEnvironment
import com.whatcode.lsp.BuiltinJobEnvironment
import com.whatcode.git.GitHub
import com.whatcode.git.GitResult
import com.whatcode.git.GitRunOptions
import com.whatcode.plugins.api.ClipboardSurface
import com.whatcode.plugins.api.GitCalls
import com.whatcode.plugins.api.GitRun
import com.whatcode.plugins.api.GitSurface
import com.whatcode.plugins.api.NotifySurface
import com.whatcode.plugins.api.AudioSurface

/** The phone's clipboard, as plain text only. Used on the screen's thread. */
class PluginClipboard(private val activity: Activity) : ClipboardSurface {
    private val manager get() = activity.getSystemService(ClipboardManager::class.java)

    override val canRead: Boolean get() = activity.hasWindowFocus()

    override fun read(): String? = manager.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

    override fun write(text: String): Boolean = try {
        manager.setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.plg_clip_label), text))
        true
    } catch (e: RuntimeException) {
        false
    }
}

/** Git as the app's own screens run it, with no login handed over. */
object PluginGit : GitSurface {
    override fun run(cwd: String, args: List<String>, stdin: String, done: (GitRun) -> Unit) {
        GitHub.client.run(cwd, args, GitRunOptions(stdin = stdin, maxBytes = if (args.first() == "diff") GitCalls.MAX_DIFF + 1 else 0)) { r ->
            done(
                when (r) {
                    is GitResult.Ok -> GitRun(r.value.exit, r.value.out, r.value.err)
                    is GitResult.Failed -> GitRun(-1, "", "", r.failure.words())
                },
            )
        }
    }
}

/** Runs a program as a job of the terminal server, in the environment the person chose for the terminal. */
class PluginTerminal(private val context: Context) : TerminalSurface {

    override fun run(cwd: String, argv: List<String>, timeoutMs: Long, maxBytes: Int, done: (TermRun) -> Unit): () -> Unit {
        val stopped = AtomicBoolean()
        val finished = AtomicBoolean()
        val jobId = AtomicReference<String?>()
        val client = JobClient({ TerminalHub.currentEndpoint() })
        fun stopNow(force: Boolean) {
            val id = jobId.get() ?: return
            Thread { runCatching { client.stop(id, force) } }.start()
        }
        fun finish(run: TermRun) {
            if (finished.compareAndSet(false, true)) done(run)
        }
        Thread({
            val text = StringBuilder()
            var cut = false
            try {
                ensureTerminalServer()
                val environment = jobEnvironmentFor(
                    TerminalHub.settings.backend,
                    BuiltinJobEnvironment({ BuiltinEnv.proot(context) }, { BuiltinEnv.hostEnv() }),
                    TermuxJobEnvironment(),
                )
                val spec = environment.spec(
                    id = "plugin-" + System.currentTimeMillis(), kind = "other", name = "Plugin command", belongsTo = cwd,
                    command = argv, cwd = cwd, binds = listOf(cwd), leaseSeconds = LEASE_SECONDS,
                )
                if (stopped.get()) return@Thread finish(TermRun(null, "", failed = "Stopped."))
                val id = client.run(spec)
                jobId.set(id)
                if (stopped.get()) stopNow(false)
                var timedOut = false
                val timer = Thread({
                    try {
                        Thread.sleep(timeoutMs)
                        timedOut = true
                        stopNow(false)
                        Thread.sleep(3_000)
                        stopNow(true)
                    } catch (_: InterruptedException) {
                    }
                }, "plugin-command-timer").apply { isDaemon = true; start() }
                var code: Int? = null
                var failure: String? = null
                followJob(client, id, "command", { Thread.sleep(it) }, POLL_MS, { chunk ->
                    if (text.length < maxBytes) text.append(chunk.take(maxBytes - text.length)) else cut = true
                    if (text.length >= maxBytes && chunk.isNotEmpty()) cut = true
                }) { c, f ->
                    code = c
                    failure = f
                }
                timer.interrupt()
                finish(TermRun(if (timedOut || stopped.get()) null else code, text.toString(), cut, timedOut, failure))
            } catch (e: Exception) {
                finish(TermRun(null, text.toString(), cut, false, e.message ?: e.javaClass.simpleName))
            }
        }, "plugin-command").apply { isDaemon = true; start() }
        return {
            stopped.set(true)
            stopNow(false)
        }
    }

    private companion object {
        const val POLL_MS = 400L
        const val LEASE_SECONDS = 120
    }
}

/** The notifications of plugins. [ask] asks the person to let the app show notifications. */
class PluginNotify(private val context: Context, private val ask: () -> Unit) : NotifySurface {
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    private fun tag(plugin: String, key: String) = "$plugin $key"

    override fun post(plugin: String, pluginName: String, key: String, title: String, text: String): String? {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ask()
            return "WhatCode is not allowed to show notifications."
        }
        if (!manager.areNotificationsEnabled()) return "Notifications are switched off for WhatCode."
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.plg_notify_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setPackSmallIcon(com.whatcode.R.drawable.ic_notification)
            .setContentTitle("$pluginName: $title")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(tag(plugin, key), ID, notification)
        return null
    }

    override fun cancel(plugin: String, key: String) = manager.cancel(tag(plugin, key), ID)

    private companion object {
        const val CHANNEL = "plugins"
        const val ID = 42
    }
}

/** The sounds of plugins: the phone's own reading voice and short tones. */
class PluginAudio(private val context: Context) : AudioSurface {
    private var voice: TextToSpeech? = null
    private var ready = false
    private var waiting: String? = null
    private var speaker: String? = null

    @Synchronized
    override fun speak(plugin: String, text: String): String? {
        speaker = plugin
        val current = voice
        if (current != null && ready) {
            return if (current.speak(text, TextToSpeech.QUEUE_FLUSH, null, plugin) == TextToSpeech.SUCCESS) null
            else "The phone's voice did not start."
        }
        // The voice takes a moment to start the first time; the newest text is said when it has.
        waiting = text
        if (current == null) voice = TextToSpeech(context) { status -> started(status) }
        return null
    }

    @Synchronized
    private fun started(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            voice?.shutdown()
            voice = null
        } else {
            ready = true
            waiting?.let { voice?.speak(it, TextToSpeech.QUEUE_FLUSH, null, speaker) }
        }
        waiting = null
    }

    override fun tone(name: String): String? {
        val tone = when (name) {
            "success" -> ToneGenerator.TONE_PROP_ACK
            "error" -> ToneGenerator.TONE_PROP_NACK
            else -> ToneGenerator.TONE_PROP_BEEP
        }
        return try {
            val generator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
            generator.startTone(tone)
            Handler(Looper.getMainLooper()).postDelayed({ generator.release() }, 1_000)
            null
        } catch (_: RuntimeException) {
            "The phone could not play the sound."
        }
    }

    override fun play(plugin: String, file: java.io.File) = PluginRecorder.play(plugin, file)
    override fun record(plugin: String, file: java.io.File, seconds: Int) = PluginRecorder.record(plugin, file, seconds)
    override fun stopRecording(plugin: String) = PluginRecorder.stopRecording(plugin)

    @Synchronized
    override fun stop(plugin: String) {
        PluginRecorder.stop(plugin)
        if (speaker != plugin) return
        waiting = null
        voice?.stop()
    }
}
