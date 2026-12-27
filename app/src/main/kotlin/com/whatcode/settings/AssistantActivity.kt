package com.whatcode.settings

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import com.whatcode.assistant.LocalServers
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.ui.ThemedPopup
import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.assistant.AssistantSettings
import com.whatcode.assistant.assistantSettings
import com.whatcode.ErrorLog
import com.whatcode.assistant.ActionKind
import com.whatcode.assistant.assistantPermissions
import com.whatcode.git.GitUi
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Assistant: the switch, the service's address and model, how much text is sent, and the key. */
class AssistantActivity : SettingsPage("Assistant") {

    private val settings by lazy { assistantSettings(this) }

    private var localButton: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_FIND_LOCAL, false)) {
            localButton?.let { it.post { findLocal(it) } }
        }
    }

    override fun render() {
        content.removeAllViews()
        localButton = null
        switchRow(
            "Use the assistant", settings.enabled,
            "Off until you turn it on. A round button floats over the app: tap it, then circle something to have it " +
                "explained, or tap a spot and type what you want done. It asks before it sends or does anything. " +
                "No usage data is collected.",
        ) {
            settings.enabled = it
            render()
        }
        if (settings.enabled) {
            service()
            small()
            permissions()
        }

        defaultsSection(
            question = "Turn the assistant off and forget the address, the model and the most text sent? A saved key is kept for the " +
                "address it was typed for. Every Always accept is revoked.",
            done = "Assistant returned to default",
        ) {
            settings.reset()
            assistantPermissions(this).revokeAll()
        }
    }

    /** What runs without asking; each can be turned off again here. */
    private fun permissions() {
        val permissions = assistantPermissions(this)
        content.addView(sectionTitle("ALWAYS ACCEPT"))
        content.addView(muted("Switched on, that type of action runs without asking. These choices stay on this phone."))
        val (safe, always) = ActionKind.values().partition { it.automatable }
        for (kind in safe) {
            switchRow(kind.label, permissions.automatic(kind), kind.about) {
                permissions.set(kind, it)
                render()
            }
        }
        if (safe.any(permissions::automatic)) action("Revoke all") {
            permissions.revokeAll()
            render()
        }
        content.addView(muted("Always asked: " + always.joinToString(", ") { it.label.lowercase() } + "."))
    }

    private fun service() {
        content.addView(sectionTitle("SERVICE"))
        content.addView(muted("Any service that accepts chat completion requests over https. Type its address (such as https://host/v1), the name of a model and your own key. A server on this phone needs no key."))
        localButton = wide("Use a server on this phone") {}.apply {
            isAllCaps = false
            setOnClickListener { findLocal(it) }
            content.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) })
        }
        action(settings.address.ifEmpty { "Set the address" }) {
            GitUi.ask(this, "Address", listOf(Triple("https://host/v1", settings.address, false)), "Save") { v ->
                val text = v[0].trim()
                if (text.isEmpty() || com.whatcode.assistant.Endpoint.parse(text) != null) {
                    settings.address = text
                    render()
                    fillModel()
                } else {
                    GitUi.toast(this, "Type an https address, such as https://host/v1, or one of this phone, such as http://127.0.0.1:8080/v1.")
                }
            }
        }
        action(settings.model.ifEmpty { "Set the model" }) {
            GitUi.ask(this, "Model", listOf(Triple("Name of the model", settings.model, false)), "Save") { v ->
                val text = v[0].trim()
                if (text.isEmpty() || AssistantSettings.isModel(text)) {
                    settings.model = text
                    render()
                } else {
                    GitUi.toast(this, "A model name has no spaces and at most ${AssistantSettings.MAX_MODEL} characters.")
                }
            }
        }
        if (settings.address.isNotEmpty()) content.addView(muted("The key is kept for this address only. Changing the address means typing the key again."))

        numberRow(
            "Most text sent", settings.maxChars, AssistantSettings.CHARS_PRESETS,
            AssistantSettings.CHARS_RANGE.first, AssistantSettings.CHARS_RANGE.last,
            show = { String.format("%,d characters", it) },
            note = "Longer selections and diffs are cut, and what is left out is said in the text shown before sending.",
        ) { settings.maxChars = it }

        switchRow(
            "Send screenshots to model (vision)", settings.vision,
            "Turn on only if your model supports image inputs. When on, web testing sub-agents can inspect screenshots visually instead of relying only on layout checks.",
        ) {
            settings.vision = it
            render()
        }

        content.addView(sectionTitle("KEY"))
        if (settings.endpoint?.local == true) {
            content.addView(muted("No key is needed or sent to a server on this phone."))
            return
        }
        val saved = settings.key() != null
        content.addView(muted(if (saved) "A key is saved." else "No key is saved."))
        action(if (saved) "Replace the key" else "Add a key") {
            if (settings.address.isEmpty()) return@action GitUi.toast(this, "Set the address first.")
            GitUi.ask(this, "Key", listOf(Triple("Key", "", true)), "Save") { v ->
                try {
                    if (!settings.setKey(v[0])) GitUi.toast(this, "Set the address first.")
                } catch (e: Exception) {
                    ErrorLog.log(applicationContext, "Saving the assistant's key", e)
                    GitUi.toast(this, "The key could not be saved.")
                }
                render()
            }
        }
        if (saved) action("Remove the key") {
            settings.setKey(null)
            render()
        }
        content.addView(muted("The key is locked with the Android Keystore and left out of backups and settings exports."))
    }

    private fun small() {
        content.addView(sectionTitle("SMALL MODEL"))
        content.addView(muted("A lighter, faster model for quick jobs: commit messages, explaining, fixing a problem and inline suggestions. Left empty, the main model does them. Tasks you type always use the main model."))
        action(settings.smallModel.ifEmpty { "Set the small model" }) {
            GitUi.ask(this, "Small model", listOf(Triple("Name, or empty for the main model", settings.smallModel, false)), "Save") { v ->
                val text = v[0].trim()
                if (text.isEmpty() || AssistantSettings.isModel(text)) {
                    settings.smallModel = text
                    render()
                } else {
                    GitUi.toast(this, "A model name has no spaces and at most ${AssistantSettings.MAX_MODEL} characters.")
                }
            }
        }
        action(settings.smallAddress.ifEmpty { "Runs on the same service" }) {
            GitUi.ask(this, "Server on this phone", listOf(Triple("http://127.0.0.1:8080/v1, or empty", settings.smallAddress, false)), "Save") { v ->
                val text = v[0].trim()
                if (text.isEmpty() || com.whatcode.assistant.Endpoint.parse(text)?.local == true) {
                    settings.smallAddress = text
                    render()
                } else {
                    GitUi.toast(this, "Type an address of this phone, such as http://127.0.0.1:8080/v1, or leave it empty.")
                }
            }
        }
        switchRow(
            "Inline suggestions", settings.inline,
            "Suggests code when you pause typing; Accept or Tab puts it in. While on, the lines around the cursor are sent " +
                "to the small model without asking each time. Files that look like they hold secrets are left out.",
        ) {
            settings.inline = it
            render()
        }
    }

    private fun localHttp() = HttpsHostHttp(PROBE_MS, loopbackHttp = true)

    /** Looks for model servers on the usual ports, off the screen's thread, and lets the person pick a model. */
    private fun findLocal(anchor: View) {
        GitUi.toast(this, "Looking for a server on this phone")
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
                servers.any { it.loading } -> "A server is still loading its model. Try again in a moment."
                servers.isNotEmpty() -> "A server is running but lists no model. Add one to it, then try again."
                else -> "Nothing answered on ports ${LocalServers.PORTS.joinToString(", ")}. In the built-in terminal or Termux, start " +
                    "llama-server -m model.gguf --port 8080, or ollama serve. For another port, set the address yourself."
            }
            AlertDialog.Builder(this).setTitle("No model found").setMessage(why).setPositiveButton("OK", null).show()
            return
        }
        val popup = ThemedPopup(this, anchor)
        choices.forEachIndexed { i, (server, model) ->
            popup.menu.add(0, i, i, "$model (port ${server.address.substringAfterLast(':').substringBefore('/')})")
        }
        popup.setOnMenuItemClickListener { item ->
            val (server, model) = choices[item.itemId]
            settings.useLocal(server.address, model)
            render()
            GitUi.toast(this, "Using $model. Most text sent is ${String.format("%,d", settings.maxChars)} characters.")
            true
        }
        popup.show()
    }

    /** After an address of this phone was typed: takes the model's name from the server. */
    private fun fillModel() {
        val address = settings.endpoint?.takeIf { it.local }?.text ?: return
        settings.useLocal(address, settings.model)
        render()
        Thread {
            val name = LocalServers.probe(localHttp(), address)?.models?.firstOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed || settings.address != address) return@runOnUiThread
                if (name == null) return@runOnUiThread GitUi.toast(this, "No server answered there yet.")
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
        private const val PROBE_MS = 3_000
        private const val MAX_CHOICES = 20
    }
}
