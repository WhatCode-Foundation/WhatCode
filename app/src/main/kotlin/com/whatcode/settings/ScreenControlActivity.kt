package com.whatcode.settings

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.whatcode.R
import com.whatcode.actions.ActionAdb
import com.whatcode.actions.ActionSetupActivity
import com.whatcode.actions.ActionShell
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * Settings > Tools > Screen control: what it is, how it stands, and every way to turn it off. Written for someone who
 * has never heard of debugging, so each row says in plain words what it does.
 */
class ScreenControlActivity : SettingsPage("Screen control") {

    private var checking = false

    /** Back from setting up, or from the system settings. */
    override fun onResume() {
        super.onResume()
        if (built) render()
    }

    override fun render() {
        content.removeAllViews()
        content.addView(muted(getString(R.string.screen_about)))
        content.addView(sectionTitle(ActionShell.status(this)))
        val enabled = ActionShell.enabled(this)
        switchRow(getString(R.string.screen_use), enabled, getString(R.string.screen_use_note)) { turn(it) }
        if (enabled && !ActionShell.ready(this)) row(getString(R.string.screen_set_up), true) { ActionSetupActivity.connect(this) }
        val paired = ActionAdb.paired(this)
        if (enabled && paired) {
            switchRow(getString(R.string.screen_auto), ActionShell.automatic(this), getString(R.string.screen_auto_note)) {
                ActionShell.setAutomatic(this, it)
                render()
            }
        }
        if (enabled && ActionShell.ready(this)) row(getString(if (checking) R.string.screen_checking else R.string.screen_check)) { check() }
        if (paired || Build.VERSION.SDK_INT >= 30) {
            row(getString(R.string.screen_developer)) {
                runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
                    .onFailure { Toast.makeText(this, R.string.action_pair_developer, Toast.LENGTH_LONG).show() }
            }
        }
        if (paired) row(getString(R.string.screen_forget)) { forget() }
        content.addView(muted(getString(R.string.screen_good_to_know)))
    }

    private fun row(label: String, primary: Boolean = false, run: () -> Unit) = content.addView(
        button(label, primary, run),
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )

    private fun turn(on: Boolean) {
        ActionShell.setEnabled(this, on)
        render()
        // Turning it off leaves one thing on that only the person can decide about: they may use it for something else.
        if (on || !ActionAdb.canTurnOff(this)) return
        val dialog = AppTheme.dialogBuilder(this)
            .setTitle(R.string.screen_off_title)
            .setMessage(R.string.screen_off_question)
            .setNegativeButton(R.string.screen_off_leave, null)
            .setPositiveButton(R.string.screen_off_too) { _, _ -> ActionAdb.turnOff(this) }
            .show()
        AppTheme.styleDialog(dialog, this)
    }

    private fun forget() {
        val dialog = AppTheme.dialogBuilder(this)
            .setTitle(R.string.screen_forget)
            .setMessage(R.string.screen_forget_question)
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(R.string.screen_forget_yes) { _, _ ->
                ActionAdb.forget(this)
                render()
            }
            .show()
        AppTheme.styleDialog(dialog, this)
    }

    private fun check() {
        if (checking) return
        checking = true
        render()
        val app = applicationContext
        Thread {
            val result = runCatching { ActionShell.run(app, "true") }
            runOnUiThread {
                checking = false
                val text = result.exceptionOrNull()?.message ?: getString(R.string.screen_works)
                Toast.makeText(app, text, Toast.LENGTH_LONG).show()
                if (!isFinishing && !isDestroyed) render()
            }
        }.start()
    }
}
