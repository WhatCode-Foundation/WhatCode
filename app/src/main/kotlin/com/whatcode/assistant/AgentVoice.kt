package com.whatcode.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import com.whatcode.R

/**
 * Hands-free talk with the agent: listen, send, read the answer aloud, listen again. Approvals are never taken by
 * voice.
 */
class AgentVoice(
    private val activity: Activity,
    private val heard: (String) -> Unit,
    private val label: (String) -> Unit,
) {
    private var on = false
    private var recognizer: SpeechRecognizer? = null
    private var speech: TextToSpeech? = null
    private var ready = false
    private var listening = false
    private var speaking = false
    private var said: String? = null
    private var waiting = false

    fun toggle() {
        if (on) return stop()
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST)
            return toast(activity.getString(R.string.asst_voice_allow_mic))
        }
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) return toast(activity.getString(R.string.asst_voice_no_service))
        on = true
        label(activity.getString(R.string.asst_voice_on))
        if (speech == null) speech = TextToSpeech(activity) { ready = it == TextToSpeech.SUCCESS }.apply {
            setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) = spoken()

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) = spoken()
            })
        }
        if (!waiting) listen()
    }

    fun stop() {
        on = false
        listening = false
        speaking = false
        recognizer?.cancel()
        speech?.stop()
        label(activity.getString(R.string.common_voice))
    }

    fun close() {
        stop()
        recognizer?.destroy()
        recognizer = null
        speech?.shutdown()
        speech = null
        ready = false
    }

    /** Call on every change of the agent: reads what is new, and listens when it is the person's turn. */
    fun update(working: Boolean, approval: Boolean, question: String?, answer: String?) {
        val words = when {
            approval -> activity.getString(R.string.asst_voice_need_approval)
            question != null -> question
            !working -> answer
            else -> null
        }
        waiting = approval || (working && question == null)
        val fresh = words != null && words != said
        if (words != null) said = words
        if (!on) return
        if (waiting && listening) {
            listening = false
            recognizer?.cancel()
        }
        if (fresh && ready) {
            speaking = true
            recognizer?.cancel()
            listening = false
            speech?.speak(words!!.take(600), TextToSpeech.QUEUE_FLUSH, null, "agent")
        } else if (!waiting && !speaking && !listening) {
            listen()
        }
    }

    private fun spoken() {
        activity.runOnUiThread {
            speaking = false
            if (on && !waiting) listen()
        }
    }

    private fun listen() {
        val made = recognizer ?: SpeechRecognizer.createSpeechRecognizer(activity).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        listening = true
        made.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM),
        )
    }

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()

    private val listener = object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            listening = false
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (on && !text.isNullOrBlank()) heard(text)
        }

        override fun onError(error: Int) {
            if (!on || !listening) return
            stop()
            toast(activity.getString(R.string.asst_voice_stopped_nothing))
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private companion object {
        const val REQUEST = 7431
    }
}
