package com.whatcode.settings

import android.content.Context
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

        content.addView(sectionTitle("PULL"))
        val mode = prefs.getString(GitPrefs.PULL_MODE, GitPrefs.DEFAULT_PULL_MODE)
        choices(GitPrefs.PULL_CHOICES, GitPrefs.PULL_CHOICES.firstOrNull { it.first == mode } ?: GitPrefs.PULL_CHOICES.first(), { it.second }) {
            prefs.edit().putString(GitPrefs.PULL_MODE, it.first).apply()
        }
        content.addView(muted("How the Pull button of the Git panel brings in the other commits. Holding the button picks another way."))

        content.addView(sectionTitle("DIFF"))
        numberRow(
            "Lines of context", prefs.getInt(GitPrefs.CONTEXT, GitPrefs.DEFAULT_CONTEXT).coerceIn(GitPrefs.MIN_CONTEXT, GitPrefs.MAX_CONTEXT),
            GitPrefs.CONTEXT_PRESETS, GitPrefs.MIN_CONTEXT, GitPrefs.MAX_CONTEXT,
            note = "How many unchanged lines are shown around each change.",
        ) { prefs.edit().putInt(GitPrefs.CONTEXT, it).apply() }
        switchRow(
            "Ignore whitespace", prefs.getBoolean(GitPrefs.IGNORE_SPACE, GitPrefs.DEFAULT_IGNORE_SPACE),
            note = "Changes in spaces and tabs alone are left out. Parts of a change cannot be staged or discarded while this is on.",
        ) { prefs.edit().putBoolean(GitPrefs.IGNORE_SPACE, it).apply() }
        content.addView(muted("Layout:"))
        val layout = prefs.getInt(GitPrefs.LAYOUT, GitPrefs.DEFAULT_LAYOUT).coerceIn(0, GitPrefs.LAYOUT_LABELS.lastIndex)
        choices(GitPrefs.LAYOUT_LABELS.indices.toList(), layout, { GitPrefs.LAYOUT_LABELS[it] }) {
            prefs.edit().putInt(GitPrefs.LAYOUT, it).apply()
        }

        sshSection()

        content.addView(sectionTitle("EDITOR"))
        switchRow(
            "Change bars", prefs.getBoolean(GitPrefs.CHANGE_BARS, GitPrefs.DEFAULT_CHANGE_BARS),
            note = "Bars beside the lines that differ from the last commit.",
        ) { prefs.edit().putBoolean(GitPrefs.CHANGE_BARS, it).apply() }

        defaultsSection("Put the Git choices back to their defaults?", "Git returned to default") {
            val edit = prefs.edit()
            GitPrefs.KEYS.forEach { edit.remove(it) }
            edit.apply()
        }
    }

    private fun sshSection() {
        content.addView(sectionTitle("SSH KEY"))
        val store = remoteStore(this)
        val keys = store.keys().filter { store.hasPrivateKey(it.id) }
        val selected = keys.firstOrNull { it.id == GitSshSetup.selected(this) }
        choices(listOf(null) + keys, selected, { it?.name ?: "No key" }) { GitSshSetup.select(this, it?.id) }
        content.addView(
            muted(
                "For remotes with SSH addresses, in folders WhatCode opens itself. Folders only Termux can open use Termux's own keys. " +
                    "Keys are shared with Remote connections, where you can also import one.",
            ),
        )
        val actions = arrayListOf(
            ActionRow("Make a new Ed25519 key") {
                val id = UUID.randomUUID().toString()
                runCatching { store.addKey(id, "Git key", SshKeys.generate(SshKeys.Type.ED25519, "whatcode")) }
                    .onSuccess { GitSshSetup.select(this, id) }
                    .onFailure { GitUi.toast(this, it.message ?: "The key could not be made") }
                render()
            },
        )
        if (selected != null) {
            actions.add(ActionRow("Copy the public key") { GitUi.copy(this, "SSH public key", selected.publicLine) })
        }
        actions.add(
            ActionRow("Forget saved servers") {
                GitSshSetup.forgetServers(this)
                GitUi.toast(this, "Servers will be trusted again the next time you connect")
            },
        )
        actionGroup(actions)
    }
}
