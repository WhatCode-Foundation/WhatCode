package com.whatcode.plugins

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.AdapterView
import com.whatcode.MainActivity
import com.whatcode.R
import com.whatcode.assistant.Screen
import com.whatcode.editor.CodeEditText
import com.whatcode.plugins.api.ApiError
import com.whatcode.plugins.api.ApiResult
import com.whatcode.plugins.api.Drawing
import com.whatcode.plugins.api.ScreenSurface
import com.whatcode.plugins.ui.PluginUiView
import com.whatcode.plugins.ui.UiValues
import com.whatcode.ui.AppTheme
import java.io.File
import java.lang.ref.WeakReference

/**
 * The screen in front, as plugins see and change it. Screens that hold accounts, permissions, settings or updates are
 * closed to them, so a plugin cannot give itself more than the person allowed.
 */
object PluginScreenLayer : ScreenSurface {

    private val main = Handler(Looper.getMainLooper())
    private var front = WeakReference<Activity>(null)
    private val drawings = LinkedHashMap<String, Drawing>()
    private val hidden = HashSet<String>()
    private val values = HashMap<String, UiValues>()
    private var layer: View? = null
    private var elements = emptyList<com.whatcode.assistant.Element>()
    private var readOn = ""

    private val CLOSED = listOf("settings.", "plugins.", "update.", "remote.", "hosting.", "run.LanShare", "Crash")

    fun install(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                front = WeakReference(activity)
                main.post { refresh() }
            }

            override fun onActivityPaused(activity: Activity) {
                detach()
                if (front.get() === activity) front = WeakReference(null)
            }

            override fun onActivityStopped(activity: Activity) {
                // The microphone is not held once the app has left the front.
                main.post { if (front.get() == null) PluginRecorder.stopAll() }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    fun activity(): Activity? = front.get()

    private fun name(activity: Activity): String =
        (activity as? MainActivity)?.screenName() ?: activity.javaClass.simpleName.removeSuffix("Activity").lowercase()

    private fun closed(activity: Activity): Boolean {
        val path = activity.javaClass.name.removePrefix("com.whatcode.")
        return CLOSED.any { path.startsWith(it) }
    }

    /** Draws what belongs on the screen in front, again. */
    fun refresh() {
        detach()
        val activity = front.get() ?: return
        if (closed(activity)) return
        val screen = name(activity)
        val wanted = drawings.values.filter { (it.screen == "*" || it.screen == screen) && key(it) !in hidden }
        if (wanted.isEmpty()) return
        val palette = AppTheme.palette(activity)
        val density = activity.resources.displayMetrics.density
        val pad = (12 * density).toInt()
        val frame = FrameLayout(activity)
        val top = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val bottom = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        frame.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        frame.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        for (d in wanted.sortedBy { it.place == "cover" }) {
            val box = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(palette.background)
                setPadding(pad, pad, pad, pad)
                isClickable = true
            }
            val bar = LinearLayout(activity)
            bar.addView(TextView(activity).apply { text = activity.getString(R.string.plg_layer_drawn_by, d.plugin); setTextColor(palette.muted) }, LinearLayout.LayoutParams(0, -2, 1f))
            bar.addView(Button(activity).apply {
                text = activity.getString(if (d.place == "cover") R.string.plg_layer_show_original else R.string.plg_layer_hide)
                setOnClickListener { hidden.add(key(d)); refresh() }
            })
            box.addView(bar)
            val kept = values.getOrPut(key(d)) { UiValues() }
            val body = FrameLayout(activity)
            PluginUiView(activity, palette, kept) { a, item -> d.onAction(a, item, kept.snapshot()) }.renderInto(body, d.document)
            box.addView(ScrollView(activity).apply { addView(body) })
            when (d.place) {
                "cover" -> frame.addView(box, FrameLayout.LayoutParams(-1, -1))
                "top" -> top.addView(box)
                else -> bottom.addView(box)
            }
        }
        @Suppress("DEPRECATION")
        activity.window.decorView.rootWindowInsets?.let { frame.setPadding(0, it.systemWindowInsetTop, 0, it.systemWindowInsetBottom) }
        activity.findViewById<ViewGroup>(android.R.id.content).addView(frame, ViewGroup.LayoutParams(-1, -1))
        layer = frame
    }

    private fun detach() {
        layer?.let { (it.parent as? ViewGroup)?.removeView(it) }
        layer = null
    }

    private fun key(d: Drawing) = "${d.plugin}/${d.id}"

    private fun refuse(message: String) = ApiResult.Err(ApiError.UNAVAILABLE, message)

    private fun onFront(done: (ApiResult) -> Unit, block: (Activity) -> ApiResult) {
        main.post {
            val activity = front.get()
            done(
                when {
                    activity == null -> refuse("WhatCode is not in front.")
                    closed(activity) -> refuse("Plugins cannot reach this screen.")
                    else -> block(activity)
                },
            )
        }
    }

    override fun read(done: (ApiResult) -> Unit) = onFront(done) { activity ->
        elements = Screen.read(activity, layer)
        readOn = name(activity)
        ApiResult.Ok(mapOf("screen" to readOn, "elements" to elements.map { mapOf("number" to it.number, "role" to it.role, "label" to it.label) }))
    }

