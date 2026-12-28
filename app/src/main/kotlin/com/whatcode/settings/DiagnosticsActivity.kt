package com.whatcode.settings

import com.whatcode.ui.ui
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.ErrorLog
import com.whatcode.diagnostics.Diagnostics
import com.whatcode.files.SharedFiles
import com.whatcode.ui.SettingsPage

/**
 * Settings > Share diagnostics: shows the report exactly as it would be sent, and hands it as a file to the app the
 * person picks. Nothing leaves the phone without that.
 */
class DiagnosticsActivity : SettingsPage("Share diagnostics") {

    override val emptyExperimental: Boolean get() = false

    private var report: String? = null
    private var failed = false

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun render() {
        content.removeAllViews()
        content.addView(muted(getString(R.string.set_a_diag_intro)))
        val text = report
        if (text == null) {
            content.addView(muted(getString(if (failed) R.string.set_a_diag_failed else R.string.set_a_diag_preparing)))
            return
        }
        content.addView(
            wide(getString(R.string.set_a_diag_share)) { share(text) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(8), 0, dp(4)) },
        )
        content.addView(sectionTitle(getString(R.string.set_a_diag_section_contents)))
        content.addView(TextView(this).apply {
            this.text = context.ui(text)
            setTextColor(colorText)
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
        })
    }

    /** Made again on every return to the page, so that an Environment check run in between is in it. */
    private fun load() {
        val app = applicationContext
        Thread {
            val made = runCatching { Diagnostics.report(app) }.onFailure { ErrorLog.log(app, "Diagnostics", it) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                report = made.getOrNull()
                failed = made.isFailure
                render()
            }
        }.start()
    }

    private fun share(text: String) {
        val shared = runCatching { SharedFiles.share(this, listOf(Diagnostics.write(this, text))) }
            .onFailure { ErrorLog.log(this, "Share diagnostics", it) }
            .getOrDefault(false)
        if (!shared) Toast.makeText(this, getString(R.string.set_a_diag_share_failed), Toast.LENGTH_SHORT).show()
    }
}
