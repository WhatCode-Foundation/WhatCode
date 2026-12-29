package com.whatcode.settings

import android.app.AlertDialog
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.tools.RailButton
import com.whatcode.tools.Tool
import com.whatcode.tools.ToolChoices
import com.whatcode.tools.Tools
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.ui.SettingsPage

/** Which tools the app has, in what order, and which buttons the code editor's side bar shows. */
class ToolsActivity : SettingsPage("Tools") {

    /** The tool that was just removed, for the Undo row. */
    private var removed: Tool? = null

    override val pageTitle: String get() = getString(R.string.tools_title)

    override fun render() {
        content.removeAllViews()
        val choices = Tools.choices
        content.addView(sectionTitle(getString(R.string.tools_section)))
        content.addView(muted(getString(R.string.tools_about)))
        removed?.let { tool ->
            content.addView(
                wide(getString(R.string.tools_removed, getString(Tools.label(tool)))) { keep(Tools.choices.set(tool, true)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)),
            )
        }
        val screens = Tools.pluginScreens(this)
        val plugins = screens.keys.toList()
        for (key in choices.screens(plugins)) {
            val move: (Int) -> Unit = { by -> keep(Tools.choices.moveScreen(key, by, plugins)) }
            val tool = Tool.values().firstOrNull { it.key == key }
            if (tool != null) {
                row(
                    getString(Tools.label(tool)), choices.on(tool),
                    if (choices.on(tool) && !choices.removable(tool)) getString(R.string.tools_last) else null,
                    { on -> if (on) keep(Tools.choices.set(tool, true)) else remove(tool) }, move,
                )
            } else {
                val id = key.removePrefix(ToolChoices.PLUGIN)
                val screen = screens[id] ?: continue
                row(screen.title, id !in choices.screenOff, null, { on -> keep(Tools.choices.setScreen(id, on)) }, move)
            }
        }
        content.addView(
            wide(getString(R.string.setup_again)) { com.whatcode.setup.SetupActivity.again(this) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)),
        )
        content.addView(sectionTitle(getString(R.string.tools_start_section)))
        content.addView(
            wide(choices.startKey?.let(::screenName) ?: getString(R.string.tools_start_last)) { pickStart() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)),
        )
        content.addView(sectionTitle(getString(R.string.tools_rail_section)))
        content.addView(muted(getString(R.string.tools_rail_about)))
        for (button in choices.railOrder) {
            if (button.tool?.let(choices::on) == false) continue
            val last = choices.rail() == listOf(button)
            row(
                getString(label(button)), button !in choices.railHidden, if (last) getString(R.string.tools_rail_about) else null,
                { shown -> keep(Tools.choices.setRail(button, shown)) },
                { by -> keep(Tools.choices.move(button, by)) },
            )
        }
    }

    private fun screenName(key: String): String? =
        Tool.values().firstOrNull { it.key == key }?.let { getString(Tools.label(it)) }
            ?: Tools.pluginScreens(this)[key.removePrefix(ToolChoices.PLUGIN)]?.title

    private fun pickStart() {
        val choices = Tools.choices
        val plugins = Tools.pluginScreens(this).keys.toList()
        val screens = listOf<String?>(null) + choices.screens(plugins).filter(choices::onKey)
        val names = screens.map { key -> key?.let(::screenName) ?: getString(R.string.tools_start_last) }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.tools_start_section)
            .setSingleChoiceItems(names.toTypedArray(), screens.indexOf(choices.startKey)) { dialog, i ->
                dialog.dismiss()
                keep(Tools.choices.withStart(screens[i]))
            }
            .show()
    }

    private fun label(button: RailButton): Int = when (button) {
        RailButton.FILES -> R.string.tool_button_files
        RailButton.SEARCH -> R.string.tool_button_search
        RailButton.RUN -> R.string.tool_button_run
        RailButton.GIT -> R.string.tool_git
        RailButton.PLUGINS -> R.string.tool_button_find_plugins
        RailButton.AGENT -> R.string.tool_agent
        RailButton.ASSISTANT -> R.string.tool_assistant
    }

    /** A switch with arrows to move it. [why] says why the switch cannot be changed. */
    private fun row(name: String, on: Boolean, why: String?, change: (Boolean) -> Unit, move: (Int) -> Unit) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(toggle(name, on, why == null, why, change), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(
            Icons.button(this, Icon.UP, getString(R.string.tools_move_up, name), palette.muted) { move(-1) },
            LinearLayout.LayoutParams(dp(40), dp(44)),
        )
        row.addView(
            Icons.button(this, Icon.DOWN, getString(R.string.tools_move_down, name), palette.muted) { move(1) },
            LinearLayout.LayoutParams(dp(40), dp(44)),
        )
        content.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2).apply { setMargins(0, dp(4), 0, dp(4)) })
    }

    private fun keep(next: ToolChoices) {
        removed = null
        Tools.save(this, next)
        content.post { render() }
    }

    private fun remove(tool: Tool) {
        fun go() {
            Tools.save(this, Tools.choices.set(tool, false))
            removed = tool
            content.post { render() }
        }
        val also = Tools.alsoStops(tool) ?: return go()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.tools_remove_title, getString(Tools.label(tool))))
            .setMessage(also)
            .setPositiveButton(R.string.tools_remove) { _, _ -> go() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> render() }
            .setOnCancelListener { render() }
            .show()
    }
}
