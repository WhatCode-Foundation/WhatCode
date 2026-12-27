package com.whatcode.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.editor.CodeEditText
import com.whatcode.git.GitUi
import com.whatcode.palette.Command
import com.whatcode.settings.EditorSettings
import com.whatcode.ui.AppTheme
import java.util.Locale

/**
 * Dictating into the editor: a bar with Speak, the choice of prose or code, and Close. Each tap on Speak hears one
 * phrase and types it at the cursor (see [CodeSpeechFormatter]). It works with the assistant off, sends nothing to the
 * assistant's service, and asks for the microphone the first time it is used.
 */
internal class Dictation(private val activity: Activity, private val host: Host) {

    interface Host {
        fun editor(): CodeEditText

        /** What is being edited: the same object for as long as the same tab is shown; null when no editor is. */
        fun target(): Any?
    }

    private val settings by lazy { EditorSettings(activity) }
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var target: Any? = null

    /** The recognizer of the phone itself could not take the language: the general one is used from then on. */
    private var general = false

    private val palette = AppTheme.palette(activity)
    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val status = TextView(activity).apply {
        setTextColor(palette.muted)
        textSize = 12f
        setPadding(dp(12), dp(4), dp(12), 0)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private val speak = button("Speak", "Start listening") { if (listening) recognizer?.stopListening() else listen() }
    private val mode = button("", "") { switchMode() }

    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.surface)
        visibility = View.GONE
        addView(status)
        addView(
            LinearLayout(activity).apply {
                addView(speak)
                addView(mode)
                addView(button("Close", "Close dictation") { close() })
            },
        )
    }

    private fun button(label: String, about: String, run: () -> Unit) = TextView(activity).apply {
        text = label
        contentDescription = about
        textSize = 14f
        setTextColor(palette.accent)
        gravity = Gravity.CENTER
        minWidth = dp(64)
        setPadding(dp(12), 0, dp(12), 0)
        isClickable = true
        isFocusable = true
        setOnClickListener { run() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48))
    }

    fun commands(): List<Command> = listOf(
        Command("dictation.mode", "Dictation: switch between natural prose and code", needsEditor = true) {
            switchMode()
            GitUi.toast(activity, "Dictation: " + modeName())
        },
    )

    /** Shows the bar and starts listening. */
    fun open() {
        if (!SpeechRecognizer.isRecognitionAvailable(activity) && !onDevice()) {
            return GitUi.toast(activity, "This phone has no speech recognition service")
        }
        view.visibility = View.VISIBLE
        showMode()
        listen()
    }

    fun close() {
        stop()
        view.visibility = View.GONE
    }

    /** Lets go of the microphone, as when the app is left. */
    fun stop() {
        recognizer?.destroy()
        recognizer = null
        rest("Tap Speak and talk.")
    }

    fun onPermissionResult(requestCode: Int, grantResults: IntArray) {
        if (requestCode != REQUEST || view.visibility != View.VISIBLE) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) listen()
        else status.text = "The microphone is not allowed. You can allow it in Android's settings for WhatCode."
    }

    private fun modeName() = if (settings.codeDictation) "code" else "natural prose"

    private fun switchMode() {
        settings.codeDictation = !settings.codeDictation
        showMode()
    }

    private fun showMode() {
        mode.text = if (settings.codeDictation) "Code" else "Prose"
        mode.contentDescription = "Dictating ${modeName()}. Tap to switch"
    }

    private fun onDevice() = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)

    private fun rest(words: String) {
        listening = false
        speak.text = "Speak"
        speak.contentDescription = "Start listening"
        status.text = words
    }

    private fun listen() {
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST)
            return
        }
        target = host.target() ?: return rest("Open a file first.")
        if (host.editor().readOnly) return rest("This file is read-only.")
        recognizer?.destroy()
        val local = !general && onDevice()
        val made = if (local && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(activity)
        else SpeechRecognizer.createSpeechRecognizer(activity)
        recognizer = made
        made.setRecognitionListener(listener(local))
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        // The trigger words are English.
        val own = Locale.getDefault()
        if (settings.codeDictation) {
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (own.language == "en") own.toLanguageTag() else "en-US")
        }
        made.startListening(intent)
        listening = true
        speak.text = "Stop"
        speak.contentDescription = "Stop listening"
        status.text = if (local) "Listening on this phone" else "Listening. The phone's speech service may use the network."
    }

    private fun listener(local: Boolean) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            heard(partialResults)?.let { status.text = "Heard: $it" }
        }

        override fun onResults(results: Bundle?) {
            val words = heard(results) ?: return rest("Nothing was heard. Tap Speak to try again.")
            type(words)
        }

        override fun onError(error: Int) {
            // 12 and 13: the language is not supported or not downloaded for recognition on the phone.
            if (local && (error == 12 || error == 13) && SpeechRecognizer.isRecognitionAvailable(activity)) {
                general = true
                return listen()
            }
            rest(
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Nothing was heard. Tap Speak to try again."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Speech recognition needs the network here. An offline language can be downloaded in Android's voice settings."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "The speech service may not use the microphone."
                    SpeechRecognizer.ERROR_AUDIO -> "The microphone could not be read."
                    else -> "Speech recognition did not work (error $error). Tap Speak to try again."
                },
            )
        }
    }

    private fun heard(results: Bundle?): String? =
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

    private fun type(words: String) {
        val editor = host.editor()
        if (host.target() !== target || editor.readOnly) return rest("The file changed, so nothing was typed: $words")
        val at = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        val start = editor.text.lastIndexOf('\n', at - 1) + 1
        val line = editor.text.subSequence(if (at == 0) 0 else start, at)
        editor.insertTyped(CodeSpeechFormatter.format(words, settings.codeDictation, editor.lang, line))
        rest("Heard: $words")
    }

    private companion object {
        const val REQUEST = 7310
    }
}
