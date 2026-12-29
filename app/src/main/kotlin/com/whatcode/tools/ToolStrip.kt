package com.whatcode.tools

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.VectorIcon

/** The strip of tools at the left of a tool's side bar, looking like the one of the main window. */
object ToolStrip {

    private fun look(tool: Tool): Pair<Icon, Int> = when (tool) {
        Tool.EDITOR -> Icon.CODE to R.string.exp_code_editor_caption
        Tool.EXPLORER -> Icon.FOLDER to R.string.exp_explorer_caption
        Tool.TERMINAL -> Icon.TERMINAL to R.string.exp_terminal
        Tool.AGENT -> Icon.COMMANDS to R.string.exp_agent
        Tool.ASSISTANT -> Icon.SPARK to R.string.personal_title
        Tool.PLUGINS -> Icon.PLUGINS to R.string.exp_plugins
        Tool.API -> Icon.API to R.string.exp_api_caption
        Tool.SQL -> Icon.SCHEMA to R.string.exp_sql_caption
        Tool.DATABASE -> Icon.SCHEMA to Tools.label(tool)
        Tool.REMOTE -> Icon.FOLDER to Tools.label(tool)
        Tool.GIT -> Icon.GIT to Tools.label(tool)
        Tool.CI -> Icon.RUN to Tools.label(tool)
        Tool.TERMUX -> Icon.FOLDER to Tools.label(tool)
    }

    /** [tool] or [plugin] is the screen that shows; [leaving] runs before another one is opened. */
    fun view(activity: Activity, tool: Tool?, plugin: String?, leaving: () -> Unit): View {
        val palette = AppTheme.palette(activity)
        fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
        val cells = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val screens = Tools.pluginScreens(activity)
        for (key in Tools.choices.shownScreens(screens.keys.toList())) {
            val other = Tool.values().firstOrNull { it.key == key }
            val id = key.removePrefix(ToolChoices.PLUGIN)
            val name = if (other != null) activity.getString(look(other).second) else screens[id]?.title ?: continue
            val icon = other?.let { look(it).first } ?: Icon.PLUGINS
            val here = if (other != null) other == tool else id == plugin
            val color = if (here) palette.text else palette.muted
            val image = ImageView(activity).apply {
                setImageDrawable(VectorIcon(icon, dp(22)))
                setColorFilter(color)
            }
            val label = TextView(activity).apply {
                text = name
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(color)
            }
            val column = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(image, LinearLayout.LayoutParams(dp(22), dp(22)))
                addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(3), 0, 0) })
            }
            val cell = FrameLayout(activity).apply {
                contentDescription = name
                isSelected = here
                if (here) setBackgroundColor(palette.accentSoft)
                setOnClickListener {
                    leaving()
                    when {
                        here -> Unit
                        other != null -> Tools.go(activity, other)
                        else -> Tools.openPlugin(activity, id)
                    }
                }
            }
            cell.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            if (here) {
                val bar = View(activity).apply { setBackgroundColor(palette.accent) }
                cell.addView(bar, FrameLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
            }
            cells.addView(cell, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(68)))
        }
        return ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(palette.rail)
            addView(cells)
        }
    }
}
