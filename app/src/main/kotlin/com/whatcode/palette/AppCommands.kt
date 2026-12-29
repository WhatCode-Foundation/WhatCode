package com.whatcode.palette

import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import android.app.Activity
import android.content.Intent
import com.whatcode.R
import com.whatcode.explorer.ExplorerAction
import com.whatcode.explorer.Sidebar
import com.whatcode.explorer.SidebarHost
import com.whatcode.hosting.PullRequestsActivity
import com.whatcode.run.LanShareActivity

/** The palette's commands for moving round the app: the screens, the sidebar's panels and the settings pages. */
class AppCommands(
    private val activity: Activity,
    private val host: SidebarHost,
    private val openPanel: (Sidebar.Panel) -> Unit,
    private val toggleTerminalPanel: () -> Unit,
    private val toggleSidebar: () -> Unit,
    private val folder: () -> String?,
) {

    fun commands(): List<Command> = screens() + settings()

    private fun screens(): List<Command> = buildList {
        val catView = activity.getString(R.string.pal_category_view)
        add(Command("app.sidebar", activity.getString(R.string.pal_sidebar), needsEditor = true, category = catView, run = toggleSidebar))
        for (panel in Sidebar.Panel.values()) if (panelTool(panel)?.let(Tools::on) != false) panelCommand(panel)?.let { add(it) }
        if (host.terminalEnabled()) {
            add(Command("app.terminalpanel", activity.getString(R.string.pal_terminal_panel), "Ctrl+`", true, catView, toggleTerminalPanel))
            add(Command("app.newterminal", activity.getString(R.string.pal_new_terminal), needsEditor = !host.terminalShowing()) { host.newTerminalTab() })
        }
        if (Tools.on(Tool.REMOTE)) add(Command("app.remote", activity.getString(R.string.pal_remote)) { host.showRemoteFiles() })
        add(Command("app.sharelan", activity.getString(R.string.pal_share_lan)) { LanShareActivity.open(activity) })
        folder()?.takeIf { Tools.on(Tool.CI) }?.let { cwd -> add(Command("app.pulls", activity.getString(R.string.pal_pulls)) { PullRequestsActivity.open(activity, cwd) }) }
        add(Command("app.trash", activity.getString(R.string.pal_trash)) {
            host.showExplorer()
            host.explorerAction(ExplorerAction.TRASH)
        })
        if (host.explorerShowing()) {
            add(Command("app.bookmarkfolder", activity.getString(R.string.pal_bookmark_folder)) { host.explorerAction(ExplorerAction.BOOKMARK_CURRENT) })
        }
    }

    private fun panelTool(panel: Sidebar.Panel): Tool? = when (panel) {
        Sidebar.Panel.EXPLORER -> Tool.EXPLORER
        Sidebar.Panel.GIT -> Tool.GIT
        Sidebar.Panel.REGISTRY -> Tool.PLUGINS
        Sidebar.Panel.TERMINAL -> Tool.TERMINAL
        Sidebar.Panel.TERMUX -> Tool.TERMUX
        Sidebar.Panel.AGENT -> Tool.AGENT
        Sidebar.Panel.ASSISTANT -> Tool.ASSISTANT
        else -> null
    }

    /** Exhaustive, so that a new panel does not compile until it has a command (or is left out on purpose). */
    private fun panelCommand(panel: Sidebar.Panel): Command? {
        val catView = activity.getString(R.string.pal_category_view)
        fun side(title: String) = Command("panel.${panel.name}", title, needsEditor = true, category = catView) { openPanel(panel) }
        return when (panel) {
            Sidebar.Panel.FILES -> side(activity.getString(R.string.pal_panel_files))
            Sidebar.Panel.SEARCH -> side(activity.getString(R.string.pal_panel_search))
            Sidebar.Panel.RUN -> side(activity.getString(R.string.pal_panel_run))
            Sidebar.Panel.GIT -> side(activity.getString(R.string.pal_panel_git))
            Sidebar.Panel.REGISTRY -> side(activity.getString(R.string.pal_panel_registry))
            Sidebar.Panel.EXPLORER -> Command("panel.EXPLORER", activity.getString(R.string.pal_panel_explorer)) { host.showExplorer() }
            Sidebar.Panel.TERMINAL ->
                if (host.terminalEnabled()) Command("panel.TERMINAL", activity.getString(R.string.pal_panel_terminal)) { host.showTerminal() } else null
            Sidebar.Panel.TERMUX -> Command("panel.TERMUX", activity.getString(R.string.pal_panel_termux)) { host.showTermuxFiles() }
            Sidebar.Panel.AGENT -> Command("panel.AGENT", activity.getString(R.string.pal_panel_agent)) { host.showAgent() }
            Sidebar.Panel.ASSISTANT -> Command("panel.ASSISTANT", activity.getString(R.string.personal_title)) { host.showAssistant() }
            // The panels of plugins are chosen by their own icons; they come and go with the plugins.
            Sidebar.Panel.PLUGIN -> null
        }
    }

    private fun settings(): List<Command> = SettingsPages.ALL.filter { Tools.pageShown(it.first) }.map { (page, title) ->
        Command("settings$page", activity.getString(R.string.pal_settings_prefix, title)) {
            activity.startActivity(Intent().setClassName(activity, "com.whatcode$page"))
        }
    }
}
