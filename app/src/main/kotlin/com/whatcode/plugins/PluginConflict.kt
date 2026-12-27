package com.whatcode.plugins

import android.app.Activity
import com.whatcode.ui.AppTheme

/** Tells the person what to do before a plugin can be turned on or off. */
object PluginConflict {
    fun show(activity: Activity, store: PluginStore, manifest: PluginManifest, on: Boolean, closed: () -> Unit = {}) {
        val name = manifest.name
        val lines = ArrayList<String>()
        if (on) {
            val clash = store.conflicts(manifest).joinToString(", ") { it.manifest.name }
            if (clash.isNotEmpty()) lines.add("$clash changes the same screens. Turn off $clash first.")
            val needed = store.missing(manifest).joinToString(", ") { store.get(it)?.manifest?.name ?: it }
            if (needed.isNotEmpty()) lines.add("$name needs $needed installed and on.")
        } else {
            val users = store.dependents(manifest).joinToString(", ") { it.manifest.name }
            if (users.isNotEmpty()) lines.add("$users needs $name. Turn off $users first.")
        }
        if (lines.isEmpty()) return closed()
        AppTheme.dialogBuilder(activity)
            .setTitle(if (on) "$name is off" else "$name is still on")
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton("OK", null)
            .setOnDismissListener { closed() }
            .show()
    }
}
