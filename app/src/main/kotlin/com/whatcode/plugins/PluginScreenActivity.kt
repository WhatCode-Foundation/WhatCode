package com.whatcode.plugins

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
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
import com.whatcode.tools.ToolFrame
import com.whatcode.tools.Tools
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/**
 * A screen of a plugin: drawn by the app from the plugin's description, or a page of its own in a sandboxed web view.
 * The top bar always names the plugin, so its screen cannot pass for one of the app's. It closes when the screen is
 * taken away or the plugin stops.
 */
class PluginScreenActivity : Activity() {

    private val plugin get() = intent.getStringExtra(EXTRA_PLUGIN).orEmpty()
    private val screenId get() = if (frame == null) intent.getStringExtra(EXTRA_SCREEN).orEmpty() else pages.getOrNull(pageIndex)?.id.orEmpty()

    /** The side bar, when this is the plugin's screen in the list of tools. */
    private var frame: ToolFrame? = null
    private var pages: List<PluginToolPage> = emptyList()
    private var pageIndex = 0
    private var waiting = false

    private val runner by lazy { PluginHub.runner(this) }
    private val bridge by lazy { PluginScreenBridge(this, { null }, { null }, { null }) }
    private val handler = Handler(Looper.getMainLooper())
    private val values = UiValues()
    private val changed: () -> Unit = { handler.post { refresh() } }

    private lateinit var title: TextView
    private lateinit var body: FrameLayout
    private var scrolled: FrameLayout? = null
    private var page: PluginPageView? = null
    private var drawn: PluginScreen? = null

    fun shows(plugin: String, screen: String) = plugin == this.plugin && screen == screenId

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        AppTheme.applyActivityTheme(this)
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        val palette = AppTheme.palette(this)
        title = TextView(this).apply {
            setTextColor(palette.text)
            textSize = 16f
            maxLines = 2
        }
        if (intent.getBooleanExtra(EXTRA_TOOL, false)) {
            val screen = Tools.pluginScreens(this)[plugin]
            if (screen == null) {
                finish()
                return
            }
            pages = screen.pages
            pageIndex = (savedInstanceState?.getInt(STATE_PAGE) ?: 0).coerceIn(0, pages.lastIndex)
            frame = ToolFrame(
                this, null, emptyList(), { pageIndex }, ::showToolPage,
                plugin = plugin, title = screen.title, names = pages.map { it.title },
            )
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(4), dp(12), dp(4))
            val first = frame?.menuButton()
                ?: Icons.button(this@PluginScreenActivity, Icon.PREVIOUS, getString(R.string.common_back), palette.text) { finish() }
            addView(first, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        body = FrameLayout(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            addView(bar)
            addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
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
        setContentView(frame?.wrap(root) ?: root)
        runner.surfaces.listen(changed)
        refresh()
    }

    private fun showToolPage(index: Int) {
        if (index == pageIndex) return
        PluginScreens.closed(plugin, screenId)
        pageIndex = index
        clear()
        refresh()
    }

    private fun clear() {
        page?.destroy()
        page = null
        scrolled = null
        drawn = null
        waiting = false
        body.removeAllViews()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The list of tools can bring this window forward for another plugin.
        if (intent.getBooleanExtra(EXTRA_TOOL, false) && (frame == null || intent.getStringExtra(EXTRA_PLUGIN) != plugin)) {
            setIntent(intent)
            recreate()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PAGE, pageIndex)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        frame?.back() ?: finish()
    }

    override fun onResume() {
        super.onResume()
        if (frame != null) {
            // It may have been removed, switched off or uninstalled while another screen was in front.
            if (plugin !in Tools.pluginScreens(this) || plugin in Tools.choices.screenOff) return finish()
            runner.wake(plugin)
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
        PluginScreens.closed(plugin, screenId)
        page?.let {
            body.removeView(it)
            it.destroy()
        }
        page = null
        super.onDestroy()
    }

    private fun refresh() {
        if (isFinishing || isDestroyed) return
        val screen = runner.surfaces.screen(plugin, screenId)
        if (screen == null) {
            if (frame == null) return finish()
            // The plugin has not drawn this page yet, or has stopped.
            if (waiting) return
            clear()
            waiting = true
            title.text = "${pages.getOrNull(pageIndex)?.title.orEmpty()}  ·  ${runner.surfaces.pluginName(plugin) ?: plugin}"
            body.addView(TextView(this).apply {
                text = getString(R.string.plg_tool_waiting)
                setTextColor(AppTheme.palette(this@PluginScreenActivity).muted)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            })
            return
        }
        if (waiting) clear()
        if (screen === drawn) return
        val before = drawn
        drawn = screen
        title.text = "${screen.title}  ·  ${runner.surfaces.pluginName(plugin)}"
        val path = screen.page
        if (path != null) {
            if (before?.page == path) return
            showPage(path)
        } else {
            val document = screen.document ?: return
            val box = scrolled ?: FrameLayout(this).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }.also {
                body.removeAllViews()
                body.addView(ScrollView(this).apply { addView(it) })
                scrolled = it
            }
            PluginUiView(this, AppTheme.palette(this), values) { action, item ->
                runner.action(plugin, "screen", screenId, action, item, values.snapshot())
            }.renderInto(box, document)
        }
    }

    private fun showPage(path: String) {
        val dir = PluginHub.store(this).get(plugin)?.dir
        if (dir == null) {
            finish()
            return
        }
        page?.destroy()
        scrolled = null
        body.removeAllViews()
        val view = PluginPageView(this, plugin, dir, path, onMessage = { runner.pageMessage(plugin, screenId, it) }, onGone = { finish() })
        page = view
        body.addView(view)
        PluginScreens.pageOpened(plugin, screenId) { data -> page?.deliver(data) }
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
