package com.whatcode.settings

import com.whatcode.ui.DownloadView
import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import com.whatcode.R
import com.whatcode.assistant.LocalServers
import com.whatcode.assistant.ModelPicker
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.ui.ThemedPopup
import android.view.ViewGroup
import com.whatcode.ui.AppTheme
import android.provider.Settings
import android.content.Intent
import android.widget.LinearLayout
import com.whatcode.assistant.AssistantSettings
import com.whatcode.assistant.agentPermissions
import com.whatcode.assistant.agentSettings
import com.whatcode.assistant.assistantSettings
import com.whatcode.ErrorLog
import com.whatcode.assistant.ActionKind
import com.whatcode.assistant.assistantPermissions
import com.whatcode.git.GitUi
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Assistant: the switch, the service's address and model, how much text is sent, and the key. */
open class AssistantActivity(name: String, private val forAgent: Boolean) : SettingsPage(name) {

    constructor() : this("Assistant", false)

    private val settings by lazy { if (forAgent) agentSettings(this) else assistantSettings(this) }
    private val permissions by lazy { if (forAgent) agentPermissions(this) else assistantPermissions(this) }

    /** Offers the address and key just saved to the other one, which takes only what it does not have yet. */
    private fun share() = (if (forAgent) assistantSettings(this) else agentSettings(this)).fillFrom(settings)

    private var localButton: View? = null

    /** The Assistant's model is asked for once each time this page is opened. */
    private var askedModel = false

    override val pageTitle: String get() = if (forAgent) super.pageTitle else getString(page?.title ?: R.string.set_b_hub_assistant_title)

    override val emptyExperimental: Boolean get() = forAgent || page != null

    /** The Assistant's settings are split over these; null is its first page. The Agent has one page. */
    private enum class Page(val title: Int) {
        VOICE(R.string.asst_page_voice), MODEL(R.string.asst_page_model),
        CHATS(R.string.asst_page_chats), PRIVACY(R.string.asst_page_privacy),
    }

    private val page: Page? by lazy {
        if (forAgent) null
        else if (intent.getBooleanExtra(EXTRA_FIND_LOCAL, false)) Page.MODEL
        else Page.values().firstOrNull { it.name == intent.getStringExtra(EXTRA_PAGE) }
    }

