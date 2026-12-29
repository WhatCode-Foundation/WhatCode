package com.whatcode.assistant

import android.content.Context
import android.speech.tts.TextToSpeech
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.ui.AppTheme

/** Reads single messages aloud with the phone's reading voice, and says so when there is none. */
object Speaker {

    private var speech: TextToSpeech? = null
    private var ready = false
    private var waiting: String? = null

    fun say(context: Context, words: String) {
        val app = context.applicationContext
        val made = speech
        if (made != null && ready) return speak(app, made, words)
        waiting = words
        if (made != null) return
        speech = TextToSpeech(app) { status ->
            val engine = speech
            ready = status == TextToSpeech.SUCCESS
            val next = waiting
            waiting = null
            if (!ready) {
                speech = null
                Toast.makeText(app, R.string.asst_no_voice, Toast.LENGTH_LONG).show()
            } else if (engine != null && next != null) {
                speak(app, engine, next)
            }
        }
    }

    private fun speak(context: Context, engine: TextToSpeech, words: String) {
        if (engine.speak(words.take(MAX), TextToSpeech.QUEUE_FLUSH, null, "message") != TextToSpeech.SUCCESS) {
            Toast.makeText(context, R.string.asst_no_voice, Toast.LENGTH_LONG).show()
        }
    }

    fun stop() {
        waiting = null
        speech?.stop()
    }

    /** A small "Read aloud" line to put under a message. */
    fun button(context: Context, words: String): TextView = TextView(context).apply {
        text = "\uD83D\uDD0A " + context.getString(R.string.asst_read_aloud)
        textSize = 13f
        setTextColor(AppTheme.palette(context).text)
        val pad = (8 * context.resources.displayMetrics.density).toInt()
        setPadding(pad, pad / 2, pad, pad)
        setOnClickListener { say(context, words) }
    }

    private const val MAX = 3_500
}
