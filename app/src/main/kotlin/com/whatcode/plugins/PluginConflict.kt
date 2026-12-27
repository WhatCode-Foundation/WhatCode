package com.whatcode.plugins

import android.app.Activity
import com.whatcode.ui.AppTheme

/** Tells the person which plugins to turn off before [manifest] can be on. */
object PluginConflict {
    fun show(activity: Activity, manifest: PluginManifest, others: List<InstalledPlugin>, closed: () -> Unit = {}) {
        val names = others.joinToString(", ") { it.manifest.name }
        AppTheme.dialogBuilder(activity)
            .setTitle("${manifest.name} is off")
            .setMessage("$names changes the same screens. Turn off $names first, then turn on ${manifest.name}.")
            .setPositiveButton("OK", null)
            .setOnDismissListener { closed() }
            .show()
    }
}
