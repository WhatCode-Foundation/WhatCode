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
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            AssistService.running?.summon()
        } else {
            Toast.makeText(this, R.string.asst_dict_mic_denied, Toast.LENGTH_LONG).show()
        }
        finish()
    }
}
