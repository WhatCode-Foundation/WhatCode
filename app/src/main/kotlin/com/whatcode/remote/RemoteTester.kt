package com.whatcode.remote

import com.whatcode.ui.ui
import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import com.whatcode.R
import com.whatcode.ui.AppTheme

/**
 * Runs the Test of a connection off the main thread and shows what happened in [status]: it worked, what failed in plain
 * words, or a question (trust this server? what is the password?). Used by the connection pop-up and by the list.
 * A test that is cancelled is not waited for; its answer is thrown away.
 */
class RemoteTester(
    private val activity: Activity,
    private val store: RemoteStore,
    private val status: TextView,
    private val onBusy: (Boolean) -> Unit = {},
) {
    private val palette = AppTheme.palette(activity)
    private var token = 0

    var running = false
        private set

    fun start(connection: RemoteConnection, typed: String? = null) {
        val mine = ++token
        running = true
        onBusy(true)
        status.setTextColor(palette.muted)
        status.text = activity.getString(R.string.remote_connecting_to, connection.host)
        Thread {
            val result = RemoteCheck(store).run(connection, typed)
            activity.runOnUiThread {
                if (mine != token || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                running = false
                onBusy(false)
                show(connection, typed, result)
            }
        }.start()
    }

    fun cancel() {
        if (!running) return
        token++
        running = false
        onBusy(false)
        status.setTextColor(palette.muted)
        status.text = activity.getString(R.string.remote_cancelled)
    }

    /** The screen is going away: nothing more is shown. */
    fun stop() {
        token++
        running = false
    }

    private fun show(c: RemoteConnection, typed: String?, result: CheckResult) {
        when (result) {
            is CheckResult.Connected -> {
                status.setTextColor(palette.text)
                status.text = status.context.ui(result.summary)
            }
            is CheckResult.NeedsTrust -> askTrust(c, typed, result)
            is CheckResult.Failed -> failed(c, typed, result.failure)
        }
    }

    private fun failed(c: RemoteConnection, typed: String?, failure: RemoteFailure) {
        if (failure.kind == FailureKind.NEEDS_PASSWORD) {
            askPassword(c)
            return
        }
        status.setTextColor(palette.accent)
        status.text = status.context.ui(failure.message)
        if (failure.kind == FailureKind.HOST_KEY_CHANGED || failure.kind == FailureKind.CERT_CHANGED) warnChanged(c, typed, failure)
    }

    private fun askTrust(c: RemoteConnection, typed: String?, needs: CheckResult.NeedsTrust) {
        status.setTextColor(palette.muted)
        status.text = activity.getString(R.string.remote_waiting_trust)
        val what = if (needs.ssh) activity.getString(R.string.remote_host_key) else activity.getString(R.string.remote_certificate)
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle(if (needs.ssh) activity.getString(R.string.remote_trust_server_title) else activity.getString(R.string.remote_trust_cert_title))
            .setMessage(activity.getString(R.string.remote_trust_test_message, c.host, c.port, what, needs.identity.details))
            .setPositiveButton(activity.getString(R.string.remote_trust)) { _, _ ->
                store.trust(c.id, needs.identity.fingerprint)
                start(c, typed)
            }
            .setNegativeButton(activity.getString(R.string.remote_do_not_trust)) { _, _ -> refused() }
            .setOnCancelListener { refused() }
            .show()
        AppTheme.styleDialog(dialog, activity)
    }

    private fun refused() {
        status.setTextColor(palette.accent)
        status.text = activity.getString(R.string.remote_not_trusted)
    }

    private fun askPassword(c: RemoteConnection) {
        status.setTextColor(palette.muted)
        status.text = activity.getString(R.string.remote_type_password)
        val input = EditText(activity).apply {
            hint = activity.getString(R.string.remote_password_for, c.user.ifBlank { activity.getString(R.string.remote_this_server) })
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val box = FrameLayout(activity).apply {
            val side = (20 * resources.displayMetrics.density).toInt()
            setPadding(side, (8 * resources.displayMetrics.density).toInt(), side, 0)
            addView(input)
        }
        val dialog = AppTheme.dialogBuilder(activity).setTitle(activity.getString(R.string.remote_password)).setView(box)
            .setPositiveButton(activity.getString(R.string.remote_connect)) { _, _ ->
                val typed = input.text.toString()
                if (typed.isEmpty()) {
                    status.text = activity.getString(R.string.remote_no_password_typed)
                } else {
                    start(c, typed)
                }
            }
            .setNegativeButton(activity.getString(R.string.common_cancel)) { _, _ -> status.text = activity.getString(R.string.remote_cancelled) }
            .show()
        AppTheme.styleDialog(dialog, activity)
    }

    /** The server is not who it was: a loud warning, and a deliberate way to look again. */
    private fun warnChanged(c: RemoteConnection, typed: String?, failure: RemoteFailure) {
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.remote_server_changed_title))
            .setMessage(activity.getString(R.string.remote_server_changed_message, failure.message))
            .setPositiveButton(activity.getString(R.string.remote_keep_refusing), null)
            .setNeutralButton(activity.getString(R.string.remote_forget_old)) { _, _ ->
                store.trust(c.id, null)
                start(c, typed)
            }
            .show()
        AppTheme.styleDialog(dialog, activity)
    }
}
