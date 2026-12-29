package com.whatcode.actions

import android.content.Context
import android.content.Intent
import com.whatcode.R

/** The ready values offered for a field, by the words that name it. Every list also takes a value of one's own. */
object ActionPresets {

    fun of(context: Context, hint: Int): List<String>? = when (hint) {
        R.string.action_at_hint -> listOf("06:00", "07:00", "08:00", "09:00", "12:00", "18:00", "21:00", "22:00")
        R.string.action_days_hint -> listOf("", "mon,tue,wed,thu,fri", "sat,sun")
        R.string.action_below_hint, R.string.action_above_hint -> listOf("", "10", "15", "20", "30", "50", "80", "90")
        R.string.action_on_off_hint -> listOf("on", "off")
        R.string.action_connected_hint -> listOf("connected", "disconnected")
        R.string.action_button_hint -> listOf("back", "home", "recents")
        R.string.action_app_hint -> listOf("") + context.packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(context.packageManager).toString() }.distinct().sortedBy { it.lowercase() }
        else -> null
    }
}
