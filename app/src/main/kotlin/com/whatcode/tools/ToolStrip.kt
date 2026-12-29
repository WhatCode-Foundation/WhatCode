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
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.VectorIcon

/** The strip of tools at the left of a tool's side bar, looking like the one of the main window. */
object ToolStrip {

    /** [tool] or [plugin] is the screen that shows; [leaving] runs before another one is opened. */
    fun view(activity: Activity, tool: Tool?, plugin: String?, leaving: () -> Unit): View {
        val palette = AppTheme.palette(activity)
        val cells = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(activity, 8), 0, dp(activity, 8))
        }
        add(cells, activity, tool, plugin) { other, id ->
            leaving()
            when {
                other != null -> if (other != tool) Tools.go(activity, other)
                id != null && id != plugin -> Tools.openPlugin(activity, id)
            }
        }
        return ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(palette.rail)
            addView(cells)
        }
    }

    private fun dp(activity: Activity, v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    /**
     * Adds a cell to [cells] for every tool and plugin screen that is on, in the person's order. [pick] gets the tool,
     * or else the plugin's id. [skip] is left out.
     */
    fun add(cells: LinearLayout, activity: Activity, tool: Tool?, plugin: String?, skip: Tool? = null, pick: (Tool?, String?) -> Unit) {
        val palette = AppTheme.palette(activity)
        val screens = Tools.pluginScreens(activity)
        for (key in Tools.choices.shownScreens(screens.keys.toList())) {
            val other = Tool.values().firstOrNull { it.key == key }
            if (other != null && other == skip) continue
            val id = if (other == null) key.removePrefix(ToolChoices.PLUGIN) else null
            val name = if (other != null) activity.getString(other.info.caption) else screens[id]?.title ?: continue
            val here = if (other != null) other == tool else id == plugin
            val color = if (here) palette.text else palette.muted
            val image = ImageView(activity).apply {
                setImageDrawable(VectorIcon(other?.info?.icon ?: Icon.PLUGINS, dp(activity, 22)))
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
                addView(image, LinearLayout.LayoutParams(dp(activity, 22), dp(activity, 22)))
                addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(activity, 3), 0, 0) })
            }
            val cell = FrameLayout(activity).apply {
                contentDescription = other?.let { activity.getString(it.info.name) } ?: name
                isSelected = here
                if (here) setBackgroundColor(palette.accentSoft)
                setOnClickListener { pick(other, id) }
            }
            cell.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            if (here) {
                val bar = View(activity).apply { setBackgroundColor(palette.accent) }
                cell.addView(bar, FrameLayout.LayoutParams(dp(activity, 3), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
            }
            cells.addView(cell, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 68)))
        }
    }
}
