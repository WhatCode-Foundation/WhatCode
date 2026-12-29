package com.whatcode.assistant

import com.whatcode.tools.ToolOfferActivity
import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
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

/** What the system runs while WhatCode is the phone's assistant. */
class AssistService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        running = this
        Wake.sync(this)
    }

    override fun onShutdown() {
        running = null
        Wake.stop()
        super.onShutdown()
    }

    /** Opens the bubble, with the text of the screen under it. */
    fun summon() = showSession(Bundle(), VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT)

    /** Opens the bubble after the wake phrase. The screen is read only where the person agreed to that. */
    fun wake() = showSession(
        Bundle().apply { putBoolean(WOKEN, true) },
        if (assistantSettings(this).phone) {
            VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT
        } else 0,
    )

    companion object {
        const val WOKEN = "woken"

        var running: AssistService? = null
            private set

        /** Set when the microphone was refused, so that the bubble opens instead of asking again at once. */
        var micRefused = false
    }
}

class AssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AssistSession(this)
}

/** Android asks an assistant to name a speech service. WhatCode has none, so this one only says so. */
class NoRecognitionService : RecognitionService() {
    override fun onStartListening(intent: Intent?, listener: Callback?) {
        runCatching { listener?.error(SpeechRecognizer.ERROR_CLIENT) }
    }

    override fun onCancel(listener: Callback?) {}

    override fun onStopListening(listener: Callback?) {}
}

/** The phone's speech service, passing over [NoRecognitionService] when the system has made it the default. */
object Recognizers {
    /** The other speech services, best first. Empty while the system's default can be used as it is. */
    fun others(context: Context): List<ComponentName> {
        if (!VoiceInteractionService.isActiveService(context, ComponentName(context, AssistService::class.java))) return emptyList()
        return context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            .map { it.serviceInfo }
            .filter { it.packageName != context.packageName }
            .sortedBy {
                when (it.packageName) {
                    "com.google.android.googlequicksearchbox" -> 0
                    "com.google.android.tts" -> 1
                    // Only hears on the device, and turns many apps away.
                    "com.google.android.as" -> 3
                    else -> 2
                }
            }
            .map { ComponentName(it.packageName, it.name) }
    }

    fun create(context: Context, service: ComponentName? = others(context).firstOrNull()): SpeechRecognizer =
        if (service == null) SpeechRecognizer.createSpeechRecognizer(context)
        else SpeechRecognizer.createSpeechRecognizer(context, service)
}

class AssistSession(context: Context) : VoiceInteractionSession(context), AssistPanel.Host {
    private val panel = AssistPanel(context, this)

    /** Whether the wake phrase called this session. */
    override var woken = false
        private set

    override fun onCreateContentView(): View = panel.view()

    /** Whether the screen was already asked for again, so that it happens only once. */
    private var askedAgain = false

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        if (!Tools.on(Tool.ASSISTANT)) {
            context.startActivity(
                Intent(context, ToolOfferActivity::class.java).putExtra(ToolOfferActivity.TOOL, Tool.ASSISTANT.key)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            hide()
            return
        }
        // Some phones open the assistant without asking for the screen, although the person allows it.
        val missed = showFlags and SHOW_WITH_ASSIST == 0 && args?.getBoolean(AssistService.WOKEN) != true
        if (missed && !askedAgain) {
            askedAgain = true
            show(args, showFlags or SHOW_WITH_ASSIST or SHOW_WITH_SCREENSHOT)
            return
        }
        panel.screenNote = "flags $showFlags" + if (askedAgain) ", asked again" else ""
        woken = args?.getBoolean(AssistService.WOKEN) == true
        window?.window?.let {
            it.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) it.setDecorFitsSystemWindows(false)
        }
        panel.shown()
    }

    override fun onHide() {
        askedAgain = false
        panel.hidden()
        super.onHide()
    }

    override fun onDestroy() {
        panel.destroy()
        super.onDestroy()
    }

    @Deprecated("The newer callback calls this one.")
    override fun onHandleAssist(data: Bundle?, structure: AssistStructure?, content: AssistContent?) = panel.assist(structure)

    override fun onHandleScreenshot(screenshot: android.graphics.Bitmap?) = panel.screenshot(screenshot)

    override fun dismiss() = hide()

    override fun open(intent: Intent) = startAssistantActivity(intent)
}
