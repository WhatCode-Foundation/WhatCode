package com.whatcode.plugins

import com.whatcode.ui.ui
import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.plugins.data.PluginData
import com.whatcode.plugins.dev.PluginDevHost
import com.whatcode.plugins.runtime.LimitChoices
import com.whatcode.plugins.runtime.PluginHost
import com.whatcode.plugins.runtime.PluginLimits
import com.whatcode.plugins.web.AboutPage
import com.whatcode.plugins.web.PluginLinks
import com.whatcode.plugins.web.PluginUpdates
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * One installed plugin: whether it is on, every permission it asked for with the slack ones switchable, when it
 * starts, and removing it. What the person sees here is the same list as at install.
 */
class PluginActivity : SettingsPage("Plugin") {

    private val store by lazy { PluginHub.store(this) }
    private val id get() = intent.getStringExtra(EXTRA_ID).orEmpty()

    override fun onResume() {
        super.onResume()
        if (built) render()
    }

    override fun render() {
        content.removeAllViews()
        val plugin = store.get(id)
        if (plugin == null) {
            content.addView(muted(getString(R.string.plg_not_installed)))
            return
        }
        val m = plugin.manifest
        val review = PluginReview.of(m)

        content.addView(TextView(this).apply {
            text = m.name
            setTextColor(colorText)
            textSize = 22f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        content.addView(muted(getString(R.string.plg_version_id, m.version, m.id)))
        if (m.author.isNotEmpty()) content.addView(muted(getString(R.string.plg_by_author, m.author)))
        if (m.description.isNotEmpty()) content.addView(TextView(this).apply {
            text = context.ui(m.description)
            setTextColor(colorText)
            textSize = 14f
            setPadding(0, dp(8), 0, 0)
        })

        content.addView(sectionTitle(getString(R.string.plg_section_about)))
        val origin = plugin.state.origin
        val repo = origin?.repo?.let(PluginLinks::repo)
        actionGroup(
            AboutPage.values().filter { it != AboutPage.CONTRIBUTORS || repo != null }.map { page ->
                ActionRow(page.title) { startActivity(PluginAboutActivity.intentFor(this, page, m.name, repo?.slug, origin?.ref, m.id)) }
            },
        )

        content.addView(sectionTitle(getString(R.string.plg_section_state)))
        switchRow(getString(R.string.plg_state_on), plugin.state.enabled, getString(R.string.plg_state_on_note)) { on ->
            if (!store.setEnabled(m.id, on)) PluginConflict.show(this, store, m, on)
            PluginHub.runner(this).sync()
            render()
        }

        updates(plugin)

        content.addView(sectionTitle(getString(R.string.plg_section_permissions)))
        content.addView(muted(review.summary()))
        if (review.strong.isNotEmpty()) {
            content.addView(
                PluginUi.warningBanner(this, palette, getString(R.string.plg_strong_warnings), review.strongItems),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(8), 0, dp(8)) },
            )
        }
        if (review.required.isNotEmpty()) {
            content.addView(sectionTitle(getString(R.string.plg_section_required)))
            content.addView(muted(getString(R.string.plg_required_note)).apply { setPadding(0, 0, 0, dp(8)) })
            review.required.forEach { content.addView(PluginUi.permissionCard(this, palette, it, waitsForFirstUse(plugin, it), null)) }
        }
        if (review.optional.isNotEmpty()) {
            content.addView(sectionTitle(getString(R.string.plg_section_optional)))
            content.addView(muted(getString(R.string.plg_optional_note)).apply { setPadding(0, 0, 0, dp(8)) })
            review.optional.forEach { line ->
                val sw = toggle(getString(R.string.plg_allowed), PermissionGate.granted(plugin, line.permission)) { on ->
                    store.setSlack(m.id, line.name, on)
                    PluginHub.runner(this).sync()
                    render()
                }
                sw.background = null
                sw.setPadding(0, 0, 0, 0)
                content.addView(PluginUi.permissionCard(this, palette, line, waitsForFirstUse(plugin, line), sw))
            }
        }

        PluginContributions.reload(this)
        val waiting = PluginContributions.current.pending.filter { it.plugin == m.id }
        if (waiting.isNotEmpty()) {
            content.addView(sectionTitle(getString(R.string.plg_section_waiting)))
            content.addView(muted(getString(R.string.plg_waiting_note)))
            waiting.forEach { w ->
                content.addView(
                    wide(getString(R.string.plg_allow_item, w.what)) {
                        store.approveFirstUse(m.id, w.permission.name)
                        PluginHub.runner(this).sync()
                        render()
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
                )
            }
        }

        content.addView(sectionTitle(getString(R.string.plg_section_settings_data)))
        if (m.settings.isNotEmpty()) {
            actionGroup(listOf(ActionRow(getString(R.string.plg_open_settings)) { startActivity(PluginSettingsActivity.intentFor(this, m.id)) }))
        }
        val data = store.data(m.id)
        content.addView(muted(getString(R.string.plg_saved_data, data.keyCount(), (data.usedBytes() + 1023) / 1024, PluginData.MAX_BYTES / 1024)))

        content.addView(sectionTitle(getString(R.string.plg_section_when_starts)))
        m.whenItStarts().forEach { content.addView(muted(getString(R.string.plg_bullet_item, ui(it)))) }

        running(m.id)
        limits(plugin)

        content.addView(sectionTitle(getString(R.string.plg_section_remove)))
        content.addView(muted(getString(R.string.plg_remove_note)))
        actionGroup(listOf(ActionRow(getString(R.string.plg_remove_plugin), danger = true) { confirmRemove(m.name, m.id) }))
    }

    /** Where it came from, a newer version that waits, staying on a version, and going back. */
    private fun updates(plugin: InstalledPlugin) {
        val id = plugin.manifest.id
        val state = plugin.state
        val origin = state.origin
        val repo = origin?.repo?.let(PluginLinks::repo)
        content.addView(sectionTitle(getString(R.string.plg_section_versions)))
        content.addView(
            muted(
                when {
                    repo != null -> origin.ref?.let { getString(R.string.plg_from_github_ref, repo.slug, it) } ?: getString(R.string.plg_from_github, repo.slug)
                    origin?.url != null -> getString(R.string.plg_from_url, origin.url)
                    origin?.dev != null -> getString(R.string.plg_origin_dev, origin.dev)
                    else -> getString(R.string.plg_origin_file)
                },
            ),
        )

        val pending = store.pending(id)
        if (pending != null) {
            content.addView(muted(getString(R.string.plg_pending_asks_more, pending.version)).apply { setTextColor(colorText) })
            actionGroup(
                listOf(
                    ActionRow(getString(R.string.plg_review_version, pending.version)) {
                        store.openPending(id)?.let { startActivity(PluginReviewActivity.intentFor(this, it)) }
                    },
                    ActionRow(getString(R.string.plg_skip_version, pending.version)) { store.skip(id, pending.version); render() },
                ),
            )
        }
        if (origin?.dev != null) {
            actionGroup(
                listOf(
                    ActionRow(getString(R.string.plg_dev_reload_now)) {
                        PluginDevHost.reloadNow(this, PluginHub.runner(this), id) { if (!isDestroyed) render() }
                    },
                    ActionRow(getString(R.string.plg_dev_stop_reading)) {
                        store.detach(id)
                        render()
                    },
                ),
            )
            content.addView(muted(getString(R.string.plg_dev_stop_note)))
        }
        val available = state.available
        if (repo != null && available != null) {
            content.addView(muted(getString(R.string.plg_version_available, available)).apply { setTextColor(colorText) })
            actionGroup(
                listOf(
                    ActionRow(getString(R.string.plg_get_version, available)) { startActivity(PluginAddActivity.intentFor(this, repo.url)) },
                    ActionRow(getString(R.string.plg_skip_short, available)) { store.skip(id, available); render() },
                ),
            )
        }

        if (repo != null) {
            switchRow(getString(R.string.plg_stay_on_version), state.pinned, getString(R.string.plg_stay_on_version_note)) { on ->
                store.setPinned(id, on)
                render()
            }
            val versions = mutableListOf(ActionRow(getString(R.string.plg_all_versions)) { startActivity(PluginAddActivity.intentFor(this, repo.url)) })
            if (!state.pinned) {
                versions.add(ActionRow(getString(R.string.plg_check_updates_now)) { PluginUpdates.check(this, asked = true) { if (!isDestroyed) render() } })
            }
            actionGroup(versions)
            if (!state.pinned) {
                content.addView(
                    muted(
                        getString(if (plugin.manifest.autoUpdate) R.string.plg_auto_update_on_note else R.string.plg_auto_update_off_note),
                    ),
                )
            }
        }

        actionGroup(
            store.kept(id).take(5).map { version ->
                ActionRow(getString(R.string.plg_go_back_to, version)) {
                    val result = store.stageKept(id, version)
                    val token = result.staged?.token
                    if (token != null) startActivity(PluginReviewActivity.intentFor(this, token))
                    else Toast.makeText(this, this.ui(result.error.orEmpty()), Toast.LENGTH_LONG).show()
                }
            },
        )
    }

    /** Whether it runs, why it was stopped, and the way to its log. */
    private fun running(id: String) {
        val runner = PluginHub.runner(this)
        content.addView(sectionTitle(getString(R.string.plg_section_now)))
        val status = runner.status(id)
        content.addView(
            muted(
                when (status) {
                    PluginHost.Status.RUNNING -> getString(R.string.plg_status_running)
                    PluginHost.Status.STARTING -> getString(R.string.plg_status_starting)
                    PluginHost.Status.STOPPED -> runner.stopReason(id) ?: getString(R.string.plg_status_stopped)
                    null -> getString(R.string.plg_status_not_started)
                },
            ),
        )
        val rows = mutableListOf<ActionRow>()
        if (status == PluginHost.Status.STOPPED) rows.add(ActionRow(getString(R.string.plg_start_again)) { runner.restart(id); render() })
        rows.add(ActionRow(getString(R.string.plg_log_and_errors, PluginHub.logs.count(id))) { startActivity(PluginLogActivity.intentFor(this, id)) })
        actionGroup(rows)
    }

    private fun limits(plugin: InstalledPlugin) {
        val id = plugin.manifest.id
        val choices = plugin.state.limits
        val caps = savedCaps(this)
        val now = choices.resolve(caps)
        fun save(next: LimitChoices) {
            store.setLimits(id, next)
            // A new limit starts the plugin afresh.
            PluginHub.runner(this).sync()
        }
        content.addView(sectionTitle(getString(R.string.plg_section_limits)))
        content.addView(muted(getString(R.string.plg_limits_note)))
        numberRow(
            getString(R.string.plg_limit_time), now.timeMs, PluginLimits.TIME_PRESETS,
            PluginLimits.TIME_RANGE.first, caps.timeMs, { getString(R.string.plg_limit_ms, it) },
        ) { save(choices.copy(timeMs = it)) }
        numberRow(
            getString(R.string.plg_limit_memory), now.memoryMb, PluginLimits.MEMORY_PRESETS,
            PluginLimits.MEMORY_RANGE.first, caps.memoryMb, { getString(R.string.plg_limit_mb, it) },
        ) { save(choices.copy(memoryMb = it)) }
        numberRow(
            getString(R.string.plg_limit_calls), now.callsPerSecond, PluginLimits.CALLS_PRESETS,
            PluginLimits.CALLS_RANGE.first, caps.callsPerSecond,
        ) { save(choices.copy(callsPerSecond = it)) }
        if (!choices.isDefault) {
            content.addView(
                wide(getString(R.string.plg_limits_reset)) { save(LimitChoices()); render() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
            )
        }
    }

    private fun waitsForFirstUse(plugin: InstalledPlugin, line: ReviewLine) =
        line.permission.risky && line.name !in plugin.state.firstUse

    private fun confirmRemove(name: String, id: String) {
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.plg_remove_title, name))
            .setMessage(R.string.plg_remove_message)
            .setPositiveButton(R.string.plg_remove_confirm) { _, _ ->
                store.remove(id)
                PluginHub.runner(this).sync()
                PluginHub.logs.clear(id)
                Toast.makeText(this, getString(R.string.plg_removed_toast, name), Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    companion object {
        private const val EXTRA_ID = "id"

        fun intentFor(context: Context, id: String): Intent =
            Intent(context, PluginActivity::class.java).putExtra(EXTRA_ID, id)
    }
}
