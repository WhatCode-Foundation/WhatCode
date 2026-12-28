package com.whatcode.assistant

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.R
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.settings.AssistantActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.ui
import java.io.IOException

/** The text the system hands over for the screen in front, with where each piece is. Password fields are left out. */
internal object ScreenText {
    private const val MAX_NODES = 250
    private const val MAX_DEPTH = 40

    /** A piece of text on the screen and where it is. */
    class Seen(val bounds: Rect, val info: PhoneNode)

    fun read(structure: AssistStructure): List<Seen> {
        val out = ArrayList<Seen>()
        fun walk(node: AssistStructure.ViewNode, left: Int, top: Int, depth: Int) {
            if (out.size >= MAX_NODES || depth > MAX_DEPTH || node.visibility != View.VISIBLE) return
            val x = left + node.left
            val y = top + node.top
            val text = if (secret(node)) "" else (node.text?.takeIf { it.isNotEmpty() } ?: node.contentDescription ?: node.hint ?: "").toString()
            if (text.isNotBlank()) {
                val role = node.className?.substringAfterLast('.').orEmpty()
                out.add(Seen(Rect(x, y, x + node.width, y + node.height), PhoneNode(out.size + 1, role, text)))
            }
            for (i in 0 until node.childCount) walk(node.getChildAt(i), x - node.scrollX, y - node.scrollY, depth + 1)
        }
        for (i in 0 until structure.windowNodeCount) {
            val w = structure.getWindowNodeAt(i)
            walk(w.rootViewNode, w.left, w.top, 0)
        }
        return out
    }

    private fun secret(node: AssistStructure.ViewNode): Boolean {
        val type = node.inputType
        val variation = type and InputType.TYPE_MASK_VARIATION
        val html = node.htmlInfo?.attributes?.any { it.first == "type" && it.second.equals("password", true) } == true
        return html || when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }
}
