package com.whatcode.assistant

import com.whatcode.ui.ui
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import com.whatcode.R

/**
 * Talk with the agent: listen until the person sends what was heard, read the answer aloud, listen again.
 * Approvals are never taken by voice.
 */
class AgentVoice(
    private val activity: Activity,
    private val heard: (String) -> Unit,
    private val changed: () -> Unit,
) {
    enum class Phase { LISTENING, PAUSED, SENDING, SPEAKING, WAITING }

    var on = false
        private set
    private var paused = false
    private var sending = false
    /** Pieces heard and not yet sent, and the words of the piece that is being said. */
    private val kept = ArrayList<String>()
    private var partial = ""
    private var misses = 0
    private val main = Handler(Looper.getMainLooper())
    private val again = Runnable { if (on && listening) listen() }

    val transcript: String get() = (kept + partial).filter { it.isNotBlank() }.joinToString(" ")
    val phase: Phase get() = when {
        sending -> Phase.SENDING
        speaking -> Phase.SPEAKING
        waiting -> Phase.WAITING
        paused -> Phase.PAUSED
        else -> Phase.LISTENING
    }
    val canSend: Boolean get() = !waiting && !sending && transcript.isNotEmpty()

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
        if (speech == null) speech = TextToSpeech(activity) { ready = it == TextToSpeech.SUCCESS }.apply {
            setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) = spoken()

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) = spoken()
            })
        }
        if (!waiting) listen()
        changed()
    }

    fun togglePause() {
        if (!on || sending) return
        paused = !paused
        if (paused) {
            hush()
        } else {
            misses = 0
            if (!waiting && !speaking) listen()
        }
        changed()
    }

    /** Sends what was heard. While the microphone is open, the last words are waited for first. */
    fun send() {
        if (!canSend) return
        if (listening) {
            sending = true
            recognizer?.stopListening()
            changed()
        } else {
            deliver()
        }
    }

    /** Closes the microphone, keeping the words it had so far. */
    private fun hush() {
        if (partial.isNotBlank()) kept.add(partial)
        partial = ""
        listening = false
        main.removeCallbacks(again)
        recognizer?.cancel()
    }

    private fun deliver() {
        val text = transcript
        kept.clear()
        partial = ""
        sending = false
        if (text.isNotEmpty()) heard(text)
        if (on && !paused && !waiting && !speaking && !listening) listen()
        changed()
    }

    fun stop() {
        on = false
        listening = false
        speaking = false
        paused = false
        sending = false
        kept.clear()
        partial = ""
        misses = 0
        main.removeCallbacks(again)
        recognizer?.cancel()
        speech?.stop()
        changed()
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
        if (waiting && listening) hush()
        if (fresh && ready) {
            speaking = true
            sending = false
            hush()
            speech?.speak(words!!.take(600), TextToSpeech.QUEUE_FLUSH, null, "agent")
        } else if (!waiting && !speaking && !listening && !paused) {
            listen()
        }
        changed()
    }

    private fun spoken() {
        activity.runOnUiThread {
            speaking = false
            if (on && !waiting && !paused) listen()
            if (on) changed()
        }
    }

    private fun listen() {
        val made = recognizer ?: SpeechRecognizer.createSpeechRecognizer(activity).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        listening = true
        main.removeCallbacks(again)
        made.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true),
        )
    }

    private fun toast(text: String) = Toast.makeText(activity, activity.ui(text), Toast.LENGTH_LONG).show()

    private val listener = object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            if (!on || !listening) return
            listening = false
            misses = 0
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            partial = ""
            if (!text.isNullOrBlank()) kept.add(text)
            if (sending) return deliver()
            listen()
            changed()
        }

        override fun onError(error: Int) {
            if (!on || !listening) return
            if (sending) {
                if (partial.isNotBlank()) kept.add(partial)
                partial = ""
                listening = false
                return deliver()
            }
            if (partial.isNotBlank()) kept.add(partial)
            partial = ""
            val passing = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT
            // A silence ends the recognizer's turn, not the person's: open the microphone again, a few times.
            if (passing && ++misses <= MAX_MISSES) {
                main.postDelayed(again, 300L)
            } else {
                listening = false
                paused = true
                toast(activity.getString(R.string.asst_voice_paused_nothing))
            }
            changed()
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!on || !listening) return
            partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            changed()
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private companion object {
        const val REQUEST = 7431
        const val MAX_MISSES = 5
    }
}