    /** The view of element [number], when it may be pressed or typed into. */
    private fun target(activity: Activity, number: Int, use: (View) -> ApiResult): ApiResult {
        val screen = name(activity)
        if (screen == "terminal" || screen == "agent" || screen == "assistant") return refuse("Plugins cannot press or type on this screen.")
        if (Screen.windows(activity, layer).size > 1) return refuse("A dialog or menu is open. The person answers it.")
        val view = elements.firstOrNull { it.number == number }?.view
        if (screen != readOn || view == null || !view.isShown) return refuse("Read the screen again.")
        var v: View? = view
        while (v != null) {
            // The orb's cards hold approvals, which only the person gives.
            if (v === com.whatcode.assistant.Assistant.layer()?.root) return refuse("Plugins cannot press this.")
            val kind = v.javaClass.name
            if (kind.startsWith("com.whatcode.terminal.") || kind.startsWith("com.whatcode.assistant.")) return refuse("Plugins cannot press this.")
            v = v.parent as? View
        }
        return use(view)
    }

    override fun press(number: Int, done: (ApiResult) -> Unit) = onFront(done) { activity ->
        target(activity, number) { view ->
            val list = view.parent as? AdapterView<*>
            val pressed = if (list != null) {
                val at = list.getPositionForView(view)
                list.performItemClick(view, at, list.getItemIdAtPosition(at))
            } else view.performClick()
            if (pressed) ApiResult.Ok() else refuse("That cannot be pressed.")
        }
    }

    override fun type(number: Int, text: String, done: (ApiResult) -> Unit) = onFront(done) { activity ->
        target(activity, number) { view ->
            if (view !is EditText || view is CodeEditText || Screen.secret(view)) refuse("Text can only go into an ordinary text field. Use whatcode.editor for code.")
            else {
                view.setText(text)
                ApiResult.Ok()
            }
        }
    }

    override fun draw(drawing: Drawing, done: (ApiResult) -> Unit) {
        main.post {
            if (key(drawing) !in drawings && drawings.values.count { it.plugin == drawing.plugin } >= 4) {
                done(ApiResult.Err(ApiError.QUOTA_EXCEEDED, "A plugin can draw 4 things on screens."))
            } else {
                drawings[key(drawing)] = drawing
                refresh()
                done(ApiResult.Ok())
            }
        }
    }

    override fun remove(plugin: String, id: String, done: (ApiResult) -> Unit) {
        main.post {
            drawings.remove("$plugin/$id")
            hidden.remove("$plugin/$id")
            refresh()
            done(ApiResult.Ok())
        }
    }

    override fun clear(plugin: String) {
        main.post {
            drawings.keys.removeAll { it.startsWith("$plugin/") }
            hidden.removeAll { it.startsWith("$plugin/") }
            refresh()
        }
    }
}

/** One recording and one playing file at a time, for plugins. */
object PluginRecorder {
    private val main = Handler(Looper.getMainLooper())
    private var recorder: MediaRecorder? = null
    private var recording: String? = null
    private var player: MediaPlayer? = null
    private var playing: String? = null

    @Synchronized
    fun record(plugin: String, file: File, seconds: Int): String? {
        val activity = PluginScreenLayer.activity() ?: return "WhatCode is not in front."
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            main.post { activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7391) }
            return "Allow the microphone, then try again."
        }
        if (recorder != null) return "A recording is already running."
        val made = MediaRecorder()
        return try {
            made.setAudioSource(MediaRecorder.AudioSource.MIC)
            made.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            made.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            made.setOutputFile(file.absolutePath)
            made.setMaxDuration(seconds * 1000)
            made.setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) stopRecording(plugin) }
            made.prepare()
            made.start()
            recorder = made
            recording = plugin
            main.post { Toast.makeText(activity, activity.getString(R.string.plg_recording_toast, plugin), Toast.LENGTH_LONG).show() }
            null
        } catch (e: Exception) {
            made.release()
            "The phone could not start recording."
        }
    }

    @Synchronized
    fun stopRecording(plugin: String): String? {
        val current = recorder
        if (current == null || recording != plugin) return "This plugin is not recording."
        recorder = null
        recording = null
        return try {
            current.stop()
            null
        } catch (e: RuntimeException) {
            "Nothing was recorded."
        } finally {
            current.release()
        }
    }

    @Synchronized
    fun play(plugin: String, file: File): String? {
        endPlaying()
        val made = MediaPlayer()
        return try {
            made.setDataSource(file.absolutePath)
            made.prepare()
            made.setOnCompletionListener { endPlaying() }
            made.start()
            player = made
            playing = plugin
            null
        } catch (e: Exception) {
            made.release()
            "That file cannot be played."
        }
    }

    @Synchronized
    private fun endPlaying() {
        player?.release()
        player = null
        playing = null
    }

    @Synchronized
    fun stop(plugin: String) {
        if (playing == plugin) endPlaying()
        stopRecording(plugin)
    }

    @Synchronized
    fun stopAll() {
        recording?.let { stopRecording(it) }
        endPlaying()
    }
}
