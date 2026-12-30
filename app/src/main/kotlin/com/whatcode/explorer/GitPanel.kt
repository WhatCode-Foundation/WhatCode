package com.whatcode.explorer

import com.whatcode.ui.Glyph
import com.whatcode.ui.ui
import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.assistant.Assistant
import com.whatcode.assistant.CommitText
import com.whatcode.assistant.Prompts
import com.whatcode.assistant.agentSettings
import com.whatcode.git.GitAccess
import com.whatcode.git.GitActions
import com.whatcode.git.GitChange
import com.whatcode.git.GitCommands
import com.whatcode.git.GitConflictActivity
import com.whatcode.git.GitDiffActivity
import com.whatcode.git.GitFailure
import com.whatcode.git.GitHub
import com.whatcode.git.GitOpState
import com.whatcode.git.GitPlace
import com.whatcode.git.GitPrefs
import com.whatcode.git.GitRepo
import com.whatcode.git.GitResult
import com.whatcode.git.GitRunOptions
import com.whatcode.git.GitScreenActivity
import com.whatcode.git.GitStatus
import com.whatcode.git.GitSync
import com.whatcode.git.GitUi
import com.whatcode.settings.TerminalSettings
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.AppTheme

/**
 * The sidebar's Git panel. It walks the person through what is missing (the connection to Termux, git itself, a
 * repository) and then shows the repository: the branch, fetch, pull and push, the commit box, and the changed files
 * in three lists (conflicts, staged, changes). A tap on a file opens its diff; the other screens (history, branches,
 * stashes, tags, remotes, reflog and settings) are one tap away at the bottom.
 */
