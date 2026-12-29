package com.whatcode.assistant

import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import com.whatcode.ErrorLog
import com.whatcode.R
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService

/** Waits for a wake phrase, offline, and opens the bubble. Used on the main thread only. */
object Wake {

    private const val RATE = 16_000f
    private val main = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var modelPath = ""
    private var loading = false
    private var recognizer: Recognizer? = null
    private var service: SpeechService? = null
    private var phrases: List<String> = emptyList()

    /** True while the bubble is open and has the microphone. */
    private var busy = false

    /** Opening the bubble failed when nothing took the microphone over in time. */
    private var opening: Runnable? = null

    fun assistant(context: Context) =
        VoiceInteractionService.isActiveService(context, ComponentName(context, AssistService::class.java))

    private fun wanted(context: Context): Boolean {
        val settings = assistantSettings(context)
        return Tools.on(Tool.ASSISTANT) && settings.enabled && settings.wake && WakeModel.ready(context) &&
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            (assistant(context) || Settings.canDrawOverlays(context))
    }

    /** Whether listening runs in [WakeService], with its notification. */
    fun inService(context: Context) = assistantSettings(context).wakeNotification || !assistant(context)

    /** Starts, moves or stops the listening so that it matches the settings. */
    fun sync(context: Context) {
        val app = context.applicationContext
        val keeper = Intent(app, WakeService::class.java)
        if (!wanted(app)) {
            app.stopService(keeper)
            stop()
        } else if (inService(app)) {
            runCatching { app.startForegroundService(keeper) }
                .onFailure { ErrorLog.log(app, "Starting to listen for the wake phrase", it) }
        } else {
            app.stopService(keeper)
            start(app)
        }
    }

    fun busy(context: Context, now: Boolean) {
        val app = context.applicationContext
        busy = now
        opening?.let { main.removeCallbacks(it) }
        if (now) stop() else main.postDelayed({ if (wanted(app)) start(app) }, 500)
    }

    fun start(app: Context) {
        val settings = assistantSettings(app)
        val next = WakeWords.phrases(app.getString(R.string.asst_wake_default), settings.wakePhrases)
        if (service != null && next != phrases) stop()
        if (busy || service != null || loading) return
        phrases = next
        val path = WakeModel.folder(app).path
        val loaded = model
        if (loaded != null && modelPath == path) return listen(app, loaded)
        loading = true
        Thread {
            val made = runCatching { Model(path) }
            main.post {
                loading = false
                made.onSuccess {
                    model = it
                    modelPath = path
                    if (wanted(app)) start(app)
                }.onFailure { ErrorLog.log(app, "Loading the wake phrase model", it) }
            }
        }.start()
    }

    private fun listen(app: Context, loaded: Model) {
        runCatching {
            val grammar = JSONArray(WakeWords.grammar(phrases)).toString()
            val made = Recognizer(loaded, RATE, grammar)
            made.setWords(true)
            recognizer = made
            service = SpeechService(made, RATE).also { it.startListening(listener(app)) }
        }.onFailure {
            ErrorLog.log(app, "Listening for the wake phrase", it)
            stop()
        }
    }

    fun stop() {
        runCatching {
            service?.stop()
            service?.shutdown()
        }
        service = null
        runCatching { recognizer?.close() }
        recognizer = null
    }

    private fun listener(app: Context) = object : RecognitionListener {
        // A partial result is only a first guess with no confidence, so the phrase is taken from finished ones.
        override fun onPartialResult(hypothesis: String?) = Unit
        override fun onResult(hypothesis: String?) = check(app, hypothesis)
        override fun onFinalResult(hypothesis: String?) = Unit
        override fun onTimeout() = Unit
        override fun onError(exception: Exception?) {
            stop()
            main.postDelayed({ if (wanted(app)) start(app) }, 5_000)
        }
    }

    private fun check(app: Context, hypothesis: String?) {
        if (busy) return
        val words = runCatching {
            val list = JSONObject(hypothesis.orEmpty()).getJSONArray("result")
            List(list.length()) { list.getJSONObject(it).let { w -> w.getString("word") to w.getDouble("conf") } }
        }.getOrDefault(emptyList())
        if (!WakeWords.said(words, phrases)) return
        busy(app, true)
        light(app)
        val failed = Runnable { busy(app, false) }
        opening = failed
        val running = AssistService.running
        runCatching {
            if (running != null && assistant(app)) running.wake()
            else app.startActivity(Intent(app, WakeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { ErrorLog.log(app, "Opening after the wake phrase", it) }
        main.postDelayed(failed, 5_000)
    }

    /** Turns the screen on for a moment, as the bubble comes up. */
    @Suppress("DEPRECATION")
    private fun light(app: Context) {
        app.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "whatcode:wake")
            .acquire(5_000)
    }
}
