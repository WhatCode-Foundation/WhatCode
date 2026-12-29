package com.whatcode.tools

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.MainActivity
import com.whatcode.R
import com.whatcode.accessibility.Modal
import com.whatcode.settings.SettingsActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/**
 * The side bar of a tool that has a screen of its own: its pages, an arrow to the list of tools, and Settings.
 * [pages] are the pages' names, [selected] the one that shows and [show] switches to another.
 */
class ToolFrame(
    private val activity: Activity,
    /** Null for Settings, which cannot be removed. */
    private val tool: Tool?,
    private val pages: List<Int>,
    private val selected: () -> Int,
    private val show: (Int) -> Unit,
    /** For the screen of a plugin: its id, its title and the names of its pages. */
    private val plugin: String? = null,
    private val title: String? = null,
    private val names: List<String>? = null,
) {
    private val palette = AppTheme.palette(activity)
    private val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val drawer = ScrollView(activity).apply {
        setBackgroundColor(palette.surface)
        isFillViewport = true
        isClickable = true
        addView(rows)
    }
    private val layer = FrameLayout(activity).apply { visibility = View.GONE }

    /** Whether the person came here from another tool's list, so that Back follows the screens visited. */
    private var switched = activity.intent?.getBooleanExtra(Tools.EXTRA_SWITCHED, false) == true

    /** The screen's name in the history; null for Settings. */
    private val key: String? get() = plugin?.let { ToolChoices.PLUGIN + it } ?: tool?.key

    val isOpen: Boolean get() = layer.visibility == View.VISIBLE

    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    /** [content] with the side bar over it. */
    fun wrap(content: View): View {
        layer.addView(View(activity).apply {
            setBackgroundColor(0x88000000.toInt())
            setOnClickListener { close() }
        })
        AppTheme.fitSystemBars(drawer)
        layer.addView(drawer, FrameLayout.LayoutParams(dp(260), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
        return FrameLayout(activity).apply {
            addView(content)
            addView(layer)
        }
    }

    fun menuButton(): ImageView =
        Icons.button(activity, Icon.MENU, activity.getString(R.string.main_sidebar), palette.text) { open() }

    fun open() {
        showPages()
        layer.visibility = View.VISIBLE
        Modal.cover(layer, true)
    }

    fun close() {
        if (!isOpen) return
        Modal.cover(layer, false)
        layer.visibility = View.GONE
    }

    private fun row(label: String, chosen: Boolean, tap: () -> Unit) = TextView(activity).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), 0, dp(14), 0)
        setTextColor(palette.text)
        typeface = if (chosen) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        isSelected = chosen
        background = AppTheme.pressable(activity, if (chosen) palette.accentSoft else palette.surface, palette.ripple, 0f)
        setOnClickListener { tap() }
    }

    private fun add(view: View) = rows.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))

    private fun showPages() {
        rows.removeAllViews()
        val header = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        if (!Tools.single(activity)) {
            header.addView(
                Icons.button(activity, Icon.PREVIOUS, activity.getString(R.string.tools_switch), palette.muted) { showTools() },
                LinearLayout.LayoutParams(dp(48), dp(50)),
            )
        }
        header.addView(row(title ?: activity.getString(tool?.let(Tools::label) ?: R.string.main_settings), false) {}.apply { typeface = Typeface.DEFAULT_BOLD })
        add(header)
        (names ?: pages.map { activity.getString(it) }).forEachIndexed { i, name ->
            add(row(name, i == selected()) {
                close()
                show(i)
            })
        }
        rows.addView(View(activity), LinearLayout.LayoutParams(1, 0, 1f))
        // With one tool left, Settings is in the screen's menu instead.
        if ((tool != null || plugin != null) && !Tools.single(activity)) add(row(activity.getString(R.string.main_settings), false) {
            close()
            activity.startActivity(Intent(activity, SettingsActivity::class.java))
        })
    }

    private fun showTools() {
        rows.removeAllViews()
        add(row(activity.getString(R.string.common_back), false) { showPages() })
        val choices = Tools.choices
        val screens = Tools.pluginScreens(activity)
        for (key in choices.shownScreens(screens.keys.toList())) {
            val other = Tool.values().firstOrNull { it.key == key }
            val id = key.removePrefix(ToolChoices.PLUGIN)
            val name = other?.let { activity.getString(Tools.label(it)) } ?: screens[id]?.title ?: continue
            val here = if (other != null) other == tool else id == plugin
            add(row(name, here) {
                close()
                when {
                    here -> Unit
                    other != null -> Tools.go(activity, other)
                    else -> Tools.openPlugin(activity, id)
                }
            })
        }
    }

    /** Call from onResume: notes the screen for Back, and leaves if the tool was removed meanwhile. */
    fun resume() {
        val key = key ?: return
        if (!Tools.available(activity, key)) return activity.finish()
        Tools.history.show(key)
        Tools.used(activity, key)
    }

    fun newIntent(intent: Intent) {
        if (intent.getBooleanExtra(Tools.EXTRA_SWITCHED, false)) switched = true
    }

    /**
     * Back, once the screen has no inner page left to close. [leaving] runs what closes the app or this screen,
     * after asking about anything that would be lost.
     */
    fun back(leaving: (() -> Unit) -> Unit = { it() }) {
        if (isOpen) return close()
        val key = key ?: return leaving { activity.finish() }
        val previous = if (switched) Tools.history.back(Tools.launch) { Tools.available(activity, it) } else null
        when {
            previous != null -> Tools.go(activity, previous)
            switched && key == Tools.launch -> leaving {
                activity.startActivity(
                    Intent(activity, MainActivity::class.java)
                        .putExtra(Tools.EXTRA_EXIT, true)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
            else -> leaving {
                Tools.history.remove(key)
                activity.finish()
            }
        }
    }
}
