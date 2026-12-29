package com.whatcode.tools

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.whatcode.MainActivity
import com.whatcode.R
import com.whatcode.api.ApiTesterActivity
import com.whatcode.db.SqliteViewerActivity
import com.whatcode.git.GitScreenActivity
import com.whatcode.hosting.PullRequestsActivity
import com.whatcode.remote.RemoteFilesActivity
import com.whatcode.schema.SchemaActivity
import com.whatcode.settings.PluginsActivity
import com.whatcode.actions.ActionAdb
import com.whatcode.actions.ActionAlarms
import com.whatcode.actions.ActionEngine
import com.whatcode.assistant.AgentRun
import com.whatcode.assistant.Reminders
import com.whatcode.assistant.Wake
import com.whatcode.plugins.PluginHub
import com.whatcode.plugins.PluginScreenActivity
import com.whatcode.plugins.PluginToolScreen
import com.whatcode.terminal.TerminalHub

/** The saved [ToolChoices], read once when the app starts. */
object Tools {

    const val EXTRA_SWITCHED = "switched_tool"
    const val EXTRA_SCREEN = "tool_screen"
    const val EXTRA_EXIT = "tool_exit"
    const val EXTRA_REMOTE = "tool_remote"
    const val EXTRA_FOLDER = "cwd"
    const val EXTRA_OPEN = "tool_open"
    const val EXTRA_LINE = "tool_open_line"

    fun folder(context: Context): String? = prefs(context).getString("folder", null)

    fun keepFolder(context: Context, path: String?) = prefs(context).edit().putString("folder", path).apply()

    /** The screens visited, for Back, across the main window and the tools with screens of their own. */
    val history = ScreenHistory()

    /** The screen the app opened on; Back leaves the app from it. */
    var launch = Tool.EXPLORER.key

    /** Switches to the screen of [key], a tool's or a plugin's. */
    fun go(from: Activity, key: String) {
        if (key.startsWith(ToolChoices.PLUGIN)) openPlugin(from, key.removePrefix(ToolChoices.PLUGIN))
        else Tool.values().firstOrNull { it.key == key }?.let { go(from, it) }
    }

    /** Whether the screen of [key] can be gone to. */
    fun available(context: Context, key: String): Boolean =
        choices.onKey(key) && (!key.startsWith(ToolChoices.PLUGIN) || key.removePrefix(ToolChoices.PLUGIN) in pluginScreens(context))