internal class GitPanel(
    private val activity: Activity,
    private val palette: AppTheme.Palette,
    private val host: GitHost,
    private val close: () -> Unit,
) {
    val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, dp(24))
    }
    private val prefs = activity.getSharedPreferences(GitPrefs.FILE, Context.MODE_PRIVATE)

    /** Counts the renders, so that a slow answer for an older render is dropped. */
    private var serial = 0

    /** The folder whose repository is on screen, or null while one of the cards before it is. */
    private var shown: String? = null

    /** Where the opened folder stands in the repository that shows. */
    private var place: GitPlace? = null

    // What the person typed or chose in the commit box survives a redraw.
    private var message = ""
    private var amend = false
    private var signoff = false

    private val installLog = StringBuilder()

    init {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(14), 0, dp(4), 0)
        }
        bar.addView(
            TextView(activity).apply {
                text = activity.getString(R.string.exp_git)
                setTextColor(palette.text)
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
        )
        bar.addView(
            TextView(activity).apply {
                text = Glyph.of("\u21BB")
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(palette.text)
                contentDescription = activity.getString(R.string.exp_refresh)
                background = AppTheme.pressable(activity, palette.surface, palette.ripple, 12f)
                setOnClickListener { render() }
            },
            LinearLayout.LayoutParams(dp(44), dp(44)),
        )
        view.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        view.addView(ScrollView(activity).apply { addView(content) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun dp(v: Int): Int = GitUi.dp(activity, v)

    private fun alive(): Boolean = !activity.isFinishing && !activity.isDestroyed

    // ------------------------------------------------------------------ small pieces

    private fun section(title: String, vararg actions: Pair<String, () -> Unit>) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(6), dp(2))
        }
        row.addView(
            TextView(activity).apply {
                text = context.ui(title)
                setTextColor(palette.accent)
                textSize = 11f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                letterSpacing = 0.08f
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        for ((label, tap) in actions) {
            row.addView(
                TextView(activity).apply {
                    text = context.ui(label)
                    setTextColor(palette.accent)
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    background = AppTheme.pressable(activity, palette.background, palette.ripple, 10f)
                    setOnClickListener { tap() }
                },
            )
        }
        content.addView(row)
    }

    private fun noteView(text: String, color: Int = palette.muted) = TextView(activity).apply {
        this.text = context.ui(text)
        setTextColor(color)
        textSize = 12.5f
        setPadding(dp(14), dp(6), dp(14), dp(6))
    }

    private fun note(text: String, color: Int = palette.muted) {
        content.addView(noteView(text, color))
    }

    private fun button(label: String, primary: Boolean = false, tap: () -> Unit) {
        content.addView(
            GitUi.smallButton(activity, palette, label, primary, tap),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(14), dp(6), dp(14), dp(2))
            },
        )
    }

    private fun row(title: String, subtitle: String?, tap: () -> Unit) {
        content.addView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = AppTheme.pressable(activity, palette.background, palette.ripple, 0f)
                addView(TextView(activity).apply {
                    text = context.ui(title)
                    setTextColor(palette.text)
                    textSize = 15f
                })
                if (subtitle != null) {
                    addView(TextView(activity).apply {
                        text = context.ui(subtitle)
                        setTextColor(palette.muted)
                        textSize = 12f
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    })
                }
                setOnClickListener { tap() }
            },
        )
    }

    // ------------------------------------------------------------------ the steps before a repository

    fun render() {
        val mine = ++serial
        val path = host.gitFolder()
        if (path == null) {
            clear()
            if (host.folderOpen()) {
                note(activity.getString(R.string.exp_git_unreachable))
                button(activity.getString(R.string.exp_git_open_another)) { close(); host.explorerAction(ExplorerAction.OPEN_FOLDER) }
            } else {
                note(activity.getString(R.string.exp_git_no_folder))
                button(activity.getString(R.string.exp_git_open_a_folder)) { close(); host.explorerAction(ExplorerAction.OPEN_FOLDER) }
            }
            return
        }
        // Git runs in the app for every folder it can open itself; only the others need the server in Termux.
        if (GitHub.client.needsServer(path)) {
            if (GitAccess.inTermux(path) && TerminalHub.settings.backend == TerminalSettings.Backend.BUILTIN) {
                termuxBackendCard(path)
                return
            }
            if (!host.terminalEnabled() || TerminalHub.currentEndpoint() == null) {
                connectCard(
                    activity.getString(
                        if (GitAccess.inTermux(path)) R.string.exp_git_connect_termux_storage
                        else R.string.exp_git_connect_all_files
                    ),
                )
                return
            }
        }
        // A repository that is already on screen stays while it is read again, so the list keeps its place.
        if (shown != path) {
            clear()
            note(activity.getString(R.string.exp_git_looking))
        }
        GitHub.probe(path) { r ->
            if (mine != serial || !alive()) return@probe
            when (r) {
                is GitResult.Failed -> failure(r.failure)
                is GitResult.Ok -> {
                    if (!r.value.installed) installCard(r.value.canInstall) else checkRepo(path, mine)
                }
            }
        }
    }

    private fun clear() {
        shown = null
        content.removeAllViews()
    }

    private fun failure(f: GitFailure) {
        clear()
        when (f.code) {
            "offline" -> connectCard(f.words())
            "old" -> updateCard(f.words())
            else -> {
                note(f.words(), palette.text)
                button(activity.getString(R.string.exp_git_try_again)) { render() }
            }
        }
    }

    private fun connectCard(why: String) {
        clear()
        note(why)
        button(activity.getString(R.string.exp_git_connect_termux), primary = true) {
            host.gitConnect(restart = false) { if (alive()) render() }
        }
    }

    /** A folder in Termux's storage, while the terminal uses the built-in Alpine, which cannot open it. */
    private fun termuxBackendCard(path: String) {
        clear()
        note(activity.getString(R.string.exp_git_in_termux), palette.text)
        note(path)
        note(activity.getString(R.string.exp_git_in_termux_body))
        button(activity.getString(R.string.exp_git_use_termux), primary = true) {
            TerminalHub.switchBackend(TerminalSettings.Backend.TERMUX) {
                host.gitConnect(restart = false) { if (alive()) render() }
            }
        }
        button(activity.getString(R.string.exp_git_open_another)) { close(); host.explorerAction(ExplorerAction.OPEN_FOLDER) }
    }

    /** A server that was started by an older app keeps running while terminals are open in it. */
    private fun updateCard(why: String) {
        clear()
        note(why)
        button(activity.getString(R.string.exp_git_update_server), primary = true) {
            GitUi.confirm(
                activity,
                activity.getString(R.string.exp_git_update_server_title),
                activity.getString(R.string.exp_git_update_server_msg),
                activity.getString(R.string.exp_git_update),
            ) {
                host.gitConnect(restart = true) { if (alive()) render() }
            }
        }
    }

    private fun installCard(canInstall: Boolean) {
        clear()
        content.removeAllViews()
        note(activity.getString(R.string.exp_git_not_installed), palette.text)
        if (!canInstall) {
            note(activity.getString(R.string.exp_git_no_pkg))
            button(activity.getString(R.string.exp_git_check_again)) { render() }
            return
        }
        note(activity.getString(R.string.exp_git_install_desc))
        val log = TextView(activity).apply {
            setTextColor(palette.muted)
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setPadding(dp(14), dp(6), dp(14), dp(6))
            visibility = View.GONE
        }
        var running = false
        fun install(ssh: Boolean) {
            if (running) return
            running = true
            installLog.clear()
            log.visibility = View.VISIBLE
            log.text = activity.getString(R.string.exp_git_starting)
            GitHub.install(
                ssh = ssh,
                onLog = { t ->
                    installLog.append(t.replace("\r", "\n"))
                    log.text = installLog.toString().split('\n').filter { it.isNotBlank() }.takeLast(14).joinToString("\n")
                },
                done = { r ->
                    running = false
                    if (!alive()) return@install
                    when (r) {
                        is GitResult.Ok -> render()
                        is GitResult.Failed -> {
                            log.text = log.text.toString() + "\n\n" + r.failure.words()
                            GitUi.showMessage(activity, activity.getString(R.string.exp_git_install_failed), installLog.toString().ifBlank { r.failure.words() })
                        }
                    }
                },
            )
        }
        button(activity.getString(R.string.exp_git_install), primary = true) { install(ssh = false) }
        button(activity.getString(R.string.exp_git_install_ssh)) { install(ssh = true) }
        note(activity.getString(R.string.exp_git_ssh_note))
        content.addView(log)
    }

    private fun checkRepo(path: String, mine: Int) {
        val r = GitRepo(path)
        r.state { st ->
            if (mine != serial || !alive()) return@state
            when (st) {
                is GitResult.Failed -> {
                    clear()
                    if (st.failure.code == "nocwd" || st.failure.code == "denied") storageHelp(path) else failure(st.failure)
                }
                is GitResult.Ok -> if (!st.value.repo) noRepo(r) else findTop(r, st.value, mine)
            }
        }
    }

    /** git names files from the top of the repository, which may be above the opened folder: everything runs there. */
    private fun findTop(r: GitRepo, op: GitOpState, mine: Int) {
        r.exec(GitCommands.place()) { res ->
            if (mine != serial || !alive()) return@exec
            val out = (res as? GitResult.Ok)?.value
            val found = GitPlace.of(r.cwd, if (out != null && out.ok) out.out else "")
            place = found
            loadRepo(GitRepo(found.top), op, mine)
        }
    }

    private fun storageHelp(path: String) {
        note(activity.getString(R.string.exp_git_termux_denied), palette.text)
        note(path)
        note(activity.getString(R.string.exp_git_termux_denied_body))
        button(activity.getString(R.string.exp_git_copy_command)) { GitUi.copy(activity, "command", "termux-setup-storage") }
        button(activity.getString(R.string.exp_git_try_again), primary = true) { render() }
    }

    private fun noRepo(r: GitRepo) {
        clear()
        val actions = GitActions(activity, r) { changed() }
        note(activity.getString(R.string.exp_git_no_repo), palette.text)
        button(activity.getString(R.string.exp_git_create_repo), primary = true) {
            GitUi.ask(
                activity,
                activity.getString(R.string.exp_git_new_repo),
                listOf(Triple(activity.getString(R.string.exp_git_branch_name), "main", false)),
                activity.getString(R.string.common_create),
            ) { v ->
                val name = v[0].trim().ifEmpty { "main" }
                if (!GitCommands.validRefName(name)) return@ask GitUi.toast(activity, activity.getString(R.string.exp_git_invalid_branch))
                actions.run(activity.getString(R.string.exp_git_create_repo_op), GitCommands.init(name))
            }
        }
        button(activity.getString(R.string.exp_git_clone_into)) {
            GitUi.ask(
                activity,
                activity.getString(R.string.exp_git_clone),
                listOf(Triple(activity.getString(R.string.exp_git_clone_hint), "", false)),
                activity.getString(R.string.exp_git_clone),
                message = activity.getString(R.string.exp_git_clone_empty_msg),
            ) { v ->
                val url = v[0].trim()
                if (url.isEmpty()) return@ask
                actions.network(activity.getString(R.string.exp_git_cloning), GitCommands.clone(url, "."))
            }
        }
    }

    /** Something git did worked, or may have: the files on screen and this panel are looked at again. */
    private fun changed() {
        if (!alive()) return
        host.gitChanged()
        render()
    }

    // ------------------------------------------------------------------ the repository

    private fun loadRepo(r: GitRepo, op: GitOpState, mine: Int) {
        r.remotes { }
        r.status { s ->
            if (mine != serial || !alive()) return@status
            clear()
            when (s) {
                is GitResult.Failed -> {
                    note(s.failure.words(), palette.text)
                    button(activity.getString(R.string.exp_git_try_again)) { render() }
                }
                is GitResult.Ok -> {
                    shown = host.gitFolder()
                    showRepo(r, s.value, op)
                }
            }
        }
    }

    private fun showRepo(r: GitRepo, s: GitStatus, op: GitOpState) {
        val actions = GitActions(activity, r) { changed() }

        branchBar(r, s, actions)
        historyButton(r)

        // A merge, rebase, cherry-pick or revert that is not finished.
        val label = op.label()
        if (label != null) {
            val name = when {
                op.rebasing -> "rebase"
                op.merging -> "merge"
                op.cherryPicking -> "cherry-pick"
                op.reverting -> "revert"
                else -> null
            }
            note(if (s.conflicts.isNotEmpty()) activity.getString(R.string.exp_git_op_conflicts, label) else "$label.", GitUi.MODIFIED)
            if (name != null) {
                val bar = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(14), dp(2), dp(14), dp(4))
                }
                bar.addView(GitUi.smallButton(activity, palette, activity.getString(R.string.common_continue), true) {
                    actions.run(activity.getString(R.string.common_continue), GitCommands.operation(name, "continue"), mayConflict = true)
                })
                bar.addView(GitUi.smallButton(activity, palette, activity.getString(R.string.exp_git_abort)) {
                    GitUi.confirm(
                        activity,
                        activity.getString(R.string.exp_git_abort_title, name),
                        activity.getString(R.string.exp_git_abort_msg, name),
                        activity.getString(R.string.exp_git_abort),
                        danger = true,
                    ) {
                        actions.run(activity.getString(R.string.exp_git_abort), GitCommands.operation(name, "abort"))
                    }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
                if (name == "rebase" || name == "cherry-pick") {
                    bar.addView(GitUi.smallButton(activity, palette, activity.getString(R.string.exp_git_skip)) {
                        actions.run(activity.getString(R.string.exp_git_skip), GitCommands.operation(name, "skip"), mayConflict = true)
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
                }
                content.addView(bar)
            }
        }

        commitBox(r, s, actions)

        if (s.conflicts.isNotEmpty()) {
            section(activity.getString(R.string.exp_git_conflicts_section, s.conflicts.size))
            for (c in s.conflicts) fileRow(r, actions, c, kind = Kind.CONFLICT)
        }
        val staged = s.staged
        if (staged.isNotEmpty()) {
            section(
                activity.getString(R.string.exp_git_staged_section, staged.size),
                activity.getString(R.string.exp_git_unstage_all) to { actions.run(activity.getString(R.string.exp_git_unstage), GitCommands.unstageAll()) },
            )
            for (c in staged) fileRow(r, actions, c, kind = Kind.STAGED)
        }
        val work = s.unstaged
        if (work.isNotEmpty()) {
            section(
                activity.getString(R.string.exp_git_changes_section, work.size),
                activity.getString(R.string.exp_git_stash) to { stash(actions) },
                activity.getString(R.string.exp_git_stage_all) to { actions.run(activity.getString(R.string.exp_git_stage), GitCommands.stageAll()) },
            )
            for (c in work) fileRow(r, actions, c, kind = Kind.WORK)
        }
        if (s.clean) note(activity.getString(R.string.exp_git_clean))

        row(activity.getString(R.string.exp_git_history_branches), activity.getString(R.string.exp_git_history_branches_sub)) {
            close()
            GitScreenActivity.open(activity, r.cwd, GitScreenActivity.Tab.HISTORY)
        }
    }

    /** Kept at the top, so that a long list of changes never pushes the way to the graph off the screen. */
    private fun historyButton(r: GitRepo) {
        content.addView(
            GitUi.smallButton(activity, palette, activity.getString(R.string.exp_git_history_graph), false) {
                close()
                GitScreenActivity.open(activity, r.cwd, GitScreenActivity.Tab.HISTORY)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(14), dp(4), dp(14), dp(4))
            },
        )
    }

    // ------------------------------------------------------------------ fetch, pull, push

    private fun branchBar(r: GitRepo, s: GitStatus, actions: GitActions) {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(6), 0)
        }
        bar.addView(
            TextView(activity).apply {
                text = s.title() + "  \u25BE"
                setTextColor(palette.text)
                textSize = 16f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(48)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(dp(6), 0, dp(6), 0)
                contentDescription = activity.getString(R.string.exp_git_branch_desc, s.title())
                background = AppTheme.pressable(activity, palette.background, palette.ripple, 10f)
                setOnClickListener { branchMenu(r, s, actions) }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val sync = GitSync.of(s.upstream, s.ahead, s.behind)
        if (!s.detached) {
            bar.addView(
                GitUi.smallButton(activity, palette, sync.label, sync.kind != GitSync.Kind.FETCH) { sync(r, s, actions, sync.kind) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)),
            )
        }
        bar.addView(
            TextView(activity).apply {
                text = Glyph.of("\u22EE")
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(palette.text)
                contentDescription = activity.getString(R.string.exp_git_more_actions)
                background = AppTheme.pressable(activity, palette.background, palette.ripple, 12f)
                setOnClickListener { moreMenu(r, s, actions) }
            },
            LinearLayout.LayoutParams(dp(44), dp(48)),
        )
        content.addView(bar)
        if (!s.detached) note(s.upstream?.let { activity.getString(R.string.exp_git_follows, it) } ?: activity.getString(R.string.exp_git_no_remote))
    }

    private fun sync(r: GitRepo, s: GitStatus, actions: GitActions, kind: GitSync.Kind) {
        when (kind) {
            GitSync.Kind.PUBLISH, GitSync.Kind.PUSH -> push(r, s, actions, force = false)
            GitSync.Kind.FETCH -> actions.network(activity.getString(R.string.exp_git_fetching), GitCommands.fetch())
            GitSync.Kind.PULL -> pull(actions, pullMode())
            GitSync.Kind.BOTH -> actions.network(activity.getString(R.string.exp_git_pulling), GitCommands.pull(pullMode())) { push(r, s, actions, force = false) }
        }
    }

    private fun moreMenu(r: GitRepo, s: GitStatus, actions: GitActions) {
        val items = listOf<Pair<String, () -> Unit>>(
            activity.getString(R.string.exp_git_fetch) to { actions.network(activity.getString(R.string.exp_git_fetching), GitCommands.fetch()) },
            activity.getString(R.string.exp_git_pull_ellipsis) to { pickPullMode(actions) },
            activity.getString(R.string.exp_git_push_ellipsis) to { pushMenu(r, s, actions) },
            activity.getString(R.string.exp_git_stash_changes_ellipsis) to { stash(actions) },
            activity.getString(R.string.exp_git_undo_last_commit) to { actions.undoLastCommit() },
            activity.getString(R.string.exp_git_settings) to {
                close()
                GitScreenActivity.open(activity, r.cwd, GitScreenActivity.Tab.SETTINGS)
            },
        )
        GitUi.choose(activity, null, items.map { it.first }) { i -> items[i].second() }
    }

    private fun pullMode(): String = prefs.getString(GitPrefs.PULL_MODE, GitPrefs.DEFAULT_PULL_MODE) ?: GitPrefs.DEFAULT_PULL_MODE

    private fun pull(actions: GitActions, mode: String) = actions.network(activity.getString(R.string.exp_git_pulling), GitCommands.pull(mode))

    private fun pickPullMode(actions: GitActions) {
        val modes = GitPrefs.PULL_CHOICES
        GitUi.choose(activity, activity.getString(R.string.exp_git_pull_with), modes.map { it.second }) { i ->
            prefs.edit().putString(GitPrefs.PULL_MODE, modes[i].first).apply()
            pull(actions, modes[i].first)
        }
    }

    private fun pushMenu(r: GitRepo, s: GitStatus, actions: GitActions) {
        GitUi.choose(
            activity,
            activity.getString(R.string.exp_git_push),
            listOf(
                activity.getString(R.string.exp_git_push),
                activity.getString(R.string.exp_git_push_tags),
                activity.getString(R.string.exp_git_force_push_option),
            ),
        ) { i ->
            when (i) {
                0 -> push(r, s, actions, force = false)
                1 -> actions.network(activity.getString(R.string.exp_git_pushing_tags), GitCommands.push(tags = true))
                else -> GitUi.confirm(
                    activity,
                    activity.getString(R.string.exp_git_force_push_title),
                    activity.getString(R.string.exp_git_force_push_msg),
                    activity.getString(R.string.exp_git_force_push),
                    danger = true,
                ) { push(r, s, actions, force = true) }
            }
        }
    }

    private fun push(r: GitRepo, s: GitStatus, actions: GitActions, force: Boolean) {
        val branch = s.branch ?: return GitUi.toast(activity, activity.getString(R.string.exp_git_detached))
        if (s.upstream != null) {
            actions.network(activity.getString(R.string.exp_git_pushing), GitCommands.push(force = force))
            return
        }
        // No upstream yet: push the branch and make it follow the remote one.
        r.remotes { res ->
            if (!alive()) return@remotes
            val remotes = (res as? GitResult.Ok)?.value.orEmpty()
            when {
                remotes.isEmpty() -> GitUi.ask(
                    activity,
                    activity.getString(R.string.exp_git_add_remote_title),
                    listOf(Triple(activity.getString(R.string.exp_git_add_remote_hint), "", false)),
                    activity.getString(R.string.exp_git_add_and_push),
                ) { v ->
                    val url = v[0].trim()
                    if (url.isEmpty()) return@ask
                    actions.runAll(activity.getString(R.string.exp_git_add_remote_op), listOf(GitCommands.addRemote("origin", url))) {
                        actions.network(activity.getString(R.string.exp_git_pushing), GitCommands.push("origin", branch, setUpstream = true, force = force))
                    }
                }
                remotes.size == 1 -> actions.network(activity.getString(R.string.exp_git_pushing), GitCommands.push(remotes[0].name, branch, setUpstream = true, force = force))
                else -> GitUi.choose(activity, activity.getString(R.string.exp_git_push_to), remotes.map { it.name }) { i ->
                    actions.network(activity.getString(R.string.exp_git_pushing), GitCommands.push(remotes[i].name, branch, setUpstream = true, force = force))
                }
            }
        }
    }

    // ------------------------------------------------------------------ branches

    private fun branchMenu(r: GitRepo, s: GitStatus, actions: GitActions) {
        r.branches { res ->
            if (!alive()) return@branches
            val list = (res as? GitResult.Ok)?.value.orEmpty()
            val labels = arrayListOf(activity.getString(R.string.exp_git_new_branch))
            for (b in list) {
                labels.add((if (b.current) "\u2713  " else "    ") + b.name + (if (b.ahead > 0) "  \u2191${b.ahead}" else "") + (if (b.behind > 0) "  \u2193${b.behind}" else ""))
            }
            GitUi.choose(activity, activity.getString(R.string.exp_git_branches), labels) { i ->
                if (i == 0) actions.newBranch() else actions.branchMenu(list[i - 1], s.title())
            }
        }
    }

    // ------------------------------------------------------------------ committing

    private fun commitBox(r: GitRepo, s: GitStatus, actions: GitActions) {
        val edit = EditText(activity).apply {
            hint = activity.getString(if (amend) R.string.exp_git_commit_hint_amend else R.string.exp_git_commit_hint)
            setText(message)
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            textSize = 14f
            minLines = 2
            maxLines = 6
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = AppTheme.rounded(activity, palette.surface, 10f, palette.outline)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) {
                    message = e?.toString().orEmpty()
                }
            })
        }
        content.addView(edit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(14), dp(8), dp(14), dp(4))
        })

        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(2), dp(14), dp(4))
        }
        if (agentSettings(activity).enabled) {
            bar.addView(GitUi.smallButton(activity, palette, activity.getString(R.string.exp_git_write_message), false) { writeMessage(r) })
        }
        bar.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        val count = s.staged.size
        val label = when {
            amend -> activity.getString(R.string.exp_git_amend)
            count > 0 -> activity.resources.getQuantityString(R.plurals.exp_git_commit_count, count, count)
            else -> activity.getString(R.string.exp_git_commit)
        }
        bar.addView(GitUi.smallButton(activity, palette, label, true) { doCommit(s, actions) })
        bar.addView(
            GitUi.smallButton(activity, palette, "\u25BE", false) { commitOptions(r, actions) }.apply {
                contentDescription = activity.getString(R.string.exp_git_commit_options)
            },
            LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(4) },
        )
        content.addView(bar)
        if (amend || signoff) {
            note(
                listOfNotNull(
                    activity.getString(R.string.exp_git_amending_badge).takeIf { amend },
                    activity.getString(R.string.exp_git_signoff_badge).takeIf { signoff },
                ).joinToString(" \u00B7 "),
                GitUi.MODIFIED,
            )
        }
    }

    private fun commitOptions(r: GitRepo, actions: GitActions) {
        val labels = listOf(
            activity.getString(if (amend) R.string.exp_git_stop_amending else R.string.exp_git_amend_last),
            activity.getString(if (signoff) R.string.exp_git_signoff_off else R.string.exp_git_signoff_add),
            activity.getString(R.string.exp_git_undo_last_commit),
        )
        GitUi.choose(activity, activity.getString(R.string.exp_git_commit_options), labels) { i ->
            if (i == 2) {
                actions.undoLastCommit()
                return@choose
            }
            if (i == 1) {
                signoff = !signoff
                render()
                return@choose
            }
            amend = !amend
            if (amend && message.isBlank()) {
                r.exec(GitCommands.lastMessage()) { res ->
                    if (res is GitResult.Ok) message = res.value.out.trim()
                    if (alive()) render()
                }
            } else {
                render()
            }
        }
    }

    /** Asks the assistant for a message for the staged changes, after showing what would be sent. */
    private fun writeMessage(r: GitRepo) {
        r.query(
            GitCommands.diff(null, true), options = GitRunOptions(maxBytes = GitRepo.DIFF_BYTES), okExits = setOf(0, 1), parse = { it },
        ) { res ->
            if (!alive()) return@query
            when (res) {
                is GitResult.Failed -> GitUi.toast(activity, res.failure.words())
                is GitResult.Ok -> {
                    val prepared = Prompts.commit(res.value, agentSettings(activity).maxChars)
                    if (prepared == null) {
                        GitUi.toast(activity, activity.getString(R.string.exp_git_nothing_staged))
                    } else {
                        Assistant.ask(prepared) { text ->
                            message = CommitText.clean(text)
                            if (alive()) render()
                        }
                    }
                }
            }
        }
    }

    private fun doCommit(s: GitStatus, actions: GitActions) {
        val text = message.trim()
        fun done() {
            message = ""
            amend = false
        }
        if (amend) {
            if (text.isEmpty()) {
                actions.run(activity.getString(R.string.exp_git_amend), GitCommands.amendKeepMessage(), then = ::done)
            } else {
                actions.commit(text, amend = true, signoff = signoff, all = false, then = ::done)
            }
            return
        }
        if (text.isEmpty()) return GitUi.toast(activity, activity.getString(R.string.exp_git_write_msg_first))
        if (s.conflicts.isNotEmpty()) return GitUi.toast(activity, activity.getString(R.string.exp_git_settle_conflicts_first))
        if (s.staged.isEmpty()) {
            val tracked = s.changes.any { it.unstaged }
            if (!tracked) return GitUi.toast(activity, activity.getString(R.string.exp_git_nothing_to_commit))
            GitUi.confirm(
                activity,
                activity.getString(R.string.exp_git_nothing_staged),
                activity.getString(R.string.exp_git_commit_all_msg),
                activity.getString(R.string.exp_git_commit_all),
            ) {
                actions.commit(text, amend = false, signoff = signoff, all = true, then = ::done)
            }
            return
        }
        actions.commit(text, amend = false, signoff = signoff, all = false, then = ::done)
    }

    private fun stash(actions: GitActions) {
        GitUi.ask(
            activity,
            activity.getString(R.string.exp_git_stash_changes),
            listOf(Triple(activity.getString(R.string.exp_git_stash_msg_hint), "", false)),
            activity.getString(R.string.exp_git_stash),
            message = activity.getString(R.string.exp_git_stash_desc),
        ) { v -> actions.run(activity.getString(R.string.exp_git_stash), GitCommands.stashPush(v[0].trim(), untracked = true)) }
    }

    // ------------------------------------------------------------------ file rows

    private enum class Kind { CONFLICT, STAGED, WORK }

    private fun fileRow(r: GitRepo, actions: GitActions, c: GitChange, kind: Kind) {
        val letter = when (kind) {
            Kind.STAGED -> c.stagedLetter
            else -> c.workLetter
        }
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(14), dp(4), dp(4), dp(4))
            background = AppTheme.pressable(activity, palette.background, palette.ripple, 0f)
        }
        row.addView(
            TextView(activity).apply {
                text = letter.toString()
                setTextColor(GitUi.letterColor(letter))
                textSize = 13f
                setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(dp(22), ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(activity).apply {
            text = c.name
            setTextColor(if (letter == 'D') palette.muted else palette.text)
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            if (letter == 'D') paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
        })
        val sub = buildString {
            if (c.origPath != null && kind == Kind.STAGED) append(c.origPath.substringAfterLast('/')).append(" \u2192 ")
            append(c.folder)
        }
        if (sub.isNotBlank()) {
            col.addView(TextView(activity).apply {
                text = sub
                setTextColor(palette.muted)
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.START
            })
        }
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })

        fun glyph(text: String, description: String, tap: () -> Unit) {
            row.addView(
                TextView(activity).apply {
                    this.text = Glyph.of(context.ui(text))
                    textSize = 20f
                    gravity = Gravity.CENTER
                    setTextColor(palette.accent)
                    contentDescription = context.ui(description)
                    background = AppTheme.pressable(activity, palette.background, palette.ripple, 12f)
                    setOnClickListener { tap() }
                },
                LinearLayout.LayoutParams(dp(40), dp(40)),
            )
        }
        when (kind) {
            Kind.STAGED -> glyph("\u2212", activity.getString(R.string.exp_git_unstage)) { actions.run(activity.getString(R.string.exp_git_unstage), GitCommands.unstage(listOf(c.path))) }
            Kind.WORK -> glyph("+", activity.getString(R.string.exp_git_stage)) { actions.run(activity.getString(R.string.exp_git_stage), GitCommands.stage(listOf(c.path))) }
            Kind.CONFLICT -> glyph("\u2713", activity.getString(R.string.exp_git_mark_resolved)) { actions.run(activity.getString(R.string.exp_git_stage), GitCommands.stage(listOf(c.path))) }
        }
        row.setOnClickListener {
            close()
            when (kind) {
                Kind.CONFLICT -> GitConflictActivity.open(activity, r.cwd, c.path)
                Kind.STAGED -> GitDiffActivity.open(activity, r.cwd, GitDiffActivity.Kind.STAGED, c.path)
                Kind.WORK -> GitDiffActivity.open(
                    activity, r.cwd, if (c.untracked) GitDiffActivity.Kind.UNTRACKED else GitDiffActivity.Kind.WORK, c.path,
                )
            }
        }
        row.setOnLongClickListener {
            fileMenu(r, actions, c, kind)
            true
        }
        content.addView(row)
    }

    private fun fileMenu(r: GitRepo, actions: GitActions, c: GitChange, kind: Kind) {
        val items = arrayListOf<String>()
        val acts = arrayListOf<() -> Unit>()
        if (c.workLetter != 'D' || kind == Kind.STAGED) {
            items.add(activity.getString(R.string.exp_git_open_file))
            acts.add { close(); openInEditor(r, c.path) }
        }
        when (kind) {
            Kind.CONFLICT -> {
                items.add(activity.getString(R.string.exp_git_resolve_blocks))
                acts.add { close(); GitConflictActivity.open(activity, r.cwd, c.path) }
                items.add(activity.getString(R.string.exp_git_keep_ours))
                acts.add { actions.runAll(activity.getString(R.string.exp_git_take_ours), listOf(GitCommands.takeSide("ours", c.path), GitCommands.stage(listOf(c.path)))) }
                items.add(activity.getString(R.string.exp_git_keep_theirs))
                acts.add { actions.runAll(activity.getString(R.string.exp_git_take_theirs), listOf(GitCommands.takeSide("theirs", c.path), GitCommands.stage(listOf(c.path)))) }
            }
            Kind.STAGED -> {
                items.add(activity.getString(R.string.exp_git_unstage))
                acts.add { actions.run(activity.getString(R.string.exp_git_unstage), GitCommands.unstage(listOf(c.path))) }
            }
            Kind.WORK -> {
                items.add(activity.getString(R.string.exp_git_stage))
                acts.add { actions.run(activity.getString(R.string.exp_git_stage), GitCommands.stage(listOf(c.path))) }
                items.add(activity.getString(if (c.untracked) R.string.exp_git_delete_file else R.string.exp_git_discard_changes))
                acts.add {
                    GitUi.confirm(
                        activity,
                        if (c.untracked) activity.getString(R.string.exp_git_delete_title, c.name) else activity.getString(R.string.exp_git_discard_title, c.name),
                        activity.getString(if (c.untracked) R.string.exp_git_delete_msg else R.string.exp_git_discard_msg),
                        activity.getString(if (c.untracked) R.string.common_delete else R.string.exp_git_discard),
                        danger = true,
                    ) {
                        actions.run(activity.getString(R.string.exp_git_discard), if (c.untracked) GitCommands.removeUntracked(listOf(c.path)) else GitCommands.discard(listOf(c.path)))
                    }
                }
                if (c.untracked) {
                    items.add(activity.getString(R.string.exp_git_add_gitignore))
                    acts.add { ignore(actions, c.path) }
                }
            }
        }
        if (kind != Kind.CONFLICT) {
            items.add(activity.getString(R.string.exp_git_file_history))
            acts.add { close(); GitScreenActivity.open(activity, r.cwd, GitScreenActivity.Tab.HISTORY, path = c.path) }
        }
        items.add(activity.getString(R.string.exp_git_copy_path))
        acts.add { GitUi.copy(activity, "path", c.path) }
        GitUi.choose(activity, c.name, items) { i -> acts[i]() }
    }

    private fun ignore(actions: GitActions, fromTop: String) {
        // The line goes into the .gitignore of the opened folder, so the path is named from there.
        val path = place?.fromFolder(fromTop) ?: return GitUi.toast(activity, activity.getString(R.string.exp_git_outside_folder))
        GitUi.ask(
            activity,
            activity.getString(R.string.exp_git_add_gitignore),
            listOf(Triple(activity.getString(R.string.exp_git_pattern_hint), "/$path", false)),
            activity.getString(R.string.exp_git_add_btn),
            message = activity.getString(R.string.exp_git_gitignore_desc),
        ) { v ->
            val pattern = v[0].trim()
            if (pattern.isEmpty()) return@ask
            host.appendToGitignore(pattern) { ok ->
                if (!alive()) return@appendToGitignore
                if (ok) actions.repo.status { changed() } else GitUi.toast(activity, activity.getString(R.string.exp_git_gitignore_failed))
            }
        }
    }

    private fun openInEditor(r: GitRepo, path: String) {
        if (!host.openPath("${r.cwd}/$path", 0)) GitUi.toast(activity, activity.getString(R.string.exp_git_outside_folder))
    }
}
