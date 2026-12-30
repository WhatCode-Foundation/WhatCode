package com.whatcode.explorer

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.R
import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.VectorIcon
import com.whatcode.ui.ui

/** One choice in a row of the View and Sort options: [on] when it is the one in use. */
private class Choice(val icon: Icon, val label: String, val on: Boolean, val tap: () -> Unit)

/** Adds the View and Sort choices to [rows]; [redraw] is called after one is tapped. */
internal fun addViewAndSort(
    activity: Activity,
    palette: AppTheme.Palette,
    options: ExplorerOptions,
    rows: LinearLayout,
    redraw: () -> Unit,
) {
    fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    fun heading(text: String) {
        rows.addView(
            TextView(activity).apply {
                this.text = context.ui(text)
                setTextColor(palette.muted)
                textSize = 12f
                setPadding(dp(18), dp(14), dp(14), dp(2))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    // Equal cells side by side: an icon, its name, and a bar under the one that is on. A tap changes the
    // option, and the cells are drawn again so the bar moves.
    fun choices(list: List<Choice>) {
        val line = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        for (c in list) {
            val tint = if (c.on) palette.accent else palette.muted
            val cell = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(10), 0, 0)
                contentDescription = context.ui(c.label)
                background = AppTheme.pressable(activity, Color.TRANSPARENT, palette.ripple, 8f)
                setOnClickListener {
                    c.tap()
                    redraw()
                }
            }
            cell.addView(
                ImageView(activity).apply {
                    setImageDrawable(VectorIcon(c.icon, dp(24)))
                    setColorFilter(tint)
                },
                LinearLayout.LayoutParams(dp(24), dp(24))
            )
            cell.addView(
                TextView(activity).apply {
                    text = context.ui(c.label)
                    textSize = 11f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setTextColor(if (c.on) palette.text else palette.muted)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
            )
            cell.addView(
                View(activity).apply {
                    setBackgroundColor(palette.accent)
                    visibility = if (c.on) View.VISIBLE else View.INVISIBLE
                },
                LinearLayout.LayoutParams(dp(28), dp(3)).apply { topMargin = dp(6) }
            )
            line.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(1), 0, dp(1), 0) })
        }
        rows.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    heading(activity.getString(R.string.exp_section_view))
    choices(
        listOf(
            Choice(Icon.VIEW_DETAILED, activity.getString(R.string.exp_view_detailed), options.mode == ExplorerSort.Mode.DETAILED) { options.setMode(ExplorerSort.Mode.DETAILED) },
            Choice(Icon.VIEW_COMPACT, activity.getString(R.string.exp_view_compact), options.mode == ExplorerSort.Mode.COMPACT) { options.setMode(ExplorerSort.Mode.COMPACT) },
            Choice(Icon.VIEW_GRID, activity.getString(R.string.exp_view_grid), options.mode == ExplorerSort.Mode.GRID) { options.setMode(ExplorerSort.Mode.GRID) },
            Choice(Icon.HIDDEN, activity.getString(R.string.exp_view_hidden), options.showHidden) { options.toggleHidden() },
        )
    )
    heading(activity.getString(R.string.exp_section_sort))
    choices(
        listOf(
            Choice(Icon.SORT_NAME, activity.getString(R.string.exp_sort_name), options.sort == ExplorerSort.Key.NAME) { options.setSort(ExplorerSort.Key.NAME) },
            Choice(Icon.SORT_SIZE, activity.getString(R.string.exp_sort_size), options.sort == ExplorerSort.Key.SIZE) { options.setSort(ExplorerSort.Key.SIZE) },
            Choice(Icon.SORT_DATE, activity.getString(R.string.exp_sort_date), options.sort == ExplorerSort.Key.DATE) { options.setSort(ExplorerSort.Key.DATE) },
            Choice(Icon.FILE, activity.getString(R.string.exp_sort_type), options.sort == ExplorerSort.Key.TYPE) { options.setSort(ExplorerSort.Key.TYPE) },
            Choice(Icon.SORT_DESC, activity.getString(R.string.exp_sort_desc), options.descending) { options.toggleDescending() },
        )
    )
}
