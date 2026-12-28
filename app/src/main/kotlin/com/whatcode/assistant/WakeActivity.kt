package com.whatcode.assistant

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager

/** The bubble over other apps after the wake phrase, when WhatCode is not the phone's assistant. It cannot read the screen. */
class WakeActivity : Activity(), AssistPanel.Host {

    private val panel by lazy { AssistPanel(this, this) }

    override val woken = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setContentView(panel.view())
        panel.shown()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        panel.hidden()
        panel.destroy()
        super.onDestroy()
    }

    override fun dismiss() = finish()

    override fun open(intent: Intent) = startActivity(intent)
}
