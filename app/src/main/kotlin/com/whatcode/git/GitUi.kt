package com.whatcode.git

import com.whatcode.ui.Glyph
import com.whatcode.ui.ui
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.MainActivity
import com.whatcode.R
import com.whatcode.ui.AppTheme

/** Colours, words and dialogs the git screens share. */
object GitUi {
    const val ADDED = 0xFF3FB950.toInt()
    const val MODIFIED = 0xFFD29922.toInt()
    const val DELETED = 0xFFF85149.toInt()
    const val RENAMED = 0xFF58A6FF.toInt()
    const val CONFLICT = 0xFFFF7B72.toInt()

    /** The colour of a status letter (A, M, D, R, C, U, T). */
    fun letterColor(letter: Char): Int = when (letter) {
        'A', 'U' -> ADDED
        'M', 'T' -> MODIFIED
        'D' -> DELETED
        'R', 'C' -> if (letter == 'C') CONFLICT else RENAMED
        else -> MODIFIED
    }

    /** Lane colours of the history graph. */
    val LANES = intArrayOf(
        0xFF58A6FF.toInt(), 0xFF3FB950.toInt(), 0xFFD29922.toInt(), 0xFFBC8CFF.toInt(),
        0xFFFF7B72.toInt(), 0xFF39C5CF.toInt(), 0xFFFFA657.toInt(), 0xFFF778BA.toInt(),
    )

    fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    /** `3 min ago`, `2 days ago`, `5 months ago`: [seconds] is seconds since 1970. */
    fun ago(context: Context, seconds: Long, now: Long = System.currentTimeMillis() / 1000): String {
        if (seconds <= 0) return ""
        val d = (now - seconds).coerceAtLeast(0)
        return when {
            d < 60 -> context.getString(com.whatcode.R.string.sc_now)
            d < 3600 -> context.getString(com.whatcode.R.string.sc_min_ago, d / 60)
            d < 86400 -> context.getString(com.whatcode.R.string.sc_h_ago, d / 3600)
            d < 86400 * 30 -> context.getString(com.whatcode.R.string.sc_d_ago, d / 86400)
            d < 86400 * 365 -> context.getString(com.whatcode.R.string.sc_mo_ago, d / (86400 * 30))
            else -> context.getString(com.whatcode.R.string.sc_y_ago, d / (86400 * 365))
        }
    }

    fun toast(context: Context, text: String) = Toast.makeText(context, context.ui(text), Toast.LENGTH_LONG).show()

