package com.whatcode.plugins

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.plugins.ui.PluginScreen
import com.whatcode.plugins.ui.PluginUiView
import com.whatcode.plugins.ui.UiValues
import com.whatcode.tools.SingleToolMenu
import com.whatcode.tools.ToolFrame
import com.whatcode.tools.Tools
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/**
 * A screen of a plugin: drawn by the app from the plugin's description, or a page of its own in a sandboxed web view.
 * The top bar always names the plugin, so its screen cannot pass for one of the app's. It closes when the screen is
 * taken away or the plugin stops.
 *
 * One window holds the screens in the list of tools. Each plugin's is kept as it was left while another one shows.
 */
class PluginScreenActivity : Activity() {

    /** What one plugin's screen holds, kept while another plugin's screen is in front. */
    private class Pane(val plugin: String, private val asked: String) {
        /** The side bar, when this is the plugin's screen in the list of tools. */
        var frame: ToolFrame? = null
        var pages: List<PluginToolPage> = emptyList()
        var pageIndex = 0
        var waiting = false
        val values = UiValues()
        lateinit var view: View
        lateinit var title: TextView
        lateinit var body: FrameLayout
        var scrolled: FrameLayout? = null
        var page: PluginPageView? = null
        var drawn: PluginScreen? = null

        val screenId: String get() = if (frame == null) asked else pages.getOrNull(pageIndex)?.id.orEmpty()
    }

    /** The screens kept, by plugin. */
    private val panes = HashMap<String, Pane>()
    private var current: Pane? = null

    private val runner by lazy { PluginHub.runner(this) }
    private val bridge by lazy { PluginScreenBridge(this, { null }, { null }, { null }) }
    private val handler = Handler(Looper.getMainLooper())
    private val changed: () -> Unit = { handler.post { refresh() } }

