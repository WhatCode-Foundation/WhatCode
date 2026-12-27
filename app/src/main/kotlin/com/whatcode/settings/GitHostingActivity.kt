package com.whatcode.settings

import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.ErrorLog
import com.whatcode.git.GitUi
import com.whatcode.hosting.HostProject
import com.whatcode.hosting.Provider
import com.whatcode.hosting.hostSettings
import com.whatcode.ui.SettingsPage

/** Settings > Tools > GitHub and GitLab: the switch, the GitLab address and the two tokens. */
class GitHostingActivity : SettingsPage("GitHub and GitLab") {

    private val settings by lazy { hostSettings(this) }

    override fun render() {
        content.removeAllViews()
        switchRow(
            getString(R.string.set_a_host_use), settings.enabled,
            getString(R.string.set_a_host_use_note),
        ) {
            settings.enabled = it
            render()
        }
        if (settings.enabled) services()

        defaultsSection(
            question = getString(R.string.set_a_host_reset_question),
            done = getString(R.string.set_a_host_reset_done),
        ) { settings.reset() }
    }

    private fun services() {
        content.addView(sectionTitle(getString(R.string.set_a_host_section_gitlab)))
        content.addView(muted(getString(R.string.set_a_host_gitlab_note)))
        action(settings.gitlabHost) {
            GitUi.ask(this, getString(R.string.set_a_host_gitlab_title), listOf(Triple("gitlab.com", settings.gitlabHost, false)), getString(R.string.common_save)) { v ->
                val host = v[0].trim().removePrefix("https://").trimEnd('/').lowercase()
                if (host.isEmpty() || HostProject.isHost(host)) {
                    settings.gitlabHost = host.ifEmpty { HostProject.GITLAB_DEFAULT }
                    render()
                } else {
                    GitUi.toast(this, getString(R.string.set_a_host_gitlab_invalid))
                }
            }
        }

        token(Provider.GITHUB, getString(R.string.set_a_host_github_scope))
        token(Provider.GITLAB, getString(R.string.set_a_host_gitlab_scope))
        content.addView(muted(getString(R.string.set_a_host_keystore_note)))
    }

    private fun token(provider: Provider, about: String) {
        content.addView(sectionTitle(getString(R.string.set_a_host_token_section, provider.label.uppercase())))
        content.addView(muted(about))
        val saved = settings.token(provider) != null
        content.addView(muted(getString(if (saved) R.string.set_a_host_token_saved else R.string.set_a_host_no_token)))
        action(getString(if (saved) R.string.set_a_host_replace_token else R.string.set_a_host_add_token)) {
            GitUi.ask(this, getString(R.string.set_a_host_token_title, provider.label), listOf(Triple(getString(R.string.set_a_host_token_hint), "", true)), getString(R.string.common_save)) { v ->
                try {
                    settings.setToken(provider, v[0])
                } catch (e: Exception) {
                    ErrorLog.log(applicationContext, "Saving a token", e)
                    GitUi.toast(this, getString(R.string.set_a_host_token_save_failed))
                }
                render()
            }
        }
        if (saved) action(getString(R.string.set_a_host_remove_token)) {
            settings.setToken(provider, null)
            render()
        }
    }

    private fun action(label: String, run: () -> Unit) = content.addView(
        wide(label, run).apply { isAllCaps = false },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
    )
}
