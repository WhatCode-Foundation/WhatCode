package com.whatcode.tools

import android.app.Activity
import com.whatcode.MainActivity
import com.whatcode.R
import com.whatcode.api.ApiTesterActivity
import com.whatcode.db.SqliteViewerActivity
import com.whatcode.git.GitScreenActivity
import com.whatcode.hosting.PullRequestsActivity
import com.whatcode.remote.RemoteFilesActivity
import com.whatcode.schema.SchemaActivity
import com.whatcode.settings.PluginsActivity
import com.whatcode.ui.Icon

/** What a tool looks like and where it opens. A new [Tool] needs its line here, and only here, for that. */
class ToolInfo(
    val name: Int,
    val icon: Icon,
    /** The short name under the icon in the strip. */
    val caption: Int = name,
    val screen: Class<out Activity> = MainActivity::class.java,
)

val Tool.info: ToolInfo
    get() = when (this) {
        Tool.EDITOR -> ToolInfo(R.string.tool_editor, Icon.CODE, R.string.exp_code_editor_caption)
        Tool.EXPLORER -> ToolInfo(R.string.tool_explorer, Icon.FOLDER, R.string.exp_explorer_caption)
        Tool.TERMINAL -> ToolInfo(R.string.tool_terminal, Icon.TERMINAL, R.string.exp_terminal)
        Tool.TERMUX -> ToolInfo(R.string.tool_termux, Icon.FOLDER)
        Tool.AGENT -> ToolInfo(R.string.tool_agent, Icon.COMMANDS, R.string.exp_agent)
        Tool.ASSISTANT -> ToolInfo(R.string.tool_assistant, Icon.SPARK, R.string.personal_title)
        Tool.PLUGINS -> ToolInfo(R.string.tool_plugins, Icon.PLUGINS, R.string.exp_plugins, PluginsActivity::class.java)
        Tool.API -> ToolInfo(R.string.tool_api, Icon.API, R.string.exp_api_caption, ApiTesterActivity::class.java)
        Tool.SQL -> ToolInfo(R.string.tool_sql, Icon.SCHEMA, R.string.exp_sql_caption, SchemaActivity::class.java)
        Tool.DATABASE -> ToolInfo(R.string.tool_database, Icon.SCHEMA, screen = SqliteViewerActivity::class.java)
        Tool.REMOTE -> ToolInfo(R.string.tool_remote, Icon.FOLDER, screen = RemoteFilesActivity::class.java)
        Tool.GIT -> ToolInfo(R.string.tool_git, Icon.GIT, screen = GitScreenActivity::class.java)
        Tool.CI -> ToolInfo(R.string.tool_ci, Icon.RUN, screen = PullRequestsActivity::class.java)
    }
