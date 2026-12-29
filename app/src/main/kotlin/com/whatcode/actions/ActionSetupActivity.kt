package com.whatcode.actions

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import com.whatcode.R
import rikka.shizuku.Shizuku

/**
 * Asks for whatever an action needs before it can work, one thing after another, then sets its triggers up. The action
 * is either a saved one, by name, or one to run once it has what it needs.
 */
class ActionSetupActivity : Activity() {

    private val asked = HashSet<String>()

    /** The dialog that asks which way is open. */
    private var choosing = false

    /** Wireless debugging was picked. */
    private var wireless = false

    private val answered = Shizuku.OnRequestPermissionResultListener { _, _ -> next() }

    private val action: Action? by lazy {
        intent.getStringExtra(EXTRA_RUN)?.let { runCatching { ActionFormat.parse(it) }.getOrNull() }
            ?: intent.getStringExtra(EXTRA_NAME)?.let { Actions.of(this).get(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(answered)
        savedInstanceState?.getStringArrayList(STATE)?.let {
            asked.addAll(it)
            wireless = savedInstanceState.getBoolean(STATE_WIRELESS)
            // A dialog does not come back with a new screen.
            if (savedInstanceState.getBoolean(STATE_CHOOSING)) {
                if (intent.getBooleanExtra(EXTRA_CONNECT, false)) return connectShell()
                asked.remove("shell")
                next()
            }
            return
        }
        if (intent.getBooleanExtra(EXTRA_CONNECT, false)) return connectShell()
        next()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(answered)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE, ArrayList(asked))
        outState.putBoolean(STATE_WIRELESS, wireless)
        outState.putBoolean(STATE_CHOOSING, choosing)
    }

    /** Back from a page of the system settings. */
    override fun onRestart() {
        super.onRestart()
        next()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) = next()

    private fun next() {
        if (choosing) return
        if (wireless) return pair()
        // Only here to connect: nothing else is asked for.
        if (intent.getBooleanExtra(EXTRA_CONNECT, false)) return finish()
        val wanted = action ?: return finish()
        val runtime = permissions(wanted).filter { !granted(this, it) }
        if (runtime.isNotEmpty() && asked.add("runtime")) return requestPermissions(runtime.toTypedArray(), 1)
        // Android gives this one only after the others, on a page of its own.
        if (Build.VERSION.SDK_INT >= 29 && needsBackground(wanted) && granted(this, Manifest.permission.ACCESS_FINE_LOCATION) &&
            !granted(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) && asked.add("background")
        ) return requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
        for (page in pages(this, wanted)) {
            if (asked.add(page.action.orEmpty())) {
                if (runCatching { startActivity(page) }.isSuccess) return
            }
        }
        val why = ActionShell.warning(this)
        if (why != null && needs(wanted).isNotEmpty() && asked.add("shell")) {
            return if (why == R.string.screen_warn_wireless) checkHelper(wanted, why) else warn(wanted, why)
        }
        done(wanted)
    }

    private fun connectShell() {
        when {
            // Someone who has Shizuku running is only asked to allow WhatCode there.
            ActionShell.shizukuRunning() -> Shizuku.requestPermission(3)
            ActionAdb.supported -> choose()
            else -> if (!setUpShizuku(this)) next()
        }
    }

    /** A helper that is still running needs no Wireless debugging, so it is asked first, off the main thread. */
    private fun checkHelper(wanted: Action, why: Int) {
        choosing = true
        val app = applicationContext
        Thread {
            val running = ActionAdb.running(app)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                choosing = false
                if (running) done(wanted) else warn(wanted, why)
            }
        }.start()
    }

    private fun needs(wanted: Action) = shellNeeds(this, wanted, saving = !intent.hasExtra(EXTRA_RUN))

