package com.whatcode.terminal

import com.whatcode.ui.ui
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.files.JobProgress
import com.whatcode.files.SharedFiles
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import com.whatcode.update.UpdateController
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The guided setup: install Termux, allow the permission, pass the checks. Every step asks first, help only shows
 * when a check fails, and nothing is forced. The screen that owns it passes on [onResume] and [onPermissionResult].
 */
class TerminalSetup(private val activity: Activity) {

    private val handler = Handler(Looper.getMainLooper())
    private var then: (() -> Unit)? = null
    private var waitingForInstall = false
    private var downloading = false
    private var installBox: AlertDialog? = null

    private fun alive() = !activity.isFinishing && !activity.isDestroyed
    private fun toast(msg: String) = Toast.makeText(activity, activity.ui(msg), Toast.LENGTH_LONG).show()
    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()
    private fun AlertDialog.Builder.themed(): AlertDialog = show().also { AppTheme.styleDialog(it, activity) }

    /** The question asked once the first screen is up. */
    fun askWanted(onYes: () -> Unit) {
        val settings = TerminalHub.settings
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.term_setup_ask_title))
            .setMessage(activity.getString(R.string.term_setup_ask_message))
            .setPositiveButton(activity.getString(R.string.term_setup_yes)) { _, _ ->
                settings.ask = com.whatcode.settings.TerminalSettings.Ask.YES
                onYes()
            }
            .setNegativeButton(activity.getString(R.string.term_setup_not_now)) { _, _ -> settings.ask = com.whatcode.settings.TerminalSettings.Ask.LATER }
            .setNeutralButton(activity.getString(R.string.term_setup_never)) { _, _ -> settings.ask = com.whatcode.settings.TerminalSettings.Ask.NEVER }
            .setOnCancelListener { settings.ask = com.whatcode.settings.TerminalSettings.Ask.LATER }
            .themed()
    }

    /** Runs whatever is still missing, then [ready]. */
    fun run(ready: () -> Unit) {
        then = ready
        if (TerminalHub.settings.backend == com.whatcode.settings.TerminalSettings.Backend.BUILTIN) {
            runBuiltin()
            return
        }
        val bridge = TerminalHub.bridge
        when {
            !bridge.installed() -> offerDownload()
            !bridge.permissionGranted() -> requestPermission()
            else -> TerminalHub.ensureServer { failed ->
                if (!alive()) return@ensureServer
                if (failed == null) finish() else showHelp(failed)
            }
        }
    }

    private fun runBuiltin() {
        if (BuiltinEnv.isInstalled(activity)) {
            TerminalHub.ensureServer { failed ->
                if (!alive()) return@ensureServer
                if (failed == null) finish() else showHelp(failed)
            }
            return
        }
        if (downloading) return
        downloading = true
        val cancelled = AtomicBoolean(false)
        val progress = JobProgress()
        progress.current = activity.getString(R.string.term_setup_preparing_alpine)
        val box = BusyDialog(activity, handler, activity.getString(R.string.term_setup_title_setting_up)) { cancelled.set(true) }.withHide()
        box.watch(progress)
        box.start()
        Thread {
            var failure: String? = null
            try {
                BuiltinEnv.install(activity) { msg ->
                    if (cancelled.get()) return@install
                    val at = BuiltinEnv.downloading
                    if (at != null) {
                        if (progress.total != at[1]) progress.begin(JobProgress.Unit.BYTES, at[1])
                        progress.add(at[0] - progress.done)
                    } else if (progress.total > 0) {
                        progress.begin(JobProgress.Unit.BYTES)
                    }
                    progress.current = msg
                }
            } catch (e: Exception) {
                failure = e.message ?: activity.getString(R.string.term_setup_alpine_failed)
            }
            handler.post {
                downloading = false
                box.end()
                if (!alive() || cancelled.get()) return@post
                if (failure != null) {
                    showHelp(CheckOutcome.Failed(TermuxProblem.RUN_FAILED, failure))
                } else {
                    TerminalHub.ensureServer { failed ->
                        if (!alive()) return@ensureServer
                        if (failed == null) finish() else showHelp(failed)
                    }
                }
            }
        }.start()
    }

    private fun finish() {
        val ready = then
        then = null
        ready?.invoke()
    }

    fun requestPermission() = activity.requestPermissions(arrayOf(TermuxBridge.PERMISSION), REQUEST)

    fun onPermissionResult(requestCode: Int) {
        if (requestCode != REQUEST) return
        if (TerminalHub.bridge.permissionGranted()) {
            then?.let { run(it) }
        } else {
            showHelp(CheckOutcome.Failed(TermuxProblem.NO_PERMISSION))
        }
    }

    fun onResume() {
        if (waitingForInstall && TerminalHub.bridge.installed()) {
            waitingForInstall = false
            installBox?.dismiss()
            installBox = null
            toast(activity.getString(R.string.term_setup_termux_installed))
            then?.let { run(it) }
        }
    }

    /** What failed, in plain words, with the way to fix it. */
    fun showHelp(failed: CheckOutcome.Failed) {
        if (!alive()) return
        if (TerminalHub.settings.backend == com.whatcode.settings.TerminalSettings.Backend.BUILTIN) {
            val detail = failed.detail.ifBlank { failed.problem.explanation }
            AppTheme.dialogBuilder(activity)
                .setTitle(activity.getString(R.string.term_setup_builtin_title))
                .setMessage(detail)
                .setPositiveButton(activity.getString(R.string.common_retry)) { _, _ -> then?.let { run(it) } ?: run {} }
                .setNeutralButton(activity.getString(R.string.term_setup_switch_termux)) { _, _ ->
                    TerminalHub.switchBackend(com.whatcode.settings.TerminalSettings.Backend.TERMUX) {
                        then?.let { run(it) } ?: run {}
                    }
                }
                .setNegativeButton(activity.getString(R.string.common_close), null)
                .themed()
            return
        }
        val needsCommand = failed.problem == TermuxProblem.EXTERNAL_APPS_OFF || failed.problem == TermuxProblem.NO_ANSWER
        val message = buildString {
            append(failed.problem.explanation)
            if (failed.detail.isNotBlank() && !needsCommand) append("\n\n").append(failed.detail.take(600))
            if (needsCommand) {
                append(activity.getString(R.string.term_setup_run_command_hint))
                append(ServerFiles.SETUP_COMMAND)
            }
            if (failed.problem == TermuxProblem.NO_PERMISSION) {
                append(activity.getString(R.string.term_setup_permission_hint))
            }
        }
        val builder = AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.term_setup_title))
            .setMessage(activity.ui(message))
            .setPositiveButton(activity.getString(R.string.term_setup_check_again)) { _, _ -> then?.let { run(it) } ?: run {} }
            .setNegativeButton(activity.getString(R.string.common_close), null)
        when {
            needsCommand -> builder.setNeutralButton(activity.getString(R.string.term_setup_copy_and_open)) { _, _ ->
                copyCommand()
                openTermux()
            }
            failed.problem == TermuxProblem.NO_PERMISSION -> builder.setNeutralButton(activity.getString(R.string.term_setup_app_permissions)) { _, _ ->
                activity.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))
                )
            }
            failed.problem == TermuxProblem.NOT_INSTALLED -> builder.setNeutralButton(activity.getString(R.string.term_setup_download_termux)) { _, _ -> offerDownload() }
            else -> builder.setNeutralButton(activity.getString(R.string.term_setup_open_termux)) { _, _ -> openTermux() }
        }
        builder.themed()
    }

    fun copyCommand() {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Termux command", ServerFiles.SETUP_COMMAND))
    }

    fun openTermux() {
        if (!TerminalHub.bridge.openApp()) toast(activity.getString(R.string.term_setup_termux_not_installed))
    }

    // ------------------------------------------------------------------ getting Termux

    fun offerDownload() {
        val ready = apk()
        if (ready.isFile) return offerInstall(ready)
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.term_setup_termux_needed))
            .setMessage(activity.getString(R.string.term_setup_termux_needed_msg))
            .setPositiveButton(activity.getString(R.string.term_setup_yes)) { _, _ -> download() }
            .setNegativeButton(activity.getString(R.string.term_setup_no), null)
            .themed()
    }

    private fun apk() = File(activity.cacheDir, "termux/termux.apk")

    private fun download() {
        if (downloading) return
        downloading = true
        val cancelled = AtomicBoolean(false)
        val progress = JobProgress()
        progress.current = activity.getString(R.string.term_setup_looking_release)
        val box = BusyDialog(activity, handler, activity.getString(R.string.term_setup_downloading_termux)) { cancelled.set(true) }.withHide()
        box.watch(progress)
        box.start()
        Thread {
            var failure: String? = null
            val target = apk()
            try {
                val release = open(TermuxRelease.LATEST_URL).let { c ->
                    try {
                        if (c.responseCode != 200) throw IOException(activity.getString(R.string.term_setup_github_http, c.responseCode))
                        TermuxRelease.parse(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
                    } finally {
                        c.disconnect()
                    }
                }
                val asset = TermuxRelease.pick(release, Build.SUPPORTED_ABIS.toList())
                    ?: throw IOException(activity.getString(R.string.term_setup_no_apk))
                progress.current = asset.name
                progress.setTotal(asset.size)
                val c = open(asset.url)
                try {
                    if (c.responseCode != 200) throw IOException(activity.getString(R.string.term_setup_download_http, c.responseCode))
                    c.inputStream.use { input ->
                        TermuxRelease.save(input, target, asset.size, asset.sha256, { cancelled.get() }) { progress.add(it) }
                    }
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                failure = e.message ?: activity.getString(R.string.term_setup_download_failed)
            }
            handler.post {
                downloading = false
                box.end()
                if (!alive() || cancelled.get()) return@post
                val why = failure
                if (why == null) offerInstall(target) else toast(why)
            }
        }.start()
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "WhatCode")
    }

    private fun offerInstall(file: File) {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        body.addView(TextView(activity).apply {
            text = activity.getString(R.string.term_setup_ready_to_install)
            textSize = 14f
            setTextColor(AppTheme.palette(activity).text)
        })
        val palette = AppTheme.palette(activity)
        val install = Button(activity).apply {
            text = activity.getString(R.string.term_setup_install)
            isAllCaps = false
            textSize = 16f
            setTextColor(palette.onAccent)
            AppTheme.button(activity, this, palette, true)
        }
        body.addView(install, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(16) })
        installBox = AppTheme.dialogBuilder(activity).setTitle(activity.getString(R.string.term_setup_install_termux)).setView(body)
            .setNegativeButton(activity.getString(R.string.common_close), null).themed()
        // The box stays open, so Install can be tapped again after allowing installs.
        install.setOnClickListener {
            if (!activity.packageManager.canRequestPackageInstalls()) {
                UpdateController.promptInstallPermission(
                    activity, activity.getString(R.string.term_setup_allow_unknown),
                )
                return@setOnClickListener
            }
            waitingForInstall = true
            try {
                activity.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(SharedFiles.uriFor(activity, file), "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
            } catch (_: ActivityNotFoundException) {
                toast(activity.getString(R.string.term_setup_no_installer))
            }
        }
    }

    private companion object {
        const val REQUEST = 7301
    }
}
