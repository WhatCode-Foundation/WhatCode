package com.whatcode.explorer

import com.whatcode.tools.ToolChoices
import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import com.whatcode.tools.RailButton
import com.whatcode.ui.ui
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.accessibility.Modal
import com.whatcode.assistant.agentSettings
import com.whatcode.adaptive.SidebarDock
import com.whatcode.files.Workspace
import com.whatcode.assistant.AgentRun
import com.whatcode.assistant.HelperViews
import com.whatcode.palette.Command
import com.whatcode.plugins.ui.PluginPanel
import com.whatcode.plugins.ui.Surface
import com.whatcode.run.RunController
import com.whatcode.run.Task
import com.whatcode.tasks.TaskController
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.ui.LayoutMotion
import com.whatcode.ui.VectorIcon
import java.io.File

/** What the sidebar needs from the editor screen it sits on. */
/** What the Git panel needs from the screen it is on. */
interface GitHost {
    fun terminalEnabled(): Boolean

    fun explorerAction(action: ExplorerAction)

    /** The opened folder as a path, or null when no folder is open or its place has no path (a cloud drive, say). */
    fun gitFolder(): String?

    /** True when a folder is open in the editor, whether or not it has a path. */
    fun folderOpen(): Boolean

    /**
     * Turns the terminal on and runs what is left of connecting to Termux (install, permission, server), then [done].
     * [restart] starts the server again, to replace one that an older version of the app started.
     */
    fun gitConnect(restart: Boolean, done: () -> Unit)

    /**
     * Opens the file at [path] (as Termux sees it) at [line] (from 1, 0 for where it was left) when it is inside the
     * opened folder; false when it is not.
     */
    fun openPath(path: String, line: Int): Boolean

    /** Git changed, or may have changed, files of the opened folder. */
    fun gitChanged()

    /** Adds a line to the .gitignore in the opened folder, creating it when needed. [done] gets whether it worked. */
    fun appendToGitignore(pattern: String, done: (Boolean) -> Unit)
}

interface SidebarHost : GitHost {
    /** Opens a tool that has a screen of its own. */
    fun showTool(tool: Tool)

    /** Opens a file from the folder, asking first about unsaved changes. */
    fun openFile(uri: Uri)

    /** Opens a file and selects [length] characters at [col] on [line] (both counted from 1 and 0). */
    fun openFileAt(uri: Uri, line: Int, col: Int, length: Int)

    /** True when [file] is open with changes that are not saved. */
    fun hasUnsavedChanges(file: Uri): Boolean

    /** A replace in files, or its undo, wrote [files]: their tabs without unsaved changes are read again. */
    fun filesReplaced(files: List<Uri>)

    /** The file that is open now, if it has an address. */
    fun currentFile(): Uri?

    /** True while the file explorer is showing instead of the editor. */
    fun explorerShowing(): Boolean

    /** Shows the file explorer, keeping the open tabs. */
    fun showExplorer()

    /** Shows the editor, with the tabs as they were. */
    fun showEditor()

    /** True while the terminal's screen is showing. */
    fun terminalShowing(): Boolean


    /** Shows the terminal, setting it up first when that is still to do. */
    fun showTerminal()

    /** True while the Termux files screen is showing. */
    fun termuxFilesShowing(): Boolean

    /** Shows the Termux files screen, setting up Termux and its server first when that is still to do. */
    fun showTermuxFiles()

    /** Opens the Remote files screen: the saved FTP, FTPS, SFTP and SSH connections. */
    fun showRemoteFiles()

    /** Opens the API tester, over whichever screen is showing. */
    fun showApiTester()
    fun showAgent()
    fun agentShowing(): Boolean
    fun showAssistant()
    fun assistantShowing(): Boolean

    /** The Assistant's pages, the one that shows, and how to show another. */
    fun assistantPages(): List<Int>
    fun assistantPage(): Int
    fun showAssistantPage(index: Int)

    /** Lets the person change the agent's model, or with [small] the one for quick jobs. */
    fun pickAgentModel(small: Boolean)

    /** Opens the SQL schema editor. */
    fun showSchemaEditor()

    /** Opens the Plugins screen. Plugins are for the whole app, so it has its own button on the strip. */
    fun showPlugins()


    /** How the explorer shows its list: the layout, hidden files and order the options let the person choose. */
    fun explorerOptions(): ExplorerOptions

