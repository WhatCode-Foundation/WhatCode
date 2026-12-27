package com.whatcode.settings

import android.content.Intent
import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.git.GitUi
import com.whatcode.lsp.LspCatalog
import com.whatcode.remote.RemoteConnection
import com.whatcode.remote.remoteDevSettings
import com.whatcode.remote.remoteStore
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Remote connections > Language servers on a server: which servers are started on a server over SSH. */
class RemoteServersActivity : SettingsPage("Language servers on a server") {

    private val settings by lazy { remoteDevSettings(this) }
    private val store by lazy { remoteStore(this) }
    private var chosen: String? = null

    override fun render() {
        content.removeAllViews()
        content.addView(
            muted(getString(R.string.set_b_rsrv_intro)),
        )
        content.addView(
            wide(getString(R.string.set_b_rsrv_tcp_button)) {
                startActivity(Intent(this, LspActivity::class.java).putExtra(LspActivity.EXTRA_PART, LspActivity.Part.REMOTE.name))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(8), 0, 0) },
        )
        val ssh = store.connections().filter { it.protocol.usesSsh }
        if (ssh.isEmpty()) {
            content.addView(muted(getString(R.string.set_b_rsrv_no_ssh)).apply { setPadding(0, dp(12), 0, 0) })
            return
        }
        val current = ssh.firstOrNull { it.id == chosen } ?: ssh.first()
        chosen = current.id
        content.addView(sectionTitle(getString(R.string.set_b_rsrv_section_connection)))
        choices(ssh, current, { "${it.name}  ·  ${RemoteConnection.summary(it)}" }) {
            chosen = it.id
            cancelReset()
            render()
        }
        content.addView(sectionTitle(getString(R.string.set_b_rsrv_section_servers, current.name.uppercase())))
        for (def in LspCatalog.remote) {
            val on = settings.serverOn(current.id, def.id)
            switchRow(def.spec.name, on, def.description.ifEmpty { null }) {
                settings.setServerOn(current.id, def.id, it)
                render()
            }
            if (on) {
                val typed = settings.command(current.id, def.id)
                content.addView(
                    wide(getString(R.string.set_b_rsrv_command_prefix, typed.ifEmpty { def.launch.joinToString(" ") })) { askCommand(current, def.id, def.launch.joinToString(" "), typed) }
                        .apply { isAllCaps = false },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(2), 0, dp(6)) },
                )
            }
        }

        defaultsSection(
            question = getString(R.string.set_b_rsrv_reset_question, current.name),
            done = getString(R.string.set_b_rsrv_reset_done, current.name),
        ) { settings.reset(current.id, LspCatalog.remote.map { it.id }) }
    }

    private fun askCommand(c: RemoteConnection, serverId: String, usual: String, typed: String) {
        GitUi.ask(
            this, getString(R.string.set_b_rsrv_command_title, c.name), listOf(Triple(usual, typed, false)), getString(R.string.common_save),
            getString(R.string.set_b_rsrv_command_note),
        ) { v ->
            if (settings.setCommand(c.id, serverId, v[0])) render()
            else GitUi.toast(this, getString(R.string.set_b_rsrv_command_error))
        }
    }
}