    fun shows(plugin: String, screen: String) = current?.let { it.plugin == plugin && it.screenId == screen } == true

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        AppTheme.applyActivityTheme(this)
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        if (!open(savedInstanceState?.getInt(STATE_PAGE) ?: 0)) {
            finish()
            return
        }
        runner.surfaces.listen(changed)
    }

    /** Brings forward the screen the intent asks for, building it when it is not kept. False when there is none. */
    private fun open(startPage: Int = 0): Boolean {
        val plugin = intent.getStringExtra(EXTRA_PLUGIN).orEmpty()
        val tool = intent.getBooleanExtra(EXTRA_TOOL, false)
        val screen = if (tool) Tools.pluginScreens(this)[plugin] ?: return false else null
        var pane = panes[plugin]
        // The plugin may have been updated since its screen was built.
        if (pane != null && screen != null && pane.pages != screen.pages) {
            drop(pane)
            pane = null
        }
        if (pane == null) {
            pane = Pane(plugin, intent.getStringExtra(EXTRA_SCREEN).orEmpty())
            if (screen != null) {
                pane.pages = screen.pages
                pane.pageIndex = startPage.coerceIn(0, screen.pages.lastIndex)
            }
            build(pane, screen?.title)
            panes[plugin] = pane
        } else {
            pane.frame?.newIntent(intent)
        }
        current = pane
        setContentView(pane.view)
        pane.view.requestApplyInsets()
        refresh()
        return true
    }

    /** [toolTitle] is set for a screen in the list of tools. */
    private fun build(pane: Pane, toolTitle: String?) {
        val palette = AppTheme.palette(this)
        pane.title = TextView(this).apply {
            setTextColor(palette.text)
            textSize = 16f
            maxLines = 2
        }
        if (toolTitle != null) {
            pane.frame = ToolFrame(
                this, null, emptyList(), { pane.pageIndex }, { showToolPage(pane, it) },
                plugin = pane.plugin, title = toolTitle, names = pane.pages.map { it.title },
            )
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(4), dp(12), dp(4))
            val first = pane.frame?.menuButton()
                ?: Icons.button(this@PluginScreenActivity, Icon.PREVIOUS, getString(R.string.common_back), palette.text) { finish() }
            addView(first, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(pane.title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (pane.frame != null) {
                addView(SingleToolMenu(this@PluginScreenActivity, palette.text), LinearLayout.LayoutParams(dp(44), dp(48)))
            }
        }
        pane.body = FrameLayout(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            addView(bar)
            addView(pane.body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                view.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        pane.view = pane.frame?.wrap(root) ?: root
    }

    private fun showToolPage(pane: Pane, index: Int) {
        if (index == pane.pageIndex) return
        PluginScreens.closed(pane.plugin, pane.screenId)
        pane.pageIndex = index
        clear(pane)
        refresh()
    }

    private fun clear(pane: Pane) {
        pane.page?.destroy()
        pane.page = null
        pane.scrolled = null
        pane.drawn = null
        pane.waiting = false
        pane.body.removeAllViews()
    }

    /** Lets a kept screen go. */
    private fun drop(pane: Pane) {
        PluginScreens.closed(pane.plugin, pane.screenId)
        pane.page?.let {
            pane.body.removeView(it)
            it.destroy()
        }
        pane.page = null
        panes.remove(pane.plugin)
        if (current === pane) current = null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The list of tools can bring this window forward for another plugin.
        if (!intent.getBooleanExtra(EXTRA_TOOL, false)) return
        setIntent(intent)
        // A screen that a plugin put up over the app has no side bar, and gives way to the one in the list.
        current?.let { if (it.frame == null) drop(it) }
        if (!open()) finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PAGE, current?.pageIndex ?: 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        current?.frame?.back() ?: finish()
    }

    override fun onResume() {
        super.onResume()
        val pane = current
        if (pane?.frame != null) {
            // Any of them may have been removed, switched off or uninstalled while another screen was in front.
            val there = Tools.pluginScreens(this).keys - Tools.choices.screenOff
            panes.values.filter { it !== pane && it.plugin !in there }.forEach(::drop)
            if (pane.plugin !in there) return finish()
            runner.wake(pane.plugin)
            pane.frame?.resume()
        }
        PluginScreens.front(this)
        PluginHub.overlay = bridge
    }

    override fun onPause() {
        PluginScreens.gone(this)
        if (PluginHub.overlay === bridge) PluginHub.overlay = null
        super.onPause()
    }

    override fun onDestroy() {
        runner.surfaces.unlisten(changed)
        bridge.close()
        panes.values.toList().forEach(::drop)
        super.onDestroy()
    }

    private fun refresh() {
        if (isFinishing || isDestroyed) return
        val pane = current ?: return
        val screen = runner.surfaces.screen(pane.plugin, pane.screenId)
        if (screen == null) {
            if (pane.frame == null) return finish()
            // The plugin has not drawn this page yet, or has stopped.
            if (pane.waiting) return
            clear(pane)
            pane.waiting = true
            pane.title.text = "${pane.pages.getOrNull(pane.pageIndex)?.title.orEmpty()}  ·  ${runner.surfaces.pluginName(pane.plugin) ?: pane.plugin}"
            pane.body.addView(TextView(this).apply {
                text = getString(R.string.plg_tool_waiting)
                setTextColor(AppTheme.palette(this@PluginScreenActivity).muted)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            })
            return
        }
        if (pane.waiting) clear(pane)
        if (screen === pane.drawn) return
        val before = pane.drawn
        pane.drawn = screen
        pane.title.text = "${screen.title}  ·  ${runner.surfaces.pluginName(pane.plugin)}"
        val path = screen.page
        if (path != null) {
            if (before?.page == path) return
            showPage(pane, path)
        } else {
            val document = screen.document ?: return
            val box = pane.scrolled ?: FrameLayout(this).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }.also {
                pane.body.removeAllViews()
                pane.body.addView(ScrollView(this).apply { addView(it) })
                pane.scrolled = it
            }
            val screenId = pane.screenId
            PluginUiView(this, AppTheme.palette(this), pane.values) { action, item ->
                runner.action(pane.plugin, "screen", screenId, action, item, pane.values.snapshot())
            }.renderInto(box, document)
        }
    }

    private fun showPage(pane: Pane, path: String) {
        val dir = PluginHub.store(this).get(pane.plugin)?.dir
        if (dir == null) {
            finish()
            return
        }
        pane.page?.destroy()
        pane.scrolled = null
        pane.body.removeAllViews()
        val screenId = pane.screenId
        val view = PluginPageView(
            this, pane.plugin, dir, path,
            onMessage = { runner.pageMessage(pane.plugin, screenId, it) },
            // A page that crashed while another plugin's screen shows is drawn again when it is next asked for.
            onGone = { if (current === pane) finish() else drop(pane) },
        )
        pane.page = view
        pane.body.addView(view)
        PluginScreens.pageOpened(pane.plugin, screenId) { data -> pane.page?.deliver(data) }
    }

    companion object {
        private const val EXTRA_PLUGIN = "plugin"
        private const val EXTRA_SCREEN = "screen"
        private const val EXTRA_TOOL = "tool"
        private const val STATE_PAGE = "page"

        fun toolIntent(context: Context, plugin: String): Intent =
            Intent(context, PluginScreenActivity::class.java).putExtra(EXTRA_PLUGIN, plugin).putExtra(EXTRA_TOOL, true)

        fun intentFor(context: Context, plugin: String, screen: String): Intent =
            Intent(context, PluginScreenActivity::class.java).putExtra(EXTRA_PLUGIN, plugin).putExtra(EXTRA_SCREEN, screen)
    }
}
