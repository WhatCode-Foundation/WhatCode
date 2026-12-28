package com.whatcode.assistant

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import com.whatcode.R

/** Asks for the microphone for the bubble outside WhatCode, which as a service cannot ask itself. */
class MicPermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        AssistService.micRefused = !granted
        if (!granted) Toast.makeText(this, R.string.asst_dict_mic_denied, Toast.LENGTH_LONG).show()
        // Comes back either way: without the microphone the bubble still takes typing.
        AssistService.running?.summon()
        finish()
    }
}