    /** A row that shows the chosen value and opens the others in a list. */
    private fun <T> dropdown(label: String, options: List<T>, chosen: T, show: (T) -> String, onPick: (T) -> Unit) {
        val row = wide("$label   ·   ${show(chosen)}  ▾") {}
        row.setOnClickListener {
            val popup = ThemedPopup(this, row)
            options.forEachIndexed { i, v -> popup.menu.add(0, i, i, show(v)).apply { isCheckable = true; isChecked = v == chosen } }
            popup.setOnMenuItemClickListener { item ->
                onPick(options[item.itemId])
                render()
                true
            }
            popup.show()
        }
        row.isAllCaps = false
        content.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_FIND_LOCAL, false)) {
            localButton?.let { it.post { findLocal(it) } }
        }
    }

    override fun render() {
        content.removeAllViews()
        localButton = null
        if (!forAgent) com.whatcode.assistant.Wake.sync(this)
        switchRow(
            getString(if (forAgent) R.string.set_a_agent_use else R.string.set_a_asst_use), settings.enabled,
            getString(if (forAgent) R.string.set_a_agent_use_note else R.string.set_a_asst_use_note),
        ) {
            settings.enabled = it
            render()
        }
        if (forAgent) {
            if (settings.enabled) {
                service()
                small()
                permissions()
                tweakRows(Tweaks.Group.AGENT)
            }
        } else if (settings.enabled) {
            when (page) {
                null -> {
                    bubble()
                    action(getString(R.string.screen_title) + "  ›") { startActivity(Intent(this, ScreenControlActivity::class.java)) }
                    tweakRows(Tweaks.Group.ASSISTANT)
                    for (next in Page.values()) action(getString(next.title) + "  ›") {
                        startActivity(Intent(this, AssistantActivity::class.java).putExtra(EXTRA_PAGE, next.name))
                    }
                }
                Page.VOICE -> {
                    voice()
                    wakeUp()
                }
                Page.MODEL -> service()
                Page.CHATS -> {
                    chats()
                    savedCards()
                }
                Page.PRIVACY -> {
                    locked()
                    permissions()
                }
            }
        }

        if (page == null) {
            defaultsSection(
                question = getString(if (forAgent) R.string.set_a_agent_reset_question else R.string.set_a_asst_reset_question),
                done = getString(if (forAgent) R.string.set_a_agent_reset_done else R.string.set_a_asst_reset_done),
            ) {
                settings.reset()
                permissions.revokeAll()
                TweakSettings(this).reset(if (forAgent) Tweaks.Group.AGENT else Tweaks.Group.ASSISTANT)
            }
        }
        if (!forAgent) {
            if (page == null) outside()
            if (page == null || page == Page.MODEL) askForModel()
        }
    }

    /** Brings up the list of models by itself once the Assistant has everything but a model. */
    private fun askForModel() {
        val endpoint = settings.endpoint ?: return
        if (askedModel || !settings.enabled || settings.model.isNotEmpty()) return
        if (!endpoint.local && settings.key() == null) return
        askedModel = true
        content.post { if (!isFinishing && !isDestroyed) ModelPicker.show(this, agent = false) { render() } }
    }

    /** The experimental part of the Assistant's page: the bubble over other apps. */
    private fun outside() {
        content.addView(sectionTitle(getString(R.string.ui_experimental)))
        content.addView(muted(getString(R.string.set_experimental_about)))
        switchRow(
            getString(R.string.asst_phone_title), settings.enabled && settings.phone, getString(R.string.asst_phone_note),
            enabled = settings.enabled, why = getString(R.string.set_experimental_needs_assistant),
        ) {
            if (it) askForPhone() else settings.phone = false
            render()
        }
        if (settings.enabled && settings.phone) {
            switchRow(getString(R.string.asst_phone_auto), settings.phoneAuto, getString(R.string.asst_phone_auto_note)) {
                settings.phoneAuto = it
                render()
            }
            switchRow(getString(R.string.asst_screenshot), settings.sendScreenshot, getString(R.string.asst_screenshot_note)) {
                settings.sendScreenshot = it
                render()
            }
            content.addView(muted(getString(R.string.asst_phone_default_note)))
            content.addView(wide(getString(R.string.asst_phone_default)) { openAssistantChoice() })
        }
    }

    private fun openAssistantChoice() {
        runCatching { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
            .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    /** Says what is read and sent before the system's assistant page is opened. */
    private fun askForPhone() {
        val dialog = AppTheme.dialogBuilder(this)
            .setTitle(R.string.asst_phone_title)
            .setMessage(R.string.asst_phone_disclosure)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.asst_phone_agree) { _, _ ->
                settings.phone = true
                render()
                openAssistantChoice()
            }
            .show()
        AppTheme.styleDialog(dialog, this)
    }

    private fun bubble() {
        content.addView(sectionTitle(getString(R.string.asst_bubble_group)))
        switchRow(getString(R.string.asst_orb_show), !settings.orbHidden, getString(R.string.asst_orb_show_note)) {
            settings.orbHidden = !it
            render()
        }
        dropdown(
            getString(R.string.asst_look_title), listOf(false, true), settings.bubbleSheet,
            { getString(if (it) R.string.asst_look_sheet else R.string.asst_look_card) },
        ) {
            settings.bubbleSheet = it
            render()
        }
        dropdown(getString(R.string.personal_snooze_title), listOf(10, 30, 60, 180), settings.snoozeMinutes, { getString(R.string.personal_minutes, it) }) {
            settings.snoozeMinutes = it
            render()
        }
    }

    private fun voice() {
        switchRow(getString(R.string.asst_follow_up), settings.followUp, getString(R.string.asst_follow_up_note)) {
            settings.followUp = it
            render()
        }
        if (settings.followUp) {
            dropdown(getString(R.string.asst_follow_wait), AssistantSettings.FOLLOW_PRESETS, settings.followSeconds, { getString(R.string.asst_follow_seconds, it) }) {
                settings.followSeconds = it
                render()
            }
        }
    }

    private fun chats() {
        content.addView(sectionTitle(getString(R.string.asst_chats_group)))
        dropdown(getString(R.string.asst_chats_keep), AssistantSettings.CHAT_PRESETS, settings.chatDays, { getString(R.string.asst_chats_days, it) }) {
            settings.chatDays = it
            render()
        }
        switchRow(getString(R.string.asst_save_facts), settings.saveFacts, getString(R.string.asst_save_facts_note)) {
            settings.saveFacts = it
            render()
        }
    }

    private fun savedCards() {
        content.addView(sectionTitle(getString(R.string.asst_saved_group)))
        dropdown(getString(R.string.asst_saved_stays), AssistantSettings.CARD_PRESETS, settings.cardSeconds, { getString(R.string.asst_saved_seconds, it) }) {
            settings.cardSeconds = it
            render()
        }
        switchRow(getString(R.string.asst_saved_animate), settings.cardAnimations, getString(R.string.asst_saved_animate_note)) {
            settings.cardAnimations = it
            render()
        }
    }

    private fun locked() {
        content.addView(sectionTitle(getString(R.string.asst_lock_group)))
        dropdown(getString(R.string.asst_lock_wait), AssistantSettings.LOCK_WAIT_PRESETS, settings.lockWaitMinutes, { getString(R.string.personal_minutes, it) }) {
            settings.lockWaitMinutes = it
            render()
        }
        switchRow(getString(R.string.asst_lock_require), settings.requireUnlock, getString(R.string.asst_lock_require_note)) {
            settings.requireUnlock = it
            render()
        }
    }

    private fun wakeUp() {
        val wake = com.whatcode.assistant.Wake
        content.addView(sectionTitle(getString(R.string.asst_wake_group)))
        switchRow(getString(R.string.asst_wake_use), settings.wake, getString(R.string.asst_wake_note, getString(R.string.asst_wake_default))) {
            settings.wake = it
            if (it) askForWake()
            render()
        }
        if (!settings.wake) return
        val model = com.whatcode.assistant.WakeModel
        if (!model.ready(this)) {
            if (model.running) {
                content.addView(DownloadView.of(this, getString(R.string.asst_wake_downloading), { model.progress }, finished = { !model.running }) { render() })
            }
            else action(getString(R.string.asst_wake_download)) { downloadModel() }
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            action(getString(R.string.asst_wake_allow_mic)) { askForWake() }
        }
        action(settings.wakePhrases.ifEmpty { getString(R.string.asst_wake_add) }) {
            GitUi.ask(this, getString(R.string.asst_wake_add), listOf(Triple(getString(R.string.asst_wake_add_hint), settings.wakePhrases, false)), getString(R.string.common_save)) { v ->
                settings.wakePhrases = v[0]
                render()
            }
        }
        if (wake.assistant(this)) {
            switchRow(getString(R.string.asst_wake_notification), settings.wakeNotification, getString(R.string.asst_wake_notification_note)) {
                settings.wakeNotification = it
                render()
            }
        } else {
            content.addView(muted(getString(R.string.asst_wake_not_assistant)))
            if (!Settings.canDrawOverlays(this)) action(getString(R.string.asst_wake_overlay)) {
                val page = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName"))
                runCatching { startActivity(page) }
            }
        }
        content.addView(muted(getString(R.string.asst_wake_battery)))
    }

    private fun askForWake() {
        val asked = mutableListOf(android.Manifest.permission.RECORD_AUDIO)
        if (android.os.Build.VERSION.SDK_INT >= 33) asked.add(android.Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(asked.toTypedArray(), REQUEST_WAKE)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_WAKE) render()
    }

    private fun downloadModel() {
        val model = com.whatcode.assistant.WakeModel
        if (model.running) return
        model.running = true
        render()
        val app = applicationContext
        Thread {
            val result = runCatching { model.download(app) }
            model.running = false
            runOnUiThread {
                result.onFailure {
                    ErrorLog.log(app, "Downloading the wake phrase model", it)
                    GitUi.toast(this, getString(R.string.asst_wake_download_failed))
                }
                if (!isFinishing && !isDestroyed) render()
            }
        }.start()
    }

    /** What runs without asking; each can be turned off again here. */
    private fun permissions() {
        content.addView(sectionTitle(getString(R.string.set_a_asst_section_always)))
        content.addView(muted(getString(R.string.set_a_asst_always_note)))
        val (safe, always) = ActionKind.values().partition { it.automatable }
        for (kind in safe) {
            switchRow(kind.label, permissions.automatic(kind), kind.about) {
                permissions.set(kind, it)
                render()
            }
        }
        if (safe.any(permissions::automatic)) action(getString(R.string.set_a_asst_revoke_all)) {
            permissions.revokeAll()
            render()
        }
        content.addView(muted(getString(R.string.set_a_asst_always_asked, always.joinToString(", ") { it.label.lowercase() })))
    }

    private fun service() {
        content.addView(sectionTitle(getString(R.string.set_a_asst_section_service)))
        content.addView(muted(getString(R.string.set_a_asst_service_note)))
        if (settings.accounts.isNotEmpty()) action(getString(R.string.asst_accounts)) { pickAccount() }
        action(getString(R.string.set_a_asst_quick_setup)) { quickSetup() }
        localButton = wide(getString(R.string.set_a_asst_use_local)) {}.apply {
            isAllCaps = false
            setOnClickListener { findLocal(it) }
            content.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) })
        }
        action(settings.address.ifEmpty { getString(R.string.set_a_asst_set_address) }) {
            GitUi.ask(this, getString(R.string.set_a_asst_address_title), listOf(Triple(getString(R.string.set_a_asst_address_hint), settings.address, false)), getString(R.string.common_save)) { v ->
                val text = v[0].trim()
                if (text.isEmpty() || com.whatcode.assistant.Endpoint.parse(text) != null) {
                    settings.address = text
                    share()
                    render()
                    fillModel()
                } else {
                    GitUi.toast(this, getString(R.string.set_a_asst_address_invalid))
                }
            }
        }
        action(settings.model.ifEmpty { getString(R.string.set_a_asst_set_model) }) { ModelPicker.show(this, agent = forAgent) { render() } }
        if (settings.address.isNotEmpty()) content.addView(muted(getString(R.string.set_a_asst_key_address_note)))

        numberRow(
            getString(R.string.set_a_asst_max_chars), settings.maxChars, AssistantSettings.CHARS_PRESETS,
            AssistantSettings.CHARS_RANGE.first, AssistantSettings.CHARS_RANGE.last,
            show = { getString(R.string.set_a_fmt_chars, it) },
            note = getString(R.string.set_a_asst_max_chars_note),
        ) { settings.maxChars = it }

        if (forAgent) {
            numberRow(
                getString(R.string.set_a_asst_helpers), settings.maxHelpers, AssistantSettings.HELPERS_PRESETS,
                AssistantSettings.HELPERS_RANGE.first, AssistantSettings.HELPERS_RANGE.last,
                show = { it.toString() },
                note = getString(R.string.set_a_asst_helpers_note),
            ) { settings.maxHelpers = it }

            switchRow(
                getString(R.string.set_a_asst_vision), settings.vision,
                getString(R.string.set_a_asst_vision_note),
            ) {
                settings.vision = it
                render()
            }
        }

        content.addView(sectionTitle(getString(R.string.set_a_asst_section_key)))
        if (settings.endpoint?.local == true) {
            content.addView(muted(getString(R.string.set_a_asst_no_key_local)))
            return
        }
        val saved = settings.key() != null
        content.addView(muted(getString(if (saved) R.string.set_a_asst_key_saved else R.string.set_a_asst_no_key_saved)))
        action(getString(if (saved) R.string.set_a_asst_replace_key else R.string.set_a_asst_add_key)) {
            if (settings.address.isEmpty()) return@action GitUi.toast(this, getString(R.string.set_a_asst_set_address_first))
            GitUi.ask(this, getString(R.string.set_a_asst_key_title), listOf(Triple(getString(R.string.set_a_asst_key_title), "", true)), getString(R.string.common_save)) { v ->
                try {
                    if (!settings.setKey(v[0])) GitUi.toast(this, getString(R.string.set_a_asst_set_address_first))
                    else share()
                } catch (e: Exception) {
                    ErrorLog.log(applicationContext, "Saving the assistant's key", e)
                    GitUi.toast(this, getString(R.string.set_a_asst_key_save_failed))
                }
                render()
            }
        }
        if (saved) action(getString(R.string.set_a_asst_remove_key)) {
            settings.setKey(null)
            render()
        }
        content.addView(muted(getString(R.string.set_a_asst_key_keystore_note)))
    }

    /** Uses a service that already has a key, then asks for its model. */
    private fun pickAccount() {
        val saved = settings.accounts
        GitUi.choose(this, getString(R.string.asst_accounts), saved) { picked ->
            val before = settings.endpoint?.host
            settings.address = saved[picked]
            if (settings.endpoint?.host != before) settings.model = ""
            render()
            fillModel()
            ModelPicker.show(this, agent = forAgent) { render() }
        }
    }

    /** Pick a known service, paste its key, pick a model. A key already saved for that service is kept. */
    private fun quickSetup() {
        val names = SERVICES.map { it.first }
        GitUi.choose(this, getString(R.string.set_a_asst_quick_setup), names) { picked ->
            val (name, address) = SERVICES[picked]
            val before = settings.endpoint?.host
            settings.address = address
            // A model's name belongs to the service it was picked from.
            if (settings.endpoint?.host != before) settings.model = ""
            share()
            render()
            fillModel()
            fun pickModel() = ModelPicker.show(this, agent = forAgent) { render() }
            if (settings.key() != null) {
                pickModel()
                return@choose
            }
            GitUi.ask(this, getString(R.string.set_a_asst_quick_key_fmt, name), listOf(Triple(getString(R.string.set_a_asst_key_title), "", true)), getString(R.string.common_save)) { v ->
                try {
                    if (settings.setKey(v[0])) share()
                } catch (e: Exception) {
                    ErrorLog.log(applicationContext, "Saving the assistant's key", e)
                    GitUi.toast(this, getString(R.string.set_a_asst_key_save_failed))
                }
                render()
                if (settings.key() != null) pickModel()
            }
        }
    }

    private fun small() {
        content.addView(sectionTitle(getString(R.string.set_a_asst_section_small)))
        content.addView(muted(getString(R.string.set_a_asst_small_note)))
        action(settings.smallModel.ifEmpty { getString(R.string.set_a_asst_set_small_model) }) { ModelPicker.show(this, small = true) { render() } }
        action(settings.smallAddress.ifEmpty { getString(R.string.set_a_asst_same_service) }) {
            GitUi.ask(this, getString(R.string.set_a_asst_local_server_title), listOf(Triple(getString(R.string.set_a_asst_local_server_hint), settings.smallAddress, false)), getString(R.string.common_save)) { v ->
                val text = v[0].trim()
                if (text.isEmpty() || com.whatcode.assistant.Endpoint.parse(text)?.local == true) {
                    settings.smallAddress = text
                    render()
                } else {
                    GitUi.toast(this, getString(R.string.set_a_asst_local_server_invalid))
                }
            }
        }
        switchRow(
            getString(R.string.set_a_asst_inline), settings.inline,
            getString(R.string.set_a_asst_inline_note),
        ) {
            settings.inline = it
            render()
        }
    }

    private fun localHttp() = HttpsHostHttp(PROBE_MS, loopbackHttp = true)

    /** Looks for model servers on the usual ports, off the screen's thread, and lets the person pick a model. */
    private fun findLocal(anchor: View) {
        GitUi.toast(this, getString(R.string.set_a_asst_looking_local))
        anchor.isEnabled = false
        Thread {
            val servers = LocalServers.scan(::localHttp)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                anchor.isEnabled = true
                pick(anchor, servers)
            }
        }.start()
    }

    private fun pick(anchor: View, servers: List<LocalServers.Server>) {
        val choices = servers.flatMap { server -> server.models.take(MAX_CHOICES).map { server to it } }
        if (choices.isEmpty()) {
            val why = when {
                servers.any { it.loading } -> getString(R.string.set_a_asst_local_loading)
                servers.isNotEmpty() -> getString(R.string.set_a_asst_local_no_models)
                else -> getString(R.string.set_a_asst_local_none, LocalServers.PORTS.joinToString(", "))
            }
            AlertDialog.Builder(this).setTitle(R.string.set_a_asst_no_model_found).setMessage(why).setPositiveButton(R.string.set_a_ok, null).show()
            return
        }
        val popup = ThemedPopup(this, anchor)
        choices.forEachIndexed { i, (server, model) ->
            popup.menu.add(0, i, i, getString(R.string.set_a_asst_model_port_fmt, model, server.address.substringAfterLast(':').substringBefore('/')))
        }
        popup.setOnMenuItemClickListener { item ->
            val (server, model) = choices[item.itemId]
            settings.useLocal(server.address, model)
            share()
            render()
            GitUi.toast(this, getString(R.string.set_a_asst_using_model, model, getString(R.string.set_a_fmt_number, settings.maxChars)))
            true
        }
        popup.show()
    }

    /** After an address of this phone was typed: takes the model's name from the server. */
    private fun fillModel() {
        val address = settings.endpoint?.takeIf { it.local }?.text ?: return
        settings.useLocal(address, settings.model)
        share()
        render()
        // The person picks the Assistant's model from the list that comes up.
        if (!forAgent) return
        Thread {
            val name = LocalServers.probe(localHttp(), address)?.models?.firstOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed || settings.address != address) return@runOnUiThread
                if (name == null) return@runOnUiThread GitUi.toast(this, getString(R.string.set_a_asst_no_server_yet))
                settings.model = name
                render()
            }
        }.start()
    }

    private fun action(label: String, run: () -> Unit) = content.addView(
        wide(label, run).apply { isAllCaps = false },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )

    companion object {
        /** Starts looking for a server on this phone as the page opens. */
        const val EXTRA_FIND_LOCAL = "find_local"
        private const val EXTRA_PAGE = "page"
        private const val REQUEST_WAKE = 41
        private const val PROBE_MS = 3_000
        private const val MAX_CHOICES = 20
        private val SERVICES = listOf(
            "OpenRouter" to "https://openrouter.ai/api/v1",
            "OpenAI" to "https://api.openai.com/v1",
            "Gemini" to "https://generativelanguage.googleapis.com/v1beta/openai",
            "Groq" to "https://api.groq.com/openai/v1",
        )
    }
}