    /** True while an update needs attention, so Settings is marked. */
    fun settingsNeedAttention(): Boolean

    /** Opens a bookmarked folder or file, or switches to a storage volume root in the explorer. */
    fun openExplorerPath(path: String)

    /** Shows the inside of the archive [file] in the file explorer. */
    fun browseArchive(file: File)

    /** Asks where to extract [file], on the file explorer. */
    fun extractArchive(file: File)

    /** Returns the current folder path shown in the file explorer. */
    fun currentExplorerPath(): String

    /** Runs the open file; with [change] its command is asked for again. */
    fun runFile(change: Boolean)

    /** What Run does for the open file, and its project's tools; worked out in the background. */
    fun runTools(done: (RunController.Tools) -> Unit)

    /** Runs one of the project's tools once in the terminal. */
    fun runTask(dir: String, task: Task)

    /** The open project's saved tasks. */
    fun tasks(): TaskController

    /** Opens the terminal panel under the editor. */
    fun openTerminalPanel()

    /** Opens a new terminal tab in the open file's folder. */
    fun newTerminalTab()

    /** For the Terminal and Termux files panels. */
    fun sidePanels(): SidePanelHost

}

/** The rows of the options the sidebar shows in the file explorer. New file and New folder are on its + button. */
enum class ExplorerAction { OPEN, OPEN_FOLDER, FIND_FILE, BOOKMARK_CURRENT, TRASH, SETTINGS }

/**
 * The sidebar, opened with the button at the top left. It slides over the editor with a narrow strip of
 * icons on its left edge and one panel beside it: Files (the opened folder as a tree), Search (text in
 * every file of the opened folder), Run and terminal (run the open file, the terminal, the project's tools), Git and
 * Find plugins (a search of the public plugin list).
 * Tapping outside it, or Back, closes it.
 *
 * The strip can also show options that switch the screen (File explorer, Code editor and Terminal),
 * with Plugins under them: in
 * the editor the "<" at the top of the strip brings them in place of Files and Search. On the file explorer's screen the strip
 * shows them from the start, and the panel beside it holds the explorer's options: how the list looks (details,
 * compact or tiles, hidden files), the order it is in, and Open, Open folder, Find file and Settings.
 */