    /** Switches to [tool], bringing back its screen as it was left when it is still open. */
    fun go(from: Activity, tool: Tool) {
        val screen = when (tool) {
            Tool.API -> ApiTesterActivity::class.java
            Tool.SQL -> SchemaActivity::class.java
            Tool.PLUGINS -> PluginsActivity::class.java
            Tool.GIT -> GitScreenActivity::class.java
            Tool.CI -> PullRequestsActivity::class.java
            Tool.REMOTE -> RemoteFilesActivity::class.java
            Tool.DATABASE -> SqliteViewerActivity::class.java
            else -> MainActivity::class.java
        }
        val intent = Intent(from, screen)
        // Git and CI work in the folder that was open last.
        if (tool == Tool.GIT || tool == Tool.CI) folder(from)?.let { intent.putExtra(EXTRA_FOLDER, it) }
        from.startActivity(
            intent
                .putExtra(EXTRA_SWITCHED, true)
                .putExtra(EXTRA_SCREEN, tool.key)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    /** The screens that installed plugins add to the list, by plugin. Empty while the Plugins tool is off. */
    fun pluginScreens(context: Context, enabled: Boolean = on(Tool.PLUGINS)): Map<String, PluginToolScreen> {
        if (!enabled) return emptyMap()
        return runCatching {
            PluginHub.store(context).list().filter { it.state.enabled }
                .mapNotNull { p -> p.manifest.screen?.let { p.manifest.id to it } }.toMap()
        }.getOrDefault(emptyMap())
    }

    /** Whether the side bar has nothing to switch between. */
    fun single(context: Context): Boolean = choices.single(pluginScreens(context).keys.toList())

    fun openPlugin(from: Activity, plugin: String) {
        from.startActivity(
            PluginScreenActivity.toolIntent(from, plugin)
                .putExtra(EXTRA_SWITCHED, true)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    @Volatile
    var choices = ToolChoices()
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("tools", Context.MODE_PRIVATE)

    fun load(context: Context) {
        val saved = prefs(context)
        choices = ToolChoices.read(
            saved.getString("order", null), saved.getString("off", null),
            saved.getString("rail_order", null), saved.getString("rail_hidden", null), saved.getString("start", null),
            saved.getString("mix", null), saved.getString("screen_off", null),
        )
    }

    fun on(tool: Tool): Boolean = choices.on(tool)

    fun lastUsed(context: Context): String? = prefs(context).getString("last", null)

    fun used(context: Context, key: String) = prefs(context).edit().putString("last", key).apply()

    /** Saves [next], and stops or restarts the background work of the tools that changed. */
    fun save(context: Context, next: ToolChoices) {
        val app = context.applicationContext
        val before = choices
        choices = next
        prefs(app).edit()
            .putString("order", next.order.joinToString(",") { it.key })
            .putString("off", next.off.joinToString(",") { it.key })
            .putString("rail_order", next.railOrder.joinToString(",") { it.key })
            .putString("rail_hidden", next.railHidden.joinToString(",") { it.key })
            .putString("start", next.startKey ?: ToolChoices.LAST)
            .putString("mix", next.mix.joinToString(","))
            .putString("screen_off", next.screenOff.joinToString(","))
            .apply()
        if (before.on(Tool.ASSISTANT) != next.on(Tool.ASSISTANT)) {
            if (!next.on(Tool.ASSISTANT)) {
                ActionEngine.stopAll()
                ActionAdb.stop(app)
            }
            ActionAlarms.sync(app)
            Reminders.sync(app)
            Wake.sync(app)
        }
        if (before.on(Tool.PLUGINS) != next.on(Tool.PLUGINS)) PluginHub.runner(app).sync() else PluginHub.runner(app).toolsChanged()
        if (before.on(Tool.AGENT) && !next.on(Tool.AGENT)) AgentRun.shutDown()
        // Running shells end with the Terminal tool. Git and the Termux files start the server again when they need it.
        if (before.on(Tool.TERMINAL) && !next.on(Tool.TERMINAL)) {
            TerminalHub.init(app)
            TerminalHub.stopServer()
        }
    }

    fun label(tool: Tool): Int = when (tool) {
        Tool.EDITOR -> R.string.tool_editor
        Tool.EXPLORER -> R.string.tool_explorer
        Tool.TERMINAL -> R.string.tool_terminal
        Tool.TERMUX -> R.string.tool_termux
        Tool.AGENT -> R.string.tool_agent
        Tool.ASSISTANT -> R.string.tool_assistant
        Tool.PLUGINS -> R.string.tool_plugins
        Tool.API -> R.string.tool_api
        Tool.SQL -> R.string.tool_sql
        Tool.DATABASE -> R.string.tool_database
        Tool.REMOTE -> R.string.tool_remote
        Tool.GIT -> R.string.tool_git
        Tool.CI -> R.string.tool_ci
    }

    /** What else stops working without [tool], or null. */
    fun alsoStops(tool: Tool): Int? = when (tool) {
        Tool.TERMINAL -> R.string.tool_stops_terminal
        Tool.GIT -> R.string.tool_stops_git
        Tool.ASSISTANT -> R.string.tool_stops_assistant
        Tool.AGENT -> R.string.tool_stops_agent
        Tool.PLUGINS -> R.string.tool_stops_plugins
        else -> null
    }

    /** The tool a settings page belongs to, by the page's class name; null for a page that always shows. */
    fun ofPage(name: String): Tool? = when (name.substringAfterLast('.')) {
        "TerminalActivity", "EnvCheckActivity", "DebuggersActivity" -> Tool.TERMINAL
        "GitSettingsActivity" -> Tool.GIT
        "GitHostingActivity" -> Tool.CI
        "AgentSettingsActivity" -> Tool.AGENT
        "AssistantActivity", "ScreenControlActivity" -> Tool.ASSISTANT
        "PluginsActivity" -> Tool.PLUGINS
        else -> null
    }

    fun pageShown(name: String): Boolean = ofPage(name)?.let(::on) != false

    /** Runs [then] when [tool] is on, and otherwise offers to turn it on first. */
    fun ask(activity: Activity, tool: Tool, then: () -> Unit) {
        if (on(tool)) return then()
        offer(activity, tool, then) {}
    }

    internal fun offer(activity: Activity, tool: Tool, yes: () -> Unit, no: () -> Unit) {
        AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(activity.getString(R.string.tool_off_title, activity.getString(label(tool))))
            .setMessage(R.string.tool_off_message)
            .setPositiveButton(R.string.tool_turn_on) { _, _ ->
                save(activity, choices.set(tool, true))
                yes()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> no() }
            .setOnCancelListener { no() }
            .show()
    }

    /**
     * For a screen that was opened while its tool is off, from a file, a widget or a link. True when it is off: the
     * screen must return from onCreate at once. It is opened again if the person turns the tool on.
     */
    fun blocks(screen: Activity, tool: Tool): Boolean {
        if (on(tool)) return false
        screen.startActivity(
            Intent(screen, ToolOfferActivity::class.java)
                .putExtra(ToolOfferActivity.TOOL, tool.key)
                .putExtra(ToolOfferActivity.THEN, Intent(screen.intent).setClass(screen, screen.javaClass))
                .addFlags(screen.intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
        screen.finish()
        return true
    }
}

/** The question [Tools.blocks] asks, over whatever was in front. Not exported. */
class ToolOfferActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tool = Tool.values().firstOrNull { it.key == intent.getStringExtra(TOOL) } ?: return finish()
        @Suppress("DEPRECATION")
        val then = intent.getParcelableExtra<Intent>(THEN)
        Tools.offer(this, tool, {
            then?.let { startActivity(it) }
            finish()
        }, ::finish)
    }

    companion object {
        const val TOOL = "tool"
        const val THEN = "then"
    }
}