    /** Says which parts of the action will not or may not work, and offers to put that right. */
    private fun warn(wanted: Action, why: Int) {
        choosing = true
        val all = needs(wanted)
        val sure = all - "ask"
        val parts = buildList {
            if (sure.isNotEmpty()) {
                add(getString(R.string.screen_warn_uses, wanted.name, sure.joinToString("\n") { "\u2022 " + getString(ActionCatalog.label(it)) }))
            }
            if ("ask" in all) add(getString(R.string.screen_warn_ask, getString(ActionCatalog.label("ask"))))
        }.joinToString("\n\n")
        val fix = when (why) {
            R.string.screen_is_off_title -> R.string.screen_turn_on
            R.string.screen_warn_wireless -> R.string.screen_developer
            else -> R.string.screen_set_up
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (sure.isEmpty()) R.string.screen_warn_title_maybe else R.string.screen_warn_title)
            .setMessage(getString(R.string.screen_warn_message, parts, getString(why)))
            .setPositiveButton(fix) { _, _ ->
                choosing = false
                when (why) {
                    R.string.screen_is_off_title -> {
                        ActionShell.setEnabled(this, true)
                        if (ActionShell.warning(this) == null) next() else connectShell()
                    }
                    R.string.screen_warn_wireless ->
                        if (runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }.isFailure) next()
                    else -> connectShell()
                }
            }
            .setNegativeButton(R.string.screen_not_now) { _, _ -> skip() }
            .setOnCancelListener { skip() }
            .show()
    }

    /** Without screen control: a saved action still gets the rest of its setup. */
    private fun skip() {
        choosing = false
        val saved = action?.takeIf { !intent.hasExtra(EXTRA_RUN) && !intent.getBooleanExtra(EXTRA_CONNECT, false) }
        if (saved != null) next() else finish()
    }

    private fun choose() {
        choosing = true
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.action_connect)
            .setMessage(R.string.action_connect_about)
            .setPositiveButton(R.string.action_use_wireless) { _, _ ->
                choosing = false
                wireless = true
                pair()
            }
            .setNeutralButton(R.string.action_use_shizuku) { _, _ ->
                choosing = false
                if (!setUpShizuku(this)) next()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> skip() }
            .setOnCancelListener { skip() }
            .show()
    }

    /** The code is typed into a notification, so that comes first. */
    private fun pair() {
        if (Build.VERSION.SDK_INT < 30) return finish()
        if (!getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
            if (Build.VERSION.SDK_INT >= 33 && asked.add("pair_notifications")) {
                return requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4)
            }
            Toast.makeText(this, R.string.action_pair_notifications, Toast.LENGTH_LONG).show()
            return finish()
        }
        ActionPairService.start(this)
        val developer = Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        if (!developer) Toast.makeText(this, R.string.action_pair_developer, Toast.LENGTH_LONG).show()
        val page = if (developer) Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS else Settings.ACTION_DEVICE_INFO_SETTINGS
        runCatching { startActivity(Intent(page)) }
        // A saved action is set up now; one that was only to run has to be run again once paired.
        val saved = action?.takeIf { !intent.hasExtra(EXTRA_RUN) }
        wireless = false
        if (saved != null) done(saved) else finish()
    }

    private fun done(wanted: Action) {
        if (intent.hasExtra(EXTRA_RUN)) {
            ActionEngine.start(this, wanted)
        } else {
            val store = Actions.of(this)
            val here = ActionPlace.fill(this, wanted)
            if (here != wanted) store.save(here, approve = store.approved(wanted.name) != null)
            ActionAlarms.sync(this)
        }
        finish()
    }

    companion object {
        private const val EXTRA_NAME = "name"
        private const val EXTRA_RUN = "run"
        private const val EXTRA_CONNECT = "connect"
        private const val STATE = "asked"
        private const val STATE_WIRELESS = "wireless"
        private const val STATE_CHOOSING = "choosing"
        private val FILES = setOf("file_read", "file_write", "file_append", "file_delete", "file_list")

        private fun granted(context: Context, permission: String) =
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

        private fun has(action: Action, type: String) = action.triggers.any { it.type == type }

        private fun needsBackground(action: Action) = has(action, "location")

        private fun permissions(action: Action): List<String> = buildList {
            if (has(action, "bluetooth") && Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
            if (has(action, "call")) {
                add(Manifest.permission.READ_PHONE_STATE)
                add(Manifest.permission.READ_CALL_LOG)
            }
            if (has(action, "location") || action.triggers.any { ActionPlace.wantsHere(it) }) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (Build.VERSION.SDK_INT < 30 && ActionBlocks.usesTools(action, FILES)) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        private fun pages(context: Context, action: Action): List<Intent> = buildList {
            val own = Uri.fromParts("package", context.packageName, null)
            if (Build.VERSION.SDK_INT >= 30 && ActionBlocks.usesTools(action, FILES) && !ActionDevice.filesAllowed(context)) {
                add(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, own))
            }
            // Without this, a run in the background cannot open the unseen screen that reads the clipboard.
            if (ActionBlocks.usesTools(action, setOf("clipboard")) && !Settings.canDrawOverlays(context)) {
                add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, own))
            }
            if (ActionBlocks.usesTools(action, setOf("brightness")) && !Settings.System.canWrite(context)) {
                add(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, own))
            }
        }

        fun needsShell(action: Action): Boolean = ActionBlocks.screenNeeds(action) { null }.any { it != "ask" }

        /** "May need it" is only worth saying when saving, not before every run. */
        private fun shellNeeds(context: Context, action: Action, saving: Boolean): List<String> {
            val store = Actions.of(context)
            val needs = ActionBlocks.screenNeeds(action) { store.get(it) }
            return if (saving) needs else needs - "ask"
        }

        /** Says that Shizuku is needed and opens it, or its page when it is not installed. */
        fun setUpShizuku(context: Context): Boolean {
            Toast.makeText(context, R.string.action_need_shizuku, Toast.LENGTH_LONG).show()
            val open = context.packageManager.getLaunchIntentForPackage(ActionShell.PACKAGE)
                ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))
            return runCatching { context.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }

        private fun needed(context: Context, action: Action, saving: Boolean): Boolean =
            shellNeeds(context, action, saving).isNotEmpty() && ActionShell.warning(context) != null || permissions(action).any { !granted(context, it) } || pages(context, action).isNotEmpty() ||
                Build.VERSION.SDK_INT >= 29 && needsBackground(action) && !granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

        private fun open(context: Context, extra: String, value: String) = context.startActivity(
            Intent(context, ActionSetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(extra, value),
        )

        /** Only connects Wireless debugging or Shizuku. */
        fun connect(context: Context) = context.startActivity(
            Intent(context, ActionSetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_CONNECT, true),
        )

        /** For an action that was just saved. */
        fun saved(context: Context, action: Action) {
            if (needed(context, action, saving = true) || action.triggers.any { ActionPlace.wantsHere(it) }) open(context, EXTRA_NAME, action.name)
        }

        /** Runs an action that is not saved, after asking for what it needs. */
        fun run(context: Context, action: Action) {
            if (needed(context, action, saving = false)) open(context, EXTRA_RUN, ActionFormat.write(action))
            else ActionEngine.start(context, action)
        }
    }
}

/** "here" as the place of a trigger stands for where the phone is when the action is set up. */
object ActionPlace {

    fun wantsHere(trigger: Trigger): Boolean = (trigger.type == "location" || trigger.type == "sun") &&
        listOf("lat", "lon").any { trigger.args[it].orEmpty().ifBlank { "here" } == "here" }

    fun fill(context: Context, action: Action): Action {
        if (action.triggers.none(::wantsHere)) return action
        val now = ActionWatch.last(context) ?: return action
        return action.copy(
            triggers = action.triggers.map {
                if (wantsHere(it)) Trigger(it.type, it.args + mapOf("lat" to "${now.latitude}", "lon" to "${now.longitude}")) else it
            },
        )
    }
}