class Sidebar(
    private val activity: Activity,
    private val workspace: Workspace,
    private val host: SidebarHost,
    private val palette: AppTheme.Palette,
) {
    enum class Panel { FILES, SEARCH, RUN, GIT, REGISTRY, EXPLORER, TERMINAL, TERMUX, AGENT, ASSISTANT, PLUGIN }

    /** The screens the strip switches between. */
    private enum class Screen { EXPLORER, EDITOR, TERMINAL, TERMUX, AGENT, ASSISTANT }

    private val colorBg get() = palette.background
    private val colorRail get() = palette.rail
    private val colorRailOn get() = palette.accentSoft
    private val colorKey get() = palette.key
    private val colorText get() = palette.text
    private val colorMuted get() = palette.muted
    private val colorAccent get() = palette.accent
    private val colorHit get() = palette.hit

    private val prefs = activity.getSharedPreferences("sidebar", Context.MODE_PRIVATE)
    private val ui = Handler(Looper.getMainLooper())

    /** The sidebar and the dimmed area around it. It fills the screen and is hidden until opened. */
    val view = FrameLayout(activity)
    /** The sidebar is over the editor (it is never "open" in this sense while it is docked beside it). */
    val isOpen: Boolean get() = shown && !dock.docked

    /** The sidebar is on screen, over the editor or beside it. */
    private val shown: Boolean get() = view.visibility == View.VISIBLE && !closing

    private val scrim = View(activity)
    private val drawer = LinearLayout(activity)

    /** On a wide window the sidebar sits beside the editor; see [SidebarDock]. */
    private val dock = SidebarDock(view, drawer, scrim, prefs)
    private var drawerWidth = 0
    private var closing = false
    private var current = Panel.FILES
    private val railItems = HashMap<Panel, Pair<FrameLayout, ImageView>>()
    private val railButtons = HashMap<RailButton, View>()
    private val railList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val switchTools = LinkedHashMap<Tool, View>()
    private val pluginCells = ArrayList<View>()
    /** Adds a cell for a plugin's screen to the list of tools; set when the strip is built. */
    private var pluginCell: ((String, String) -> View)? = null

    // The panels of plugins: their icons under Git, and one view that shows whichever of them is chosen.
    private val pluginRail = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val pluginRailItems = LinkedHashMap<String, Pair<FrameLayout, ImageView>>()
    private val pluginView by lazy { PluginPanelView(activity, palette) }
    private var pluginPanels: List<Surface<PluginPanel>> = emptyList()
    private var pluginShown: String? = null

    // The icon strip has two faces: the editor's panels, or the two options that switch the screen.
    private val railEditor = LinearLayout(activity)
    private val railSwitch = LinearLayout(activity)
    private val switchItems = HashMap<Screen, Triple<FrameLayout, ImageView, TextView>>()

    /** Goes back to the editor's icons; only the editor's screen has them. */
    private lateinit var switchBack: View

    /** The arrow that opens the tool list; hidden while there is only one tool. */
    private lateinit var switchArrow: View

    /** The editor's panel that was showing, so it comes back after a visit to the explorer. */
    private var editorPanel = Panel.FILES

    private val files = FilesPanel(activity, workspace, host, palette, close = { close() }, isShowing = { current == Panel.FILES })
    /** Files were made or removed from outside the sidebar. */
    fun filesChanged() = files.refresh()

    private val searchPanel = SearchPanel(activity, workspace, host, palette, prefs, close = { close() }, hideKeyboard = { hideKeyboard() })
    private val explorerPanel = ExplorerOptionsPanel(activity, palette, host) { close() }
    private val runPanel = RunPanel(activity, palette, host) { close() }
    private val gitPanel = GitPanel(activity, palette, host) { close() }
    private val registryPanel = RegistryPanel(activity, palette) { close() }

    /** The panel beside the strip on a screen with nothing of its own to offer but Settings: a title and Settings. */
    private fun simplePanel(heading: String) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        fun row(label: String, tap: () -> Unit) = TextView(activity).apply {
            text = context.ui(label)
            setTextColor(palette.text)
            textSize = 15f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            background = AppTheme.pressable(activity, palette.background, palette.ripple, 0f)
            setOnClickListener {
                close()
                tap()
            }
        }
        val title = TextView(activity).apply {
            text = context.ui(heading)
            setTextColor(palette.text)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            setBackgroundColor(palette.surface)
        }
        addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        addView(row(activity.getString(R.string.exp_settings)) { host.explorerAction(ExplorerAction.SETTINGS) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
    }

    /** The panel beside the strip on the terminal's screen. */
    private val terminalPanel = TerminalSidePanel(activity, palette, host.sidePanels(), { close() }) { host.explorerAction(ExplorerAction.SETTINGS) }

    /** The panel beside the strip on the Assistant screen. */
    private val assistantPanel = simplePanel(activity.getString(R.string.personal_title))
    private val assistantRows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    /** The Assistant's pages, above Settings in its panel. */
    private fun showAssistantPages() {
        if (assistantRows.parent == null) assistantPanel.addView(assistantRows, 1)
        assistantRows.removeAllViews()
        host.assistantPages().forEachIndexed { i, name ->
            val chosen = i == host.assistantPage()
            assistantRows.addView(
                TextView(activity).apply {
                    text = activity.getString(name)
                    setTextColor(palette.text)
                    textSize = 15f
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), 0, dp(14), 0)
                    isSelected = chosen
                    background = AppTheme.pressable(activity, if (chosen) palette.accentSoft else palette.background, palette.ripple, 0f)
                    setOnClickListener {
                        close()
                        host.showAssistantPage(i)
                        showAssistantPages()
                    }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)),
            )
        }
    }

    /** The panel beside the strip on the Termux files screen. */
    private val termuxPanel = TermuxSidePanel(activity, palette, host.sidePanels(), { close() }) { host.explorerAction(ExplorerAction.SETTINGS) }
    private val agentModel = panelRow { host.pickAgentModel(false) }
    private val agentSmallModel = panelRow { host.pickAgentModel(true) }
    private val agentHelpers = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val refreshHelpers = object : Runnable {
        override fun run() {
            if (!agentPanel.isShown) return
            HelperViews.list(activity, agentHelpers, palette)
            // Only running helpers change.
            if (AgentRun.working != null) agentHelpers.postDelayed(this, 1_000L)
        }
    }
    private val agentPanel: LinearLayout = simplePanel(activity.getString(R.string.exp_agent)).apply {
        // Under the title, above Settings.
        addView(agentModel, 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        addView(agentSmallModel, 2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        addView(ScrollView(activity).apply { addView(agentHelpers) }, 3, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun panelRow(tap: () -> Unit) = TextView(activity).apply {
        setTextColor(palette.text)
        textSize = 14f
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), 0, dp(14), 0)
        background = AppTheme.pressable(activity, palette.background, palette.ripple, 0f)
        setOnClickListener {
            close()
            tap()
        }
    }

    private fun showAgentModels() {
        val settings = agentSettings(activity)
        agentModel.text = activity.getString(R.string.model_row_main, settings.model.ifEmpty { activity.getString(R.string.agent_no_model) })
        agentSmallModel.text = activity.getString(R.string.model_row_small, settings.smallModel.ifEmpty { activity.getString(R.string.model_pick_same) })
        HelperViews.list(activity, agentHelpers, palette)
        agentHelpers.removeCallbacks(refreshHelpers)
        // After the panel has been shown.
        agentHelpers.postDelayed(refreshHelpers, 500L)
    }

    init {
        view.visibility = View.GONE
        scrim.setBackgroundColor(0x99000000.toInt())
        scrim.setOnClickListener { close() }
        scrim.contentDescription = activity.getString(R.string.exp_close_sidebar)
        view.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        drawer.orientation = LinearLayout.HORIZONTAL
        drawer.setBackgroundColor(colorBg)
        drawer.isClickable = true // taps inside the sidebar must not reach the scrim
        drawer.applySystemBarInsets()
        view.addView(drawer, FrameLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))

        drawer.addView(buildRail(), LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.MATCH_PARENT))
        val panels = FrameLayout(activity)
        panels.addView(files.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panels.addView(searchPanel.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panels.addView(runPanel.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panels.addView(gitPanel.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panels.addView(registryPanel.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panels.addView(pluginView.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panels.addView(explorerPanel.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panels.addView(terminalPanel.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panels.addView(assistantPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panels.addView(agentPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panels.addView(termuxPanel.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        drawer.addView(panels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        showPanel(Panel.FILES)
    }

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun alive(): Boolean = !activity.isFinishing && !activity.isDestroyed

    /** Keeps the content clear of the status bar, the navigation bar and the keyboard. */
    private fun View.applySystemBarInsets() {
        setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(i.left, i.top, 0, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            }
            insets
        }
    }

    // ------------------------------------------------------------------ opening and closing

    fun toggle() {
        if (dock.docked) {
            dock.toggle()
            if (dock.showing) {
                syncScreen()
                renderCurrent()
            }
            return
        }
        if (isOpen) close() else open()
    }

    /**
     * Sets how the sidebar sits for the window as it is now: beside the editor when the window is wide and [allowed]
     * says so, over it otherwise. [onWidth] is told how much room the screens beside a docked sidebar must leave.
     * Call it after the layout is built and each time the window changes size (a foldable opened, a split screen).
     */
    fun applyLayout(allowed: () -> Boolean, onWidth: (Int) -> Unit) {
        dock.allowed = allowed
        dock.onWidth = onWidth
        val switched = dock.update(activity.resources.configuration.screenWidthDp, activity.resources.displayMetrics.density)
        if (!switched) return
        closing = false
        Modal.cover(view, false)
        if (dock.showing) {
            syncScreen()
            renderCurrent()
        }
    }

    private fun renderCurrent() {
        if (current == Panel.FILES) files.render()
        if (current == Panel.RUN) runPanel.render()
        if (current == Panel.GIT) gitPanel.render()
    }

    fun open(panel: Panel? = null) {
        syncScreen()
        showAgentModels()
        if (panel != null && !host.explorerShowing() && !host.terminalShowing() && !host.termuxFilesShowing() && !host.agentShowing() && !host.assistantShowing()) showPanel(panel)
        if (dock.docked) {
            dock.reveal()
            renderCurrent()
            return
        }
        // The size is worked out each time, in case the screen was turned.
        val screen = activity.resources.displayMetrics.widthPixels
        drawerWidth = minOf((screen * 0.8f).toInt(), dp(380)).coerceAtLeast(minOf(screen, dp(280)))
        (drawer.layoutParams as FrameLayout.LayoutParams).width = drawerWidth
        drawer.requestLayout()
        closing = false
        view.visibility = View.VISIBLE
        Modal.cover(view, true)
        drawer.translationX = -drawerWidth.toFloat()
        scrim.alpha = 0f
        drawer.animate().translationX(0f).setDuration(180).start()
        scrim.animate().alpha(1f).setDuration(180).start()
        renderCurrent()
    }

    fun close() {
        // Docked, it stays beside the editor; only its button hides it.
        if (dock.docked || view.visibility != View.VISIBLE || closing) return
        closing = true
        hideKeyboard()
        Modal.cover(view, false)
        drawer.animate().translationX(-drawerWidth.toFloat()).setDuration(160).start()
        scrim.animate().alpha(0f).setDuration(160).withEndAction {
            if (closing) view.visibility = View.GONE
            closing = false
        }.start()
    }

    /** Back inside the sidebar: from a plugin's details to the list. False when there is nowhere to go back to. */
    fun goBack(): Boolean = shown && current == Panel.REGISTRY && registryPanel.goBack()

    private fun hideKeyboard() {
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    /** The palette's commands for replacing in files. */
    fun searchCommands(): List<Command> = buildList {
        add(Command("search.replace", activity.getString(R.string.exp_cmd_replace), needsEditor = true) {
            open(Panel.SEARCH)
            searchPanel.focusReplace()
        })
        if (searchPanel.canUndoReplace()) {
            add(Command("search.undoreplace", activity.getString(R.string.exp_cmd_undo_replace)) { searchPanel.undoReplace() })
        }
    }

    /** Another folder was opened: forget the old tree and the old results. */
    fun onFolderChanged() {
        searchPanel.reset()
        files.reset()
    }

    // ------------------------------------------------------------------ panels of plugins

    private fun key(s: Surface<PluginPanel>) = "${s.plugin.id}/${s.item.id}"

    /** Sets the panels that running plugins have; [onAction] is told what the person does in one. */
    fun setPluginPanels(panels: List<Surface<PluginPanel>>, onAction: (Surface<PluginPanel>, String, String?, Map<String, Any>) -> Unit) {
        pluginView.onAction = onAction
        val before = pluginPanels.map { key(it) to it.item.icon }
        pluginPanels = panels
        if (panels.map { key(it) to it.item.icon } != before) {
            pluginRail.removeAllViews()
            pluginRailItems.clear()
            for (s in panels) {
                val id = key(s)
                val icon = Icon.values().firstOrNull { it.name.equals(s.item.icon, ignoreCase = true) } ?: Icon.PLUGINS
                val img = Icons.button(activity, icon, "${s.item.title} (${s.plugin.name})", colorMuted) {
                    pluginShown = id
                    showPanel(Panel.PLUGIN)
                }
                val bar = View(activity).apply {
                    setBackgroundColor(colorAccent)
                    visibility = View.INVISIBLE
                }
                val cell = FrameLayout(activity)
                cell.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                cell.addView(bar, FrameLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
                cell.tag = bar
                pluginRailItems[id] = cell to img
                pluginRail.addView(cell, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
            }
        }
        val there = panels.any { key(it) == pluginShown }
        if (current == Panel.PLUGIN) showPanel(if (there) Panel.PLUGIN else Panel.FILES)
        else if (editorPanel == Panel.PLUGIN && !there) editorPanel = Panel.FILES
    }

    // ------------------------------------------------------------------ the icon strip

    private fun buildRail(): View {
        val rail = FrameLayout(activity).apply { setBackgroundColor(colorRail) }
        railEditor.orientation = LinearLayout.VERTICAL
        railEditor.setPadding(0, dp(8), 0, dp(8))
        railSwitch.orientation = LinearLayout.VERTICAL
        railSwitch.setPadding(0, dp(8), 0, dp(8))

        // The "<" brings the two options that switch the screen.
        switchArrow = Icons.button(activity, Icon.PREVIOUS, activity.getString(R.string.exp_switch_screens_desc), colorMuted) { setSwitching(true) }
        railEditor.addView(switchArrow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        fun item(panel: Panel, icon: Icon, description: String) {
            val img = Icons.button(activity, icon, description, colorMuted) { showPanel(panel) }
            val bar = View(activity).apply { setBackgroundColor(colorAccent) }
            val cell = FrameLayout(activity)
            cell.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            cell.addView(bar, FrameLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
            cell.tag = bar
            railItems[panel] = cell to img
            railButtons[RailButton.valueOf(panel.name.replace("REGISTRY", "PLUGINS"))] = cell
        }
        item(Panel.FILES, Icon.FILES, activity.getString(R.string.exp_files))
        item(Panel.SEARCH, Icon.FIND, activity.getString(R.string.exp_search_in_files))
        item(Panel.RUN, Icon.TERMINAL, activity.getString(R.string.exp_run_and_terminal))
        item(Panel.GIT, Icon.GIT, activity.getString(R.string.exp_git))
        item(Panel.REGISTRY, Icon.PLUGINS, activity.getString(R.string.exp_find_plugins))
        // Not a panel: it opens the agent's screen on the open project.
        railButtons[RailButton.AGENT] = Icons.button(activity, Icon.COMMANDS, activity.getString(R.string.exp_agent), colorMuted) {
            close()
            host.showAgent()
        }
        // Not a panel either.
        railButtons[RailButton.ASSISTANT] = Icons.button(activity, Icon.SPARK, activity.getString(R.string.personal_title), colorMuted) {
            close()
            host.showAssistant()
        }
        railEditor.addView(railList, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        railEditor.addView(pluginRail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        switchBack = Icons.button(activity, Icon.CLOSE, activity.getString(R.string.exp_back_to_panels), colorMuted) { setSwitching(false) }
        railSwitch.addView(switchBack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        fun option(icon: Icon, description: String, caption: String, tap: () -> Unit): Triple<FrameLayout, ImageView, TextView> {
            val img = ImageView(activity).apply {
                setImageDrawable(VectorIcon(icon, dp(22)))
                setColorFilter(colorMuted)
            }
            val label = TextView(activity).apply {
                text = context.ui(caption)
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(colorMuted)
            }
            val column = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(img, LinearLayout.LayoutParams(dp(22), dp(22)))
                addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(3), 0, 0) })
            }
            val bar = View(activity).apply { setBackgroundColor(colorAccent) }
            val cell = FrameLayout(activity).apply {
                contentDescription = context.ui(description)
                setOnClickListener { tap() }
            }
            cell.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            cell.addView(bar, FrameLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
            cell.tag = bar
            railSwitch.addView(cell, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(68)))
            return Triple(cell, img, label)
        }
        fun screenOption(tool: Tool, screen: Screen, icon: Icon, description: String, caption: String) {
            val item = option(icon, description, caption) { switchScreen(screen) }
            switchItems[screen] = item
            switchTools[tool] = item.first
        }
        pluginCell = { id, name ->
            val item = option(Icon.PLUGINS, name, name) {
                close()
                Tools.openPlugin(activity, id)
            }
            (item.first.tag as View).visibility = View.INVISIBLE
            item.first
        }
        screenOption(Tool.EXPLORER, Screen.EXPLORER, Icon.FOLDER, activity.getString(R.string.exp_file_explorer), activity.getString(R.string.exp_explorer_caption))
        screenOption(Tool.EDITOR, Screen.EDITOR, Icon.CODE, activity.getString(R.string.exp_code_editor), activity.getString(R.string.exp_code_editor_caption))
        screenOption(Tool.TERMINAL, Screen.TERMINAL, Icon.TERMINAL, activity.getString(R.string.exp_terminal), activity.getString(R.string.exp_terminal))
        screenOption(Tool.AGENT, Screen.AGENT, Icon.COMMANDS, activity.getString(R.string.exp_agent), activity.getString(R.string.exp_agent))
        // Not one of the screens the strip switches between: it opens over whichever of them is showing.
        val plugins = option(Icon.PLUGINS, activity.getString(R.string.exp_plugins), activity.getString(R.string.exp_plugins)) {
            close()
            host.showPlugins()
        }
        (plugins.first.tag as View).visibility = View.INVISIBLE
        switchTools[Tool.PLUGINS] = plugins.first
        val api = option(Icon.API, activity.getString(R.string.exp_api_tester), activity.getString(R.string.exp_api_caption)) {
            close()
            host.showApiTester()
        }
        (api.first.tag as View).visibility = View.INVISIBLE
        switchTools[Tool.API] = api.first
        val tables = option(Icon.SCHEMA, activity.getString(R.string.exp_sql_schema_editor), activity.getString(R.string.exp_sql_caption)) {
            close()
            host.showSchemaEditor()
        }
        (tables.first.tag as View).visibility = View.INVISIBLE
        switchTools[Tool.SQL] = tables.first
        for ((tool, icon) in listOf(Tool.GIT to Icon.GIT, Tool.CI to Icon.RUN, Tool.REMOTE to Icon.FOLDER, Tool.DATABASE to Icon.SCHEMA)) {
            val words = activity.getString(Tools.label(tool))
            val item = option(icon, words, words) {
                close()
                host.showTool(tool)
            }
            (item.first.tag as View).visibility = View.INVISIBLE
            switchTools[tool] = item.first
        }
        screenOption(Tool.ASSISTANT, Screen.ASSISTANT, Icon.SPARK, activity.getString(R.string.personal_title), activity.getString(R.string.personal_title))

        // Plugins can add more icons than a short screen holds, so the editor's strip scrolls.
        val editorScroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            addView(railEditor)
        }
        rail.addView(editorScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val switchScroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            addView(railSwitch)
            visibility = View.GONE
        }
        rail.addView(switchScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        for (button in Tools.choices.rail()) {
            railButtons[button]?.let { railList.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))) }
        }
        return rail
    }

    /** Makes the two strips match the tools that are on and the order chosen for them. */
    fun applyTools() {
        val choices = Tools.choices
        val screens = Tools.pluginScreens(activity)
        switchArrow.visibility = if (choices.single(screens.keys.toList())) View.GONE else View.VISIBLE
        railList.removeAllViews()
        for (button in choices.rail()) {
            railButtons[button]?.let { railList.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))) }
        }
        pluginRail.visibility = if (choices.on(Tool.PLUGINS)) View.VISIBLE else View.GONE
        for (cell in switchTools.values) railSwitch.removeView(cell)
        for (cell in pluginCells) railSwitch.removeView(cell)
        pluginCells.clear()
        for (key in choices.shownScreens(screens.keys.toList())) {
            val tool = Tool.values().firstOrNull { it.key == key }
            if (tool != null) {
                val cell = switchTools[tool] ?: continue
                railSwitch.addView(cell, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(68)))
            } else {
                val id = key.removePrefix(ToolChoices.PLUGIN)
                val screen = screens[id] ?: continue
                // The cell adds itself at the end, which is its place in the order.
                pluginCell?.invoke(id, screen.title)?.let(pluginCells::add)
            }
        }
        // A panel whose tool was removed gives way to the files.
        val gone = editorPanel == Panel.GIT && !choices.on(Tool.GIT) ||
            (editorPanel == Panel.REGISTRY || editorPanel == Panel.PLUGIN) && !choices.on(Tool.PLUGINS)
        if (gone) {
            editorPanel = Panel.FILES
            if (current == Panel.GIT || current == Panel.REGISTRY || current == Panel.PLUGIN) showPanel(Panel.FILES)
        }
        setSwitching((railSwitch.parent as View).visibility == View.VISIBLE)
    }

    private fun showing(): Screen = when {
        host.termuxFilesShowing() -> Screen.TERMUX
        host.agentShowing() -> Screen.AGENT
        host.assistantShowing() -> Screen.ASSISTANT
        host.terminalShowing() -> Screen.TERMINAL
        host.explorerShowing() -> Screen.EXPLORER
        else -> Screen.EDITOR
    }

    /** Shows the strip's screen options when [on], or the editor's own icons. */
    private fun setSwitching(on: Boolean) {
        (railEditor.parent as View).visibility = if (on) View.GONE else View.VISIBLE
        (railSwitch.parent as View).visibility = if (on) View.VISIBLE else View.GONE
        val now = showing()
        switchBack.visibility = if (now == Screen.EDITOR) View.VISIBLE else View.GONE
        switchItems[Screen.TERMINAL]?.first?.visibility = if (host.terminalEnabled()) View.VISIBLE else View.GONE
        for ((screen, item) in switchItems) {
            val here = screen == now
            item.first.setBackgroundColor(if (here) colorRailOn else colorRail)
            (item.first.tag as View).visibility = if (here) View.VISIBLE else View.INVISIBLE
            item.second.setColorFilter(if (here) colorText else colorMuted)
            item.third.setTextColor(if (here) colorText else colorMuted)
        }
    }

    /**
     * A screen's option was tapped. The screen that shows does nothing, except that the editor's brings back the
     * editor's own icons.
     */
    private fun switchScreen(screen: Screen) {
        if (screen == showing() && screen != Screen.EDITOR) return
        if (screen != showing()) {
            when (screen) {
                Screen.EXPLORER -> host.showExplorer()
                Screen.EDITOR -> host.showEditor()
                Screen.TERMINAL -> host.showTerminal()
                // It has no option of its own: Storage in the explorer's panel opens it.
                Screen.TERMUX -> Unit
                Screen.AGENT -> host.showAgent()
                Screen.ASSISTANT -> host.showAssistant()
            }
        }
        syncScreen()
    }

    /** Makes the strip and the panel fit the screen that is showing. */
    fun syncScreen() {
        when (showing()) {
            Screen.EXPLORER -> {
                setSwitching(true)
                if (current != Panel.EXPLORER) showPanel(Panel.EXPLORER) else explorerPanel.render()
            }
            Screen.TERMINAL -> {
                setSwitching(true)
                showPanel(Panel.TERMINAL)
            }
            Screen.AGENT -> {
                setSwitching(true)
                showPanel(Panel.AGENT)
            }
            Screen.ASSISTANT -> {
                setSwitching(true)
                showPanel(Panel.ASSISTANT)
            }
            Screen.TERMUX -> {
                setSwitching(true)
                showPanel(Panel.TERMUX)
            }
            Screen.EDITOR -> {
                setSwitching(false)
                if (current == Panel.EXPLORER || current == Panel.TERMINAL || current == Panel.TERMUX || current == Panel.AGENT || current == Panel.ASSISTANT) showPanel(editorPanel)
            }
        }
    }

    private fun showPanel(panel: Panel) {
        current = panel
        if (panel == Panel.FILES || panel == Panel.SEARCH || panel == Panel.RUN || panel == Panel.GIT || panel == Panel.REGISTRY || panel == Panel.PLUGIN) editorPanel = panel
        LayoutMotion.reveal(pluginView.view, panel == Panel.PLUGIN)
        for ((id, item) in pluginRailItems) {
            val on = panel == Panel.PLUGIN && id == pluginShown
            item.first.setBackgroundColor(if (on) colorRailOn else colorRail)
            (item.first.tag as View).visibility = if (on) View.VISIBLE else View.INVISIBLE
            item.second.setColorFilter(if (on) colorText else colorMuted)
        }
        LayoutMotion.reveal(files.view, panel == Panel.FILES)
        LayoutMotion.reveal(searchPanel.view, panel == Panel.SEARCH)
        LayoutMotion.reveal(runPanel.view, panel == Panel.RUN)
        LayoutMotion.reveal(gitPanel.view, panel == Panel.GIT)
        LayoutMotion.reveal(registryPanel.view, panel == Panel.REGISTRY)
        LayoutMotion.reveal(explorerPanel.view, panel == Panel.EXPLORER)
        LayoutMotion.reveal(terminalPanel.view, panel == Panel.TERMINAL)
        LayoutMotion.reveal(termuxPanel.view, panel == Panel.TERMUX)
        LayoutMotion.reveal(agentPanel, panel == Panel.AGENT)
        if (panel == Panel.ASSISTANT) showAssistantPages()
        LayoutMotion.reveal(assistantPanel, panel == Panel.ASSISTANT)
        if (panel == Panel.AGENT) showAgentModels()
        for ((p, item) in railItems) {
            val on = p == panel
            item.first.setBackgroundColor(if (on) colorRailOn else colorRail)
            (item.first.tag as View).visibility = if (on) View.VISIBLE else View.INVISIBLE
            item.second.setColorFilter(if (on) colorText else colorMuted)
        }
        if (panel == Panel.PLUGIN) {
            pluginPanels.firstOrNull { key(it) == pluginShown }?.let { pluginView.show(it) }
        } else if (panel == Panel.EXPLORER) {
            hideKeyboard()
            explorerPanel.render()
        } else if (panel == Panel.TERMINAL || panel == Panel.TERMUX) {
            hideKeyboard()
            if (panel == Panel.TERMINAL) terminalPanel.render() else termuxPanel.render()
        } else if (panel == Panel.RUN) {
            hideKeyboard()
            runPanel.render()
        } else if (panel == Panel.GIT) {
            if (shown) gitPanel.render()
        } else if (panel == Panel.REGISTRY) {
            // Nothing is read until Search is pressed, so there is nothing to draw but the field.
            hideKeyboard()
        } else if (panel == Panel.FILES) {
            hideKeyboard()
            if (shown) files.render()
        } else if (panel == Panel.SEARCH) {
            searchPanel.focusInput()
        } else {
            hideKeyboard()
        }
    }
}
