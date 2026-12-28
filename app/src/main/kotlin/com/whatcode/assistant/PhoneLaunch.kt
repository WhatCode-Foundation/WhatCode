package com.whatcode.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import com.whatcode.R
import com.whatcode.settings.ExperimentalActivity

/** What the system opens when WhatCode is the phone's assistant and the person calls for it. It shows nothing. */
class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = assistantSettings(this)
        val service = PhoneService.running
        if (settings.enabled && settings.phone && service != null) {
            service.summon()
        } else {
            Toast.makeText(this, R.string.asst_phone_setup, Toast.LENGTH_LONG).show()
            startActivity(Intent(this, ExperimentalActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }
}

/** Asks for the microphone for the bubble outside WhatCode, which as a service cannot ask itself. */
class MicPermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            PhoneService.running?.summon()
        } else {
            Toast.makeText(this, R.string.asst_dict_mic_denied, Toast.LENGTH_LONG).show()
        }
        finish()
    }
}
