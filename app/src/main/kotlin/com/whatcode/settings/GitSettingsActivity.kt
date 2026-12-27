package com.whatcode.settings

import android.content.Context
import com.whatcode.R
import com.whatcode.git.GitPrefs
import com.whatcode.git.GitSshSetup
import com.whatcode.git.GitUi
import com.whatcode.remote.SshKeys
import com.whatcode.remote.remoteStore
import java.util.UUID
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Git: how Pull works, how a diff is shown and the change bars of the editor. */
class GitSettingsActivity : SettingsPage("Git") {

    private val prefs by lazy { getSharedPreferences(GitPrefs.FILE, Context.MODE_PRIVATE) }

    override fun render() {
        content.removeAllViews()

        content.addView(sectionTitle(getString(R.string.set_a_git_section_pull)))
        val mode = prefs.getString(GitPrefs.PULL_MODE, GitPrefs.DEFAULT_PULL_MODE)
        choices(GitPrefs.PULL_CHOICES, GitPrefs.PULL_CHOICES.firstOrNull { it.first == mode } ?: GitPrefs.PULL_CHOICES.first(), { it.second }) {
            prefs.edit().putString(GitPrefs.PULL_MODE, it.first).apply()
        }
        content.addView(muted(getString(R.string.set_a_git_pull_note)))

        content.addView(sectionTitle(getString(R.string.set_a_git_section_diff)))
        numberRow(
            getString(R.string.set_a_git_context), prefs.getInt(GitPrefs.CONTEXT, GitPrefs.DEFAULT_CONTEXT).coerceIn(GitPrefs.MIN_CONTEXT, GitPrefs.MAX_CONTEXT),
            GitPrefs.CONTEXT_PRESETS, GitPrefs.MIN_CONTEXT, GitPrefs.MAX_CONTEXT,
            note = getString(R.string.set_a_git_context_note),
        ) { prefs.edit().putInt(GitPrefs.CONTEXT, it).apply() }
        switchRow(
            getString(R.string.set_a_git_ignore_ws), prefs.getBoolean(GitPrefs.IGNORE_SPACE, GitPrefs.DEFAULT_IGNORE_SPACE),
            note = getString(R.string.set_a_git_ignore_ws_note),
        ) { prefs.edit().putBoolean(GitPrefs.IGNORE_SPACE, it).apply() }
        content.addView(muted(getString(R.string.set_a_git_layout_label)))
        val layout = prefs.getInt(GitPrefs.LAYOUT, GitPrefs.DEFAULT_LAYOUT).coerceIn(0, GitPrefs.LAYOUT_LABELS.lastIndex)
        choices(GitPrefs.LAYOUT_LABELS.indices.toList(), layout, { GitPrefs.LAYOUT_LABELS[it] }) {
            prefs.edit().putInt(GitPrefs.LAYOUT, it).apply()
        }

        sshSection()

        content.addView(sectionTitle(getString(R.string.set_a_git_section_editor)))
        switchRow(
            getString(R.string.set_a_git_change_bars), prefs.getBoolean(GitPrefs.CHANGE_BARS, GitPrefs.DEFAULT_CHANGE_BARS),
            note = getString(R.string.set_a_git_change_bars_note),
        ) { prefs.edit().putBoolean(GitPrefs.CHANGE_BARS, it).apply() }

        defaultsSection(getString(R.string.set_a_git_reset_question), getString(R.string.set_a_git_reset_done)) {
            val edit = prefs.edit()
            GitPrefs.KEYS.forEach { edit.remove(it) }
            edit.apply()
        }
    }

    private fun sshSection() {
        content.addView(sectionTitle(getString(R.string.set_a_git_section_ssh)))
        val store = remoteStore(this)
        val keys = store.keys().filter { store.hasPrivateKey(it.id) }
        val selected = keys.firstOrNull { it.id == GitSshSetup.selected(this) }
        choices(listOf(null) + keys, selected, { it?.name ?: getString(R.string.set_a_git_no_key) }) { GitSshSetup.select(this, it?.id) }
        content.addView(muted(getString(R.string.set_a_git_ssh_note)))
        val actions = arrayListOf(
            ActionRow(getString(R.string.set_a_git_make_key)) {
                val id = UUID.randomUUID().toString()
                runCatching { store.addKey(id, getString(R.string.set_a_git_key_name), SshKeys.generate(SshKeys.Type.ED25519, "whatcode")) }
                    .onSuccess { GitSshSetup.select(this, id) }
                    .onFailure { GitUi.toast(this, it.message ?: getString(R.string.set_a_git_key_failed)) }
                render()
            },
        )
        if (selected != null) {
            actions.add(ActionRow(getString(R.string.set_a_git_copy_pubkey)) { GitUi.copy(this, getString(R.string.set_a_git_pubkey_label), selected.publicLine) })
        }
        actions.add(
            ActionRow(getString(R.string.set_a_git_forget_servers)) {
                GitSshSetup.forgetServers(this)
                GitUi.toast(this, getString(R.string.set_a_git_servers_forgotten))
            },
        )
        actionGroup(actions)
    }
}
