package com.whatcode.tools

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.whatcode.R
import com.whatcode.actions.ActionAdb
import com.whatcode.actions.ActionAlarms
import com.whatcode.actions.ActionEngine
import com.whatcode.assistant.Reminders
import com.whatcode.assistant.Wake
import com.whatcode.plugins.PluginHub
import com.whatcode.terminal.TerminalHub

/** The saved [ToolChoices], read once when the app starts. */
object Tools {

    @Volatile
    var choices = ToolChoices()
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("tools", Context.MODE_PRIVATE)

    fun load(context: Context) {
        val saved = prefs(context)
        choices = ToolChoices.read(
            saved.getString("order", null), saved.getString("off", null),
            saved.getString("rail_order", null), saved.getString("rail_hidden", null), saved.getString("start", null),
        )
    }

    fun on(tool: Tool): Boolean = choices.on(tool)

    fun lastUsed(context: Context): Tool? {
        val key = prefs(context).getString("last", null)
        return Tool.values().firstOrNull { it.key == key }
    }

    fun used(context: Context, tool: Tool) = prefs(context).edit().putString("last", tool.key).apply()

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
            .putString("start", next.start?.key ?: ToolChoices.LAST)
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
        if (before.on(Tool.PLUGINS) != next.on(Tool.PLUGINS)) PluginHub.runner(app).sync()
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
