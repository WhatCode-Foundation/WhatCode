package com.whatcode.plugins

import android.app.Activity
import com.whatcode.R
import com.whatcode.ui.AppTheme

/** Tells the person what to do before a plugin can be turned on or off. */
object PluginConflict {
    fun show(activity: Activity, store: PluginStore, manifest: PluginManifest, on: Boolean, closed: () -> Unit = {}) {
        val name = manifest.name
        val lines = ArrayList<String>()
        if (on) {
            val clash = store.conflicts(manifest).joinToString(", ") { it.manifest.name }
            if (clash.isNotEmpty()) lines.add(activity.getString(R.string.plg_conflict_clash, clash))
            val needed = store.missing(manifest).joinToString(", ") { store.get(it)?.manifest?.name ?: it }
            if (needed.isNotEmpty()) lines.add(activity.getString(R.string.plg_conflict_needs, name, needed))
        } else {
            val users = store.dependents(manifest).joinToString(", ") { it.manifest.name }
            if (users.isNotEmpty()) lines.add(activity.getString(R.string.plg_conflict_dependents, users, name))
        }
        if (lines.isEmpty()) return closed()
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(if (on) R.string.plg_conflict_title_off else R.string.plg_conflict_title_on, name))
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton(R.string.plg_ok, null)
            .setOnDismissListener { closed() }
            .show()
    }
}