    fun copy(context: Context, label: String, text: String) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
        toast(context, context.getString(R.string.common_copied))
    }

    private fun alive(a: Activity) = !a.isFinishing && !a.isDestroyed

    /** Opens a file in the editor from a git screen, and goes back to the editor, closing the git screens. */
    fun openInEditor(activity: Activity, path: String, line: Int) {
        val opener = GitHub.openFile
        if (opener == null || !opener(path, line)) return toast(activity, activity.getString(R.string.git_outside_folder))
        activity.startActivity(
            Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    /** True when git's words say it stopped because two sides changed the same lines. */
    fun stoppedAtConflict(message: String): Boolean {
        val m = message.lowercase()
        return "conflict (" in m || "automatic merge failed" in m || "could not apply" in m || "could not revert" in m
    }

    /** A message in a dialog, in a mono font that can be selected, for what git said. */
    fun showMessage(activity: Activity, title: String, text: String) {
        if (!alive(activity)) return
        val p = AppTheme.palette(activity)
        val box = TextView(activity).apply {
            this.text = text.trim()
            setTextColor(p.text)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), dp(activity, 8))
        }
        val scroll = ScrollView(activity).apply { addView(box) }
        AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton(activity.getString(R.string.git_ok), null)
            .setNeutralButton(activity.getString(R.string.common_copy)) { _, _ -> copy(activity, "git", text) }
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    fun confirm(activity: Activity, title: String, message: String, action: String, danger: Boolean = false, then: () -> Unit) {
        if (!alive(activity)) return
        val b = AppTheme.dialogBuilder(activity).setTitle(title).setMessage(activity.ui(message)).setNegativeButton(activity.getString(R.string.common_cancel), null)
        b.setPositiveButton(action) { _, _ -> then() }
        val d = b.show()
        AppTheme.styleDialog(d, activity)
        if (danger) d.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.setTextColor(DELETED)
    }

    /** One or more text fields in a dialog. [fields] are (hint, start text, password?). [done] gets the texts in the same order. */
    fun ask(
        activity: Activity,
        title: String,
        fields: List<Triple<String, String, Boolean>>,
        action: String,
        message: String? = null,
        multiline: Boolean = false,
        done: (List<String>) -> Unit,
    ) {
        if (!alive(activity)) return
        val p = AppTheme.palette(activity)
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), 0)
        }
        if (message != null) {
            col.addView(TextView(activity).apply {
                text = context.ui(message)
                setTextColor(p.muted)
                textSize = 13f
                setPadding(0, 0, 0, dp(activity, 8))
            })
        }
        val edits = fields.map { (hint, start, secret) ->
            EditText(activity).apply {
                this.hint = context.ui(hint)
                setText(start)
                setSelection(start.length)
                setTextColor(p.text)
                setHintTextColor(p.muted)
                textSize = 15f
                inputType = when {
                    secret -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    multiline -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                }
                if (multiline) minLines = 3 else setSingleLine()
                gravity = if (multiline) Gravity.TOP else Gravity.CENTER_VERTICAL
            }.also { col.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        }
        val d = AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setView(col)
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .setPositiveButton(action) { _, _ -> done(edits.map { it.text.toString() }) }
            .show()
        AppTheme.styleDialog(d, activity)
    }

    /** A list of choices in a dialog. */
    /** A dialog to write or change several lines of text. */
    fun editText(activity: Activity, title: String, initial: String, action: String, then: (String) -> Unit) {
        if (!alive(activity)) return
        val field = android.widget.EditText(activity).apply {
            setText(initial)
            minLines = 4
            maxLines = 12
            gravity = android.view.Gravity.TOP
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val d = AppTheme.dialogBuilder(activity).setTitle(title).setView(field)
            .setPositiveButton(action) { _, _ -> then(field.text.toString()) }
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .show()
        AppTheme.styleDialog(d, activity)
    }

    fun choose(activity: Activity, title: String?, labels: List<CharSequence>, pick: (Int) -> Unit) {
        if (!alive(activity)) return
        val b = AppTheme.dialogBuilder(activity)
        if (title != null) b.setTitle(title)
        val d = b.setItems(labels.toTypedArray()) { _, i -> pick(i) }.setNegativeButton(activity.getString(R.string.common_cancel), null).show()
        AppTheme.styleDialog(d, activity)
    }

    /** True when git's words say it needs a user name and a password or token. */
    fun needsLogin(message: String): Boolean {
        val m = message.lowercase()
        return "authentication failed" in m || "could not read username" in m || "could not read password" in m ||
            "terminal prompts disabled" in m || "invalid username or password" in m || "http basic: access denied" in m ||
            ("403" in m && "https" in m)
    }

    /** True when git says it does not know who is committing. */
    fun needsIdentity(message: String): Boolean {
        val m = message.lowercase()
        return "tell me who you are" in m || "empty ident name" in m || "unable to auto-detect email" in m || "author identity unknown" in m
    }

    fun smallButton(activity: Activity, palette: AppTheme.Palette, label: String, primary: Boolean = false, tap: () -> Unit): Button =
        Button(activity).apply {
            text = Glyph.of(context.ui(label))
            textSize = 13f
            AppTheme.button(activity, this, palette, primary)
            minHeight = dp(activity, 38)
            minimumHeight = dp(activity, 38)
            setPadding(dp(activity, 12), 0, dp(activity, 12), 0)
            setOnClickListener { tap() }
        }

    fun visible(v: View, on: Boolean) {
        v.visibility = if (on) View.VISIBLE else View.GONE
    }
}
