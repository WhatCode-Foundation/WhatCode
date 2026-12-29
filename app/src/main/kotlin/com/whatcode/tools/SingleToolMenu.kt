package com.whatcode.tools

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import com.whatcode.R
import com.whatcode.settings.SettingsActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/** A \u22EE menu with Settings, for a screen without a menu of its own. It shows only while one tool is left. */
class SingleToolMenu(private val activity: Activity, color: Int) : FrameLayout(activity) {

    init {
        val button = Icons.button(activity, Icon.MORE_VERT, activity.getString(R.string.main_menu), color) { open() }
        addView(button, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        update()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        // The tools may have changed while another screen was in front.
        if (visibility == View.VISIBLE) update()
    }

    private fun update() {
        visibility = if (Tools.single(activity)) View.VISIBLE else View.GONE
    }

    private fun open() {
        val popup = AppTheme.popup(activity, this, Gravity.END)
        popup.menu.add(R.string.main_settings)
        popup.setOnMenuItemClickListener {
            activity.startActivity(Intent(activity, SettingsActivity::class.java))
            true
        }
        popup.show()
    }
}
