package com.whatcode.accessibility

import android.view.inspector.WindowInspector
import android.view.ViewGroup
import android.view.View
import android.os.Looper
import android.os.Handler
import com.whatcode.git.GitSshSetup
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import com.whatcode.CrashReport
import com.whatcode.assistant.Assistant
import com.whatcode.assistant.Wake
import com.whatcode.assistant.assistantSettings

/** Watches every screen of the app, so that its touch targets are large enough. */
class WhatCodeApp : Application() {
    private val activities = HashSet<Activity>()

    /** Draws every window again. Before Android 10 only the screens can be reached, not their dialogs. */
    private fun repaint() {
        fun all(view: View) {
            view.invalidate()
            if (view is ViewGroup) for (i in 0 until view.childCount) all(view.getChildAt(i))
        }
        if (Build.VERSION.SDK_INT >= 29) WindowInspector.getGlobalWindowViews().forEach { all(it) }
        else activities.forEach { all(it.window.decorView) }
    }

    // Before anything else of the app, so that a crash while it is starting is reported too.
    override fun attachBaseContext(base: Context) {
        val wrapped = com.whatcode.ui.AppLocale.wrap(base)
        super.attachBaseContext(wrapped)
        CrashReport.install(wrapped)
    }

    override fun onCreate() {
        super.onCreate()
        com.whatcode.tools.Tools.load(this)
        // Before the first notification or screen, so that both have the icons of plugins.
        com.whatcode.plugins.PluginContributions.ensureLoaded(this)
        // Icons are looked up as they are drawn, so a change of plugins only needs the windows drawn again.
        val main = Handler(Looper.getMainLooper())
        com.whatcode.plugins.PluginContributions.listen { main.post { repaint() } }
        GitSshSetup.install(this)
        // The process that shows a report has a colon in its name; only the app's own process looks for one.
        if (Build.VERSION.SDK_INT < 28 || getProcessName() == packageName) CrashReport.showLastExit(this)
        Assistant.install(this)
        com.whatcode.plugins.PluginScreenLayer.install(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                TouchTargets.watch(activity.window.decorView)
                // A microphone service may only be started while the app is shown.
                if (activity !is com.whatcode.assistant.WakeActivity && assistantSettings(activity).wake) Wake.sync(activity)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) { activities.add(activity) }
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) { activities.remove(activity) }
        })
    }
}
