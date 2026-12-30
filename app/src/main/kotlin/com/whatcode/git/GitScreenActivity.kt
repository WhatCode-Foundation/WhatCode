package com.whatcode.git

import com.whatcode.ui.Glyph
import com.whatcode.MainActivity
import com.whatcode.explorer.ExplorerAction
import com.whatcode.explorer.GitHost
import com.whatcode.explorer.GitPanel
import com.whatcode.terminal.TerminalHub
import com.whatcode.terminal.TerminalSetup
import com.whatcode.tools.ToolFrame
import java.io.File
import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import com.whatcode.ui.ui
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.ClipData
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.DragEvent
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.hosting.PullRequestsActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.tools.ToolFolders

/**
 * The full screens of git: history (with the graph), branches, stashes, tags, remotes, the reflog, blame and the
 * settings. A strip of tabs switches between them; a commit opens over the tab and Back returns to it.
 */
class GitScreenActivity : Activity(), GitHost {

    enum class Tab(val labelRes: Int) {
        CHANGES(R.string.git_tab_changes), HISTORY(R.string.git_tab_history), BRANCHES(R.string.git_tab_branches), STASHES(R.string.git_tab_stashes),
        TAGS(R.string.git_tab_tags), REMOTES(R.string.git_tab_remotes), REFLOG(R.string.git_tab_reflog),
        SETTINGS(R.string.git_tab_settings), BLAME(R.string.git_tab_blame),
    }

    private lateinit var palette: AppTheme.Palette
    private lateinit var repo: GitRepo
    private lateinit var actions: GitActions
    private lateinit var tab: Tab
    private var path: String? = null
    private var rev: String? = null

    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var body: FrameLayout
    private lateinit var headerBar: LinearLayout

    private var frame: ToolFrame? = null
    private var openedOn = Tab.CHANGES
    private var changes: GitPanel? = null
    private lateinit var setup: TerminalSetup

    /** A commit's page is open over the tab: Back closes it. */
    private var detailOpen = false
    private var generation = 0

    // History filters.
    private var allBranches = true
    private var grep: String? = null
    private var author: String? = null


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Tools.blocks(this, Tool.GIT)) return
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        val cwd = intent.getStringExtra(EXTRA_CWD) ?: ToolFolders.get(this, ToolFolders.GIT).orEmpty()
        setup = TerminalSetup(this)
        repo = GitRepo(cwd)
        actions = GitActions(this, repo) { refresh() }
        tab = runCatching { Tab.valueOf(intent.getStringExtra(EXTRA_TAB) ?: "CHANGES") }.getOrDefault(Tab.CHANGES)
        openedOn = tab
        path = intent.getStringExtra(EXTRA_PATH)
        rev = intent.getStringExtra(EXTRA_REV)
        if (path != null || rev != null) allBranches = false

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        root.addView(topBar(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        headerBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.background)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        root.addView(headerBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body = FrameLayout(this)
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        AppTheme.fitSystemBars(root)
        setContentView(frame?.wrap(root) ?: root)
        if (repo.cwd.isEmpty()) show() else repo.remotes { show() }
    }

    private fun dp(v: Int) = GitUi.dp(this, v)

    private fun alive() = !isFinishing && !isDestroyed

    private fun topBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val pages = listOf(Tab.CHANGES, Tab.HISTORY, Tab.BRANCHES, Tab.REMOTES)
        val side = ToolFrame(this, Tool.GIT, pages.map { it.labelRes }, { pages.indexOf(PARENT[tab] ?: tab) }, { select(pages[it]) })
        frame = side
        bar.addView(side.menuButton(), LinearLayout.LayoutParams(dp(42), dp(42)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleView = TextView(this).apply {
            setTextColor(palette.text)
            textSize = 15f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        subtitleView = TextView(this).apply {
            setTextColor(palette.muted)
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
        }
        col.addView(titleView)
        col.addView(subtitleView)
        bar.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        bar.addView(
            Icons.button(this, Icon.FOLDER, getString(R.string.exp_git_open_a_folder), palette.text) { pickFolder() },
            LinearLayout.LayoutParams(dp(42), dp(42)),
        )
        bar.addView(
            TextView(this).apply {
                text = Glyph.of("\u21BB")
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(palette.text)
                contentDescription = getString(R.string.git_refresh)
                background = AppTheme.pressable(this@GitScreenActivity, palette.surface, palette.ripple, 12f)
                setOnClickListener { refresh() }
            },
            LinearLayout.LayoutParams(dp(42), dp(42)),
        )
        bar.addView(com.whatcode.tools.SingleToolMenu(this, palette.text), LinearLayout.LayoutParams(dp(40), dp(42)))
        return bar
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val side = frame ?: return finish()
        when {
            side.isOpen -> side.close()
            detailOpen -> {
                detailOpen = false
                show()
            }
            tab != openedOn && tab in PARENT -> select(PARENT.getValue(tab))
            tab != openedOn -> select(openedOn)
            else -> side.back()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        frame?.newIntent(intent)
        // Chosen from the list of tools, the screen goes back to Git's own folder.
        val own = if (intent.getBooleanExtra(Tools.EXTRA_SWITCHED, false)) ToolFolders.get(this, ToolFolders.GIT).orEmpty() else null
        val folder = intent.getStringExtra(EXTRA_CWD) ?: own ?: return
        if (::repo.isInitialized && folder != repo.cwd) {
            // Another folder was opened since: the screen starts again for it.
            setIntent(intent)
            recreate()
        }
    }

    // ------------------------------------------------------------------ the changes page

    override fun terminalEnabled(): Boolean = TerminalHub.settings.enabled && Tools.on(Tool.TERMINAL)

    override fun explorerAction(action: ExplorerAction) {
        // The panel only asks for a folder to be opened.
        if (action == ExplorerAction.OPEN_FOLDER) pickFolder()
    }

    private fun pickFolder() = startActivityForResult(ToolFolders.chooser(), REQ_FOLDER)

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != REQ_FOLDER || resultCode != RESULT_OK) return
        val folder = ToolFolders.path(uri)
        if (folder == null) {
            Toast.makeText(this, getString(R.string.main_folder_not_local), Toast.LENGTH_LONG).show()
            return
        }
        ToolFolders.keep(this, ToolFolders.GIT, folder)
        setIntent(Intent(intent).putExtra(EXTRA_CWD, folder))
        recreate()
    }

    override fun gitFolder(): String? = repo.cwd.ifEmpty { null }

    override fun folderOpen(): Boolean = repo.cwd.isNotEmpty()

    override fun gitConnect(restart: Boolean, done: () -> Unit) {
        TerminalHub.settings.enabled = true
        if (restart && TerminalHub.bridge.installed() && TerminalHub.bridge.permissionGranted()) {
            TerminalHub.ensureServer(restart = true) { failed ->
                if (alive()) {
                    if (failed == null) done() else setup.showHelp(failed)
                }
            }
        } else {
            setup.run(done)
        }
    }

    override fun openPath(path: String, line: Int): Boolean {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(Tools.EXTRA_OPEN, path)
                .putExtra(Tools.EXTRA_LINE, line)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        return true
    }

    override fun gitChanged() {}

    override fun appendToGitignore(pattern: String, done: (Boolean) -> Unit) {
        val file = File(repo.cwd, ".gitignore")
        Thread {
            val ok = runCatching {
                val old = if (file.exists()) file.readText() else ""
                val gap = if (old.isEmpty() || old.endsWith("\n")) "" else "\n"
                file.writeText(old + gap + pattern + "\n")
            }.isSuccess
            runOnUiThread { done(ok) }
        }.start()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (::setup.isInitialized) setup.onPermissionResult(requestCode)
    }

    private fun select(t: Tab) {
        if (t == tab && !detailOpen) return
        tab = t
        detailOpen = false
        if (t != Tab.HISTORY && t != Tab.BLAME) {
            path = null
            rev = null
        }
        show()
    }

    private fun refresh() {
        if (!alive()) return
        show()
    }

    /** Draws the tab that is selected. */
    private fun show() {
        if (!alive()) return
        generation++
        val mine = generation
        body.removeAllViews()
        headerBar.removeAllViews()
        headerBar.visibility = View.GONE
        titleView.text = if (tab == Tab.BLAME) getString(R.string.git_tab_blame) else getString(R.string.git_title_prefix, getString(tab.labelRes))
        subtitleView.text = path ?: repo.cwd
        if (tab != Tab.CHANGES && repo.cwd.isEmpty()) return message(getString(R.string.exp_git_no_folder))
        when (tab) {
            Tab.CHANGES -> showChanges()
            Tab.HISTORY -> showHistory(mine)
            Tab.BRANCHES -> showBranches(mine)
            Tab.STASHES -> showStashes(mine)
            Tab.TAGS -> showTags(mine)
            Tab.REMOTES -> showRemotes(mine)
            Tab.REFLOG -> showReflog(mine)
            Tab.SETTINGS -> showSettings(mine)
            Tab.BLAME -> showBlame(mine)
        }
    }

    private fun showChanges() {
        if (repo.cwd.isNotEmpty()) headerAction(getString(R.string.git_tab_stashes)) { select(Tab.STASHES) }
        // One panel for the life of the screen, so what was typed in the commit box stays.
        val panel = changes ?: GitPanel(this, palette, this) {}.also { changes = it }
        body.addView(panel.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panel.render()
    }

    // ------------------------------------------------------------------ pieces

    private fun message(text: String) {
        body.removeAllViews()
        body.addView(
            TextView(this).apply {
                this.text = context.ui(text)
                setTextColor(palette.muted)
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(24), dp(24), dp(24))
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    private fun headerAction(label: String, tap: () -> Unit) {
        headerBar.visibility = View.VISIBLE
        headerBar.addView(
            GitUi.smallButton(this, palette, label, false, tap),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) },
        )
    }

    /** One line in a list: a title, an optional second line, an optional mark on the left and text on the right. */
    private class Row(
        val title: CharSequence,
        val subtitle: CharSequence? = null,
        val lead: String? = null,
        val leadColor: Int = 0,
        val trail: String? = null,
        val tap: (() -> Unit)? = null,
        val long: (() -> Unit)? = null,
    )

    private fun rowsList(rows: List<Row>): ListView {
        val list = ListView(this).apply {
            divider = null
            setBackgroundColor(palette.background)
        }
        list.adapter = object : BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(position: Int): Any = rows[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View = rowView(rows[position])
        }
        list.setOnItemClickListener { _, _, i, _ -> rows[i].tap?.invoke() }
        list.setOnItemLongClickListener { _, _, i, _ ->
            val l = rows[i].long ?: rows[i].tap
            l?.invoke()
            l != null
        }
        return list
    }

    private fun rowView(r: Row): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = AppTheme.pressable(this@GitScreenActivity, palette.background, palette.ripple, 0f)
        }
        if (r.lead != null) {
            row.addView(
                TextView(this).apply {
                    text = r.lead
                    setTextColor(r.leadColor)
                    textSize = 13f
                    setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                    gravity = Gravity.CENTER
                },
                LinearLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply {
            text = context.ui(r.title)
            setTextColor(palette.text)
            textSize = 14.5f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        if (r.subtitle != null) col.addView(TextView(this).apply {
            text = context.ui(r.subtitle)
            setTextColor(palette.muted)
            textSize = 11.5f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (r.lead != null) marginStart = dp(6) })
        if (r.trail != null) {
            row.addView(TextView(this).apply {
                text = r.trail
                setTextColor(palette.muted)
                textSize = 11f
                gravity = Gravity.END
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        }
        return row
    }

    private fun <T> load(mine: Int, result: GitResult<T>, ok: (T) -> Unit) {
        if (mine != generation || !alive()) return
        when (result) {
            is GitResult.Failed -> message(result.failure.words())
            is GitResult.Ok -> ok(result.value)
        }
    }

    // ------------------------------------------------------------------ history

    private val commits = ArrayList<GitCommit>()
    private var rows: List<GraphRow> = emptyList()
    private var widest = 1
    private var historyList: ListView? = null
    private var moreToLoad = true
    private var loadingMore = false

    private fun showHistory(mine: Int) {
        commits.clear()
        rows = emptyList()
        moreToLoad = true
        loadingMore = false
        val filtered = grep != null || author != null
        headerAction(if (filtered) getString(R.string.git_filter_filtered) else if (allBranches && path == null && rev == null) getString(R.string.git_filter_all_branches) else getString(R.string.git_filter_this_branch)) { filterMenu() }
        headerAction(getString(R.string.git_rebase_edit_commits)) { actions.editCommits() }
        headerAction(getString(R.string.git_tab_reflog)) { select(Tab.REFLOG) }
        val list = ListView(this).apply {
            divider = null
            setBackgroundColor(palette.background)
        }
        historyList = list
        val adapter = HistoryAdapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, i, _ -> rows.getOrNull(i)?.let { showCommit(it.commit) } }
        list.setOnItemLongClickListener { _, _, i, _ ->
            rows.getOrNull(i)?.let { r -> actions.commitMenu(r.commit) { showCommit(r.commit) } }
            true
        }
        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) {}
            override fun onScroll(view: AbsListView?, first: Int, visible: Int, total: Int) {
                if (total > 0 && first + visible >= total - 10) loadMore(mine)
            }
        })
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        historyHint()?.let { page.addView(it) }
        page.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        body.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        loadMore(mine)
    }

    /** A tip on the two things the graph does not show by itself, until the person closes it. */
    private fun historyHint(): View? {
        val prefs = getSharedPreferences(GitPrefs.FILE, Context.MODE_PRIVATE)
        if (prefs.getBoolean(GitPrefs.HISTORY_HINT_SEEN, false)) return null
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.accentSoft)
            setPadding(dp(14), dp(6), dp(8), dp(6))
        }
        bar.addView(
            TextView(this).apply {
                text = getString(R.string.git_history_hint)
                setTextColor(palette.text)
                textSize = 12.5f
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        bar.addView(GitUi.smallButton(this, palette, getString(R.string.git_got_it), false) {
            prefs.edit().putBoolean(GitPrefs.HISTORY_HINT_SEEN, true).apply()
            bar.visibility = View.GONE
        })
        return bar
    }

    private fun loadMore(mine: Int) {
        if (loadingMore || !moreToLoad || mine != generation) return
        loadingMore = true
        val limit = 150
        val args = GitCommands.log(limit, commits.size, all = allBranches && rev == null, path = path, author = author, grep = grep, follow = path != null)
        // Showing one branch (or a file's history) starts from a name: the rev goes before the "--".
        val full = if (rev != null) {
            val at = args.indexOf("--").let { if (it < 0) args.size else it }
            args.subList(0, at) + listOf(rev!!) + args.subList(at, args.size)
        } else args
        val names = repo.remoteNames
        repo.query(full, parse = { GitParse.log(it, names) }) { r ->
            loadingMore = false
            if (mine != generation || !alive()) return@query
            when (r) {
                is GitResult.Failed -> if (commits.isEmpty()) message(r.failure.words().let { if (it.contains("does not have any commits")) getString(R.string.git_no_commits_yet) else it })
                is GitResult.Ok -> {
                    if (r.value.size < limit) moreToLoad = false
                    commits.addAll(r.value)
                    if (commits.isEmpty()) {
                        message(if (grep != null || author != null) getString(R.string.git_no_commit_matches) else getString(R.string.git_no_commits_yet))
                    } else {
                        rows = if (path == null && grep == null && author == null) GitGraph.layout(commits) else commits.map { c ->
                            GraphRow(c, 0, 0, IntArray(0), IntArray(0), IntArray(0), IntArray(0))
                        }
                        widest = rows.maxOf { it.width }
                        (historyList?.adapter as? BaseAdapter)?.notifyDataSetChanged()
                    }
                }
            }
        }
    }

    private inner class HistoryAdapter : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[position]
            val maxLanes = widest.coerceIn(1, MAX_LANES)
            val laneW = minOf(dp(14), dp(MAX_LANES * 14) / maxLanes)
            val graphW = if (row.before.isEmpty() && row.after.isEmpty()) 0 else maxLanes * laneW + dp(4)
            val line = LinearLayout(this@GitScreenActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = AppTheme.pressable(this@GitScreenActivity, palette.background, palette.ripple, 0f)
            }
            if (graphW > 0) line.addView(GraphView(row, laneW), LinearLayout.LayoutParams(graphW, dp(56)))
            val col = LinearLayout(this@GitScreenActivity).apply { orientation = LinearLayout.VERTICAL }
            val c = row.commit
            val heads = c.refs.filter { it.kind == RefKind.BRANCH || it.kind == RefKind.HEAD }
            if (heads.isNotEmpty()) col.addView(headChips(c, heads))
            col.addView(TextView(this@GitScreenActivity).apply {
                text = titleWithRefs(c)
                setTextColor(palette.text)
                textSize = 14f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            col.addView(TextView(this@GitScreenActivity).apply {
                text = "${c.short}  \u00B7  ${c.author}  \u00B7  ${GitUi.ago(this@GitScreenActivity, c.time)}"
                setTextColor(palette.muted)
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            line.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = if (graphW > 0) dp(2) else dp(14)
                topMargin = dp(4)
                bottomMargin = dp(4)
            })
            line.addView(
                TextView(this@GitScreenActivity).apply {
                    text = Glyph.of("\u22EE")
                    textSize = 20f
                    gravity = Gravity.CENTER
                    setTextColor(palette.muted)
                    contentDescription = getString(R.string.git_commit_actions_desc, c.short)
                    setOnClickListener { actions.commitMenu(c) { showCommit(c) } }
                    // Without this the button would take the row's own tap away.
                    isFocusable = false
                },
                LinearLayout.LayoutParams(dp(44), dp(48)),
            )
            line.minimumHeight = dp(56)
            line.setOnDragListener { v, event -> dragOver(v, event, row.commit) }
            return line
        }
    }

    /** The branches and HEAD on a commit, each of which can be held and dragged to another commit. */
    private fun headChips(c: GitCommit, heads: List<GitRef>): View {
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (ref in heads) {
            val color = if (ref.current) GitUi.ADDED else palette.accent
            val chip = TextView(this).apply {
                text = "\u283F " + ref.name
                textSize = 12f
                setTextColor(color)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
                minHeight = dp(32)
                maxLines = 1
                maxWidth = dp(150)
                ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(dp(8), 0, dp(8), 0)
                background = AppTheme.rounded(this@GitScreenActivity, palette.surface, 8f, color)
                contentDescription = getString(R.string.git_ref_drag_desc, ref.name)
                setOnClickListener { showCommit(c) }
            }
            chip.setOnLongClickListener {
                val data = ClipData.newPlainText("head", ref.name)
                val shadow = View.DragShadowBuilder(chip)
                if (Build.VERSION.SDK_INT >= 24) chip.startDragAndDrop(data, shadow, ref, 0) else {
                    @Suppress("DEPRECATION")
                    chip.startDrag(data, shadow, ref, 0)
                }
                true
            }
            line.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        }
        return line
    }

    private fun filterMenu() {
        val items = arrayListOf<Pair<String, () -> Unit>>()
        items.add((if (allBranches) getString(R.string.git_show_this_branch) else getString(R.string.git_show_all_branches)) to {
            allBranches = !allBranches
            if (allBranches) rev = null
            show()
        })
        items.add(getString(R.string.git_search_messages_menu) to {
            GitUi.ask(this, getString(R.string.git_search_messages_title), listOf(Triple(getString(R.string.git_search_messages_hint), grep.orEmpty(), false)), getString(R.string.git_search)) { v ->
                grep = v[0].trim().ifEmpty { null }
                show()
            }
        })
        items.add(getString(R.string.git_filter_author_menu) to {
            GitUi.ask(this, getString(R.string.git_filter_author_title), listOf(Triple(getString(R.string.git_filter_author_hint), author.orEmpty(), false)), getString(R.string.git_filter)) { v ->
                author = v[0].trim().ifEmpty { null }
                show()
            }
        })
        if (grep != null || author != null) items.add(getString(R.string.git_clear_filters) to {
            grep = null
            author = null
            show()
        })
        GitUi.choose(this, null, items.map { it.first }) { i -> items[i].second() }
    }

    private fun dragOver(view: View, event: DragEvent, target: GitCommit): Boolean {
        when (event.action) {
            DragEvent.ACTION_DRAG_ENTERED -> view.alpha = 0.5f
            DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> view.alpha = 1f
            DragEvent.ACTION_DRAG_LOCATION -> historyList?.let { list ->
                // Near an edge the list scrolls, so that a commit off the screen can be reached.
                val y = view.top + event.y
                if (y < dp(64)) list.smoothScrollBy(-dp(56), 100) else if (y > list.height - dp(64)) list.smoothScrollBy(dp(56), 100)
            }
            DragEvent.ACTION_DROP -> {
                view.alpha = 1f
                val ref = event.localState as? GitRef ?: return false
                if (target.refs.any { it.name == ref.name && it.kind == ref.kind }) return true
                if (ref.kind == RefKind.HEAD) actions.run(getString(R.string.git_check_out), GitCommands.detach(target.hash))
                else actions.moveBranch(ref.name, ref.current, target)
            }
        }
        return true
    }

    override fun onResume() {
        super.onResume()
        frame?.resume()
        if (::setup.isInitialized) setup.onResume()
        // Changes are read again after a visit to a diff or the editor.
        if (::repo.isInitialized && tab == Tab.CHANGES) changes?.render()
        if (GitRebaseActivity.changed && ::actions.isInitialized) {
            GitRebaseActivity.changed = false
            refresh()
        }
    }

    /** The subject with the branches and tags that point at the commit in front of it, in colour. */
    private fun titleWithRefs(c: GitCommit): CharSequence {
        val s = SpannableStringBuilder()
        for (r in c.refs) {
            // Branches and HEAD are chips of their own, above.
            if (r.kind == RefKind.BRANCH || r.kind == RefKind.HEAD) continue
            val start = s.length
            s.append(if (r.kind == RefKind.TAG) "\u2691 " + r.name else r.name)
            val color = when {
                r.current -> GitUi.ADDED
                r.kind == RefKind.TAG -> GitUi.MODIFIED
                r.kind == RefKind.REMOTE -> GitUi.RENAMED
                else -> palette.accent
            }
            s.setSpan(ForegroundColorSpan(color), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            s.setSpan(StyleSpan(Typeface.BOLD), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            s.append("  ")
        }
        s.append(c.subject)
        return s
    }

    /** Draws the lanes of one row of the graph. */
    private inner class GraphView(private val row: GraphRow, private val laneW: Int) : View(this@GitScreenActivity) {
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            strokeCap = Paint.Cap.ROUND
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        private fun x(lane: Int) = (lane + 0.5f) * laneW
        private fun color(i: Int) = GitUi.LANES[i.coerceAtLeast(0) % GitUi.LANES.size]

        private fun link(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
            if (x1 == x2) {
                c.drawLine(x1, y1, x2, y2, stroke)
            } else {
                val mid = (y1 + y2) / 2
                val p = Path().apply {
                    moveTo(x1, y1)
                    cubicTo(x1, mid, x2, mid, x2, y2)
                }
                c.drawPath(p, stroke)
            }
        }

        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            val mid = h / 2
            val colX = x(minOf(row.col, MAX_LANES - 1))
            for (i in row.before.indices) {
                if (i >= MAX_LANES || row.before[i] < 0) continue
                stroke.color = color(row.before[i])
                if (i in row.incoming) link(canvas, x(i), 0f, colX, mid) else canvas.drawLine(x(i), 0f, x(i), h, stroke)
            }
            for (j in row.outgoing) {
                val lane = minOf(j, MAX_LANES - 1)
                stroke.color = color(if (j < row.after.size && row.after[j] >= 0) row.after[j] else row.color)
                link(canvas, colX, mid, x(lane), h)
            }
            fill.color = color(row.color)
            if (row.commit.isMerge) {
                canvas.drawCircle(colX, mid, dp(5).toFloat(), fill)
                fill.color = palette.background
                canvas.drawCircle(colX, mid, dp(2).toFloat(), fill)
            } else {
                canvas.drawCircle(colX, mid, dp(4).toFloat(), fill)
            }
        }
    }

    // ------------------------------------------------------------------ one commit

    private fun showCommit(c: GitCommit) {
        detailOpen = true
        generation++
        val mine = generation
        body.removeAllViews()
        headerBar.removeAllViews()
        headerBar.visibility = View.GONE
        titleView.text = getString(R.string.git_diff_commit_title, c.short)
        message(getString(R.string.git_loading))
        repo.show(c.hash) { r ->
            if (mine != generation || !alive()) return@show
            if (r is GitResult.Failed) return@show message(r.failure.words())
            val d = (r as GitResult.Ok).value
            body.removeAllViews()
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, dp(24))
            }
            val text = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(8))
            }
            text.addView(TextView(this).apply {
                this.text = titleWithRefs(d.commit).let { if (d.commit.refs.isEmpty()) d.body.lineSequence().first() else it }
                setTextColor(palette.text)
                textSize = 16f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextIsSelectable(true)
            })
            val rest = d.body.lines().drop(1).joinToString("\n").trim()
            if (rest.isNotEmpty()) text.addView(TextView(this).apply {
                this.text = rest
                setTextColor(palette.text)
                textSize = 13.5f
                setTextIsSelectable(true)
                setPadding(0, dp(8), 0, 0)
            })
            text.addView(TextView(this).apply {
                this.text = "${d.commit.author} <${d.commit.email}>  \u00B7  ${GitUi.ago(this@GitScreenActivity, d.commit.time)}\n" + d.commit.hash +
                    (if (d.commit.parents.isNotEmpty()) "\nparent " + d.commit.parents.joinToString(" ") { it.take(7) } else "")
                setTextColor(palette.muted)
                textSize = 11.5f
                typeface = Typeface.MONOSPACE
                setTextIsSelectable(true)
                setPadding(0, dp(10), 0, 0)
            })
            col.addView(text)
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(14), dp(4), dp(14), dp(8))
            }
            bar.addView(GitUi.smallButton(this, palette, getString(R.string.git_actions_ellipsis), true) { actions.commitMenu(d.commit) })
            bar.addView(GitUi.smallButton(this, palette, getString(R.string.git_all_changes)) {
                GitDiffActivity.open(this, repo.cwd, GitDiffActivity.Kind.COMMIT, null, a = d.commit.hash)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
            col.addView(bar)
            col.addView(TextView(this).apply {
                this.text = getString(R.string.git_files_changed_header, d.files.size)
                setTextColor(palette.accent)
                textSize = 11f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                letterSpacing = 0.08f
                setPadding(dp(14), dp(8), dp(14), dp(4))
            })
            for (f in d.files) {
                col.addView(rowView(Row(
                    title = f.path.substringAfterLast('/'),
                    subtitle = (if (f.oldPath != null) f.oldPath.substringAfterLast('/') + " \u2192 " else "") + f.path.substringBeforeLast('/', ""),
                    lead = f.status.toString(), leadColor = GitUi.letterColor(f.status),
                    trail = if (f.added >= 0) "+${f.added}  \u2212${f.removed}" else if (f.added == -1 && f.removed == -1) null else null,
                )).also {
                    it.setOnClickListener { _ -> GitDiffActivity.open(this, repo.cwd, GitDiffActivity.Kind.COMMIT, f.path, a = d.commit.hash) }
                    it.setOnLongClickListener { _ ->
                        GitUi.choose(this, f.path.substringAfterLast('/'), listOf(getString(R.string.git_blame_at_commit), getString(R.string.git_diff_file_history), getString(R.string.git_copy_path))) { k ->
                            when (k) {
                                0 -> GitScreenActivity.open(this, repo.cwd, Tab.BLAME, path = f.path, rev = d.commit.hash)
                                1 -> GitScreenActivity.open(this, repo.cwd, Tab.HISTORY, path = f.path)
                                else -> GitUi.copy(this, "path", f.path)
                            }
                        }
                        true
                    }
                })
            }
            body.addView(ScrollView(this).apply { addView(col) }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    // ------------------------------------------------------------------ branches, stashes, tags, remotes, reflog

    private fun showBranches(mine: Int) {
        headerAction(getString(R.string.git_new_branch)) { actions.newBranch() }
        headerAction(getString(R.string.git_tab_tags)) { select(Tab.TAGS) }
        headerAction(getString(R.string.git_fetch)) { actions.network(getString(R.string.git_fetching), GitCommands.fetch()) }
        repo.status { st ->
            val title = (st as? GitResult.Ok)?.value?.title() ?: "HEAD"
            repo.branches { r ->
                load(mine, r) { list ->
                    val rows = ArrayList<Row>()
                    fun add(b: GitBranch) {
                        val sub = buildString {
                            if (b.ahead > 0) append("\u2191${b.ahead} ")
                            if (b.behind > 0) append("\u2193${b.behind} ")
                            if (b.gone) append(getString(R.string.git_upstream_gone))
                            else if (b.upstream != null && !b.remote) append("\u2192 ${b.upstream}  ")
                            append(b.subject)
                        }
                        rows.add(Row(b.name, sub, if (b.current) "\u2713" else "", GitUi.ADDED, GitUi.ago(this@GitScreenActivity, b.time), { actions.branchMenu(b, title) }))
                    }
                    list.filter { !it.remote }.forEach(::add)
                    list.filter { it.remote }.forEach(::add)
                    if (rows.isEmpty()) message(getString(R.string.git_no_branches_yet)) else body.addView(rowsList(rows))
                }
            }
        }
    }

    private fun showStashes(mine: Int) {
        headerAction(getString(R.string.git_stash_changes)) {
            GitUi.ask(this, getString(R.string.git_stash_changes), listOf(Triple(getString(R.string.git_stash_message_hint), "", false)), getString(R.string.git_stash)) { v ->
                actions.run(getString(R.string.git_stash), GitCommands.stashPush(v[0].trim(), untracked = true))
            }
        }
        repo.stashes { r ->
            load(mine, r) { list ->
                if (list.isEmpty()) return@load message(getString(R.string.git_no_stashes))
                body.addView(rowsList(list.map { s ->
                    Row(
                        s.message.ifBlank { getString(R.string.git_no_message) }, getString(R.string.git_stash_meta, s.ref, s.branch, GitUi.ago(this@GitScreenActivity, s.time)),
                        tap = { GitDiffActivity.open(this, repo.cwd, GitDiffActivity.Kind.STASH, null, a = s.ref) },
                        long = { stashMenu(s) },
                    )
                }))
            }
        }
    }

    private fun stashMenu(s: GitStash) {
        GitUi.choose(this, s.ref, listOf(getString(R.string.git_stash_view_changes), getString(R.string.git_stash_apply), getString(R.string.git_stash_pop), getString(R.string.git_stash_new_branch), getString(R.string.common_delete))) { i ->
            when (i) {
                0 -> GitDiffActivity.open(this, repo.cwd, GitDiffActivity.Kind.STASH, null, a = s.ref)
                1 -> actions.run(getString(R.string.git_rebase_apply), GitCommands.stashApply(s.ref), mayConflict = true)
                2 -> actions.run(getString(R.string.git_pop), GitCommands.stashPop(s.ref), mayConflict = true)
                3 -> GitUi.ask(this, getString(R.string.git_stash_branch_title), listOf(Triple(getString(R.string.git_identity_name), "", false)), getString(R.string.common_create)) { v ->
                    val n = v[0].trim()
                    if (GitCommands.validRefName(n)) actions.run(getString(R.string.git_branch), GitCommands.stashBranch(n, s.ref)) else GitUi.toast(this, getString(R.string.git_invalid_branch_name))
                }
                else -> GitUi.confirm(this, getString(R.string.git_delete_stash_title, s.ref), getString(R.string.git_delete_stash_message), getString(R.string.common_delete), danger = true) {
                    actions.run(getString(R.string.common_delete), GitCommands.stashDrop(s.ref))
                }
            }
        }
    }

    private fun showTags(mine: Int) {
        headerAction(getString(R.string.git_new_tag)) {
            GitUi.ask(this, getString(R.string.git_new_tag_at_head), listOf(Triple(getString(R.string.git_identity_name), "", false), Triple(getString(R.string.git_tag_message_hint), "", false)), getString(R.string.git_tag)) { v ->
                val n = v[0].trim()
                if (!GitCommands.validRefName(n)) GitUi.toast(this, getString(R.string.git_invalid_tag_name))
                else actions.run(getString(R.string.git_tag), GitCommands.tag(n, null, v[1].trim().ifEmpty { null }))
            }
        }
        repo.tags { r ->
            load(mine, r) { list ->
                if (list.isEmpty()) return@load message(getString(R.string.git_no_tags))
                body.addView(rowsList(list.map { t ->
                    Row(t.name, t.subject, if (t.annotated) "\u2691" else "", GitUi.MODIFIED, GitUi.ago(this@GitScreenActivity, t.time), { tagMenu(t) })
                }))
            }
        }
    }

    private fun tagMenu(t: GitTag) {
        val remotes = repo.remoteNames.toList()
        val extra = ArrayList<String>()
        val compare = ArrayList<() -> Unit>()
        actions.compareItems(t.name, t.name, extra, compare)
        val fixed = listOf(getString(R.string.git_checkout_detached), getString(R.string.git_show_history), getString(R.string.git_push_to_remote), getString(R.string.common_delete), getString(R.string.git_delete_on_remote), getString(R.string.git_copy_name))
        GitUi.choose(this, t.name, fixed + extra) { i ->
            if (i >= fixed.size) {
                compare[i - fixed.size]()
                return@choose
            }
            when (i) {
                0 -> actions.run(getString(R.string.git_check_out), GitCommands.detach(t.name))
                1 -> GitScreenActivity.open(this, repo.cwd, Tab.HISTORY, rev = t.name)
                2 -> GitCommands.pushTag(remotes.firstOrNull() ?: "origin", t.name).let { actions.network(getString(R.string.git_pushing), it) }
                3 -> GitUi.confirm(this, getString(R.string.git_delete_tag_title, t.name), getString(R.string.git_delete_tag_message), getString(R.string.common_delete), danger = true) {
                    actions.run(getString(R.string.common_delete), GitCommands.deleteTag(t.name))
                }
                4 -> GitUi.confirm(this, getString(R.string.git_delete_remote_tag_title, t.name), getString(R.string.git_delete_remote_tag_message), getString(R.string.common_delete), danger = true) {
                    actions.network(getString(R.string.git_deleting), GitCommands.deleteRemoteTag(remotes.firstOrNull() ?: "origin", t.name))
                }
                else -> GitUi.copy(this, "tag", t.name)
            }
        }
    }

    private fun showRemotes(mine: Int) {
        headerAction(getString(R.string.git_tab_settings)) { select(Tab.SETTINGS) }
        if (Tools.on(Tool.CI)) headerAction(getString(R.string.git_more_prs_title)) { PullRequestsActivity.open(this, repo.cwd) }
        headerAction(getString(R.string.git_add_remote)) {
            GitUi.ask(this, getString(R.string.git_add_remote_title), listOf(Triple(getString(R.string.git_identity_name), "origin", false), Triple(getString(R.string.git_address), "", false)), getString(R.string.git_add)) { v ->
                val name = v[0].trim()
                val url = v[1].trim()
                if (name.isEmpty() || url.isEmpty()) GitUi.toast(this, getString(R.string.git_both_needed)) else actions.run(getString(R.string.git_add_remote), GitCommands.addRemote(name, url))
            }
        }
        repo.remotes { r ->
            load(mine, r) { list ->
                if (list.isEmpty()) return@load message(getString(R.string.git_no_remotes))
                body.addView(rowsList(list.map { m ->
                    Row(m.name, if (m.pushUrl != m.fetchUrl) getString(R.string.git_remote_push_url, m.fetchUrl, m.pushUrl) else m.fetchUrl, tap = { remoteMenu(m) })
                }))
            }
        }
    }

    private fun remoteMenu(m: GitRemote) {
        GitUi.choose(this, m.name, listOf(getString(R.string.git_fetch), getString(R.string.git_test_connection), getString(R.string.git_change_address_ellipsis), getString(R.string.git_rename_ellipsis), getString(R.string.git_remove), getString(R.string.git_copy_address))) { i ->
            when (i) {
                0 -> actions.network(getString(R.string.git_fetching), GitCommands.fetch(m.name))
                1 -> actions.network(getString(R.string.git_checking_remote, m.name), GitCommands.lsRemote(m.name)) { GitUi.toast(this, getString(R.string.git_remote_answered)) }
                2 -> GitUi.ask(this, getString(R.string.git_address_of, m.name), listOf(Triple(getString(R.string.git_address), m.fetchUrl, false)), getString(R.string.common_save)) { v ->
                    val u = v[0].trim()
                    if (u.isNotEmpty()) actions.run(getString(R.string.git_change_address), GitCommands.setRemoteUrl(m.name, u))
                }
                3 -> GitUi.ask(this, getString(R.string.git_rename_remote_title, m.name), listOf(Triple(getString(R.string.git_new_name), m.name, false)), getString(R.string.common_rename)) { v ->
                    val n = v[0].trim()
                    if (n.isNotEmpty()) actions.run(getString(R.string.common_rename), GitCommands.renameRemote(m.name, n))
                }
                4 -> GitUi.confirm(this, getString(R.string.git_remove_remote_title, m.name), getString(R.string.git_remove_remote_message), getString(R.string.git_remove), danger = true) {
                    actions.run(getString(R.string.git_remove), GitCommands.removeRemote(m.name))
                }
                else -> GitUi.copy(this, "address", m.fetchUrl)
            }
        }
    }

    private fun showReflog(mine: Int) {
        repo.reflog(200, 0) { r ->
            load(mine, r) { list ->
                if (list.isEmpty()) return@load message(getString(R.string.git_reflog_empty))
                body.addView(rowsList(list.map { e ->
                    Row(e.message, "${e.short}  \u00B7  ${e.ref}", trail = GitUi.ago(this@GitScreenActivity, e.time), tap = { reflogMenu(e) })
                }))
            }
        }
    }

    private fun reflogMenu(e: GitReflogEntry) {
        GitUi.choose(this, e.short + "  " + e.message.take(40), listOf(getString(R.string.git_reflog_show_commit), getString(R.string.git_checkout_detached), getString(R.string.git_reflog_new_branch), getString(R.string.git_reflog_reset_hard), getString(R.string.git_copy_hash))) { i ->
            when (i) {
                0 -> {
                    tab = Tab.HISTORY
                    repo.show(e.hash) { r ->
                        if (r is GitResult.Ok) showCommit(r.value.commit) else GitUi.toast(this, getString(R.string.git_commit_gone))
                    }
                }
                1 -> actions.run(getString(R.string.git_check_out), GitCommands.detach(e.hash))
                2 -> actions.newBranch(e.hash)
                3 -> GitUi.confirm(this, getString(R.string.git_hard_reset_to_title, e.short), getString(R.string.git_hard_reset_to_message), getString(R.string.git_reset), danger = true) {
                    actions.run(getString(R.string.git_reset), GitCommands.reset("hard", e.hash))
                }
                else -> GitUi.copy(this, "hash", e.hash)
            }
        }
    }

    // ------------------------------------------------------------------ settings

    private fun showSettings(mine: Int) {
        val keys = listOf(
            Triple("user.name", getString(R.string.git_setting_user_name), "global"),
            Triple("user.email", getString(R.string.git_setting_user_email), "global"),
            Triple("init.defaultBranch", getString(R.string.git_setting_default_branch), "global"),
            Triple("pull.rebase", getString(R.string.git_setting_pull_rebase), "global"),
            Triple("core.autocrlf", getString(R.string.git_setting_autocrlf), "global"),
            Triple("credential.helper", getString(R.string.git_setting_credential_helper), "global"),
        )
        // A setting of the app, not of git.
        val bars = GitEditorMarks.enabled(this)
        headerAction(if (bars) getString(R.string.git_change_bars_on) else getString(R.string.git_change_bars_off)) {
            GitEditorMarks.setEnabled(this, !bars)
            show()
        }
        val values = arrayOfNulls<String>(keys.size)
        var pending = keys.size
        fun draw() {
            if (mine != generation || !alive()) return
            body.removeAllViews()
            val rows = ArrayList<Row>()
            for ((i, k) in keys.withIndex()) {
                rows.add(Row(k.second, (values[i] ?: "").ifEmpty { getString(R.string.git_not_set) } + "\n" + k.first, tap = {
                    GitUi.ask(this, k.second, listOf(Triple(k.first, values[i].orEmpty(), false)), getString(R.string.common_save), message = getString(R.string.git_setting_message)) { v ->
                        val t = v[0].trim()
                        val args = if (t.isEmpty()) GitCommands.unsetConfig(k.first) else GitCommands.setConfig(k.first, t)
                        repo.exec(args) { r ->
                            // Removing a setting that was never there ends with 5, which is fine.
                            val code = (r as? GitResult.Ok)?.value?.exit
                            if (r is GitResult.Failed || (code != 0 && !(t.isEmpty() && code == 5))) {
                                GitUi.showMessage(this, getString(R.string.git_could_not_save), (r as? GitResult.Ok)?.value?.message() ?: (r as GitResult.Failed).failure.words())
                            } else show()
                        }
                    }
                }))
            }
            rows.add(Row(getString(R.string.git_version), getString(R.string.git_looking)))
            val list = rowsList(rows)
            body.addView(list)
            GitHub.probe(repo.cwd) { p ->
                if (mine != generation || !alive()) return@probe
                val text = (p as? GitResult.Ok)?.value?.version?.ifBlank { getString(R.string.git_installed) } ?: getString(R.string.git_unknown)
                rows[rows.size - 1] = Row(getString(R.string.git_version), text)
                (list.adapter as? BaseAdapter)?.notifyDataSetChanged()
            }
        }
        for ((i, k) in keys.withIndex()) {
            repo.exec(GitCommands.getConfig(k.first)) { r ->
                values[i] = (r as? GitResult.Ok)?.value?.takeIf { it.ok }?.out?.trim()
                if (--pending == 0) draw()
            }
        }
    }

    // ------------------------------------------------------------------ blame

    private fun showBlame(mine: Int) {
        val file = path ?: return message(getString(R.string.git_blame_no_file))
        message(getString(R.string.git_blame_loading))
        repo.blame(file, rev) { r ->
            load(mine, r) { lines ->
                if (lines.isEmpty()) return@load message(getString(R.string.git_nothing_to_show))
                body.removeAllViews()
                val list = ListView(this).apply {
                    divider = null
                    setBackgroundColor(palette.editor)
                }
                val shades = intArrayOf(palette.editor, palette.rail)
                var shade = 0
                val bands = IntArray(lines.size)
                for (i in lines.indices) {
                    if (i > 0 && lines[i].sha != lines[i - 1].sha) shade = 1 - shade
                    bands[i] = shade
                }
                list.adapter = object : BaseAdapter() {
                    override fun getCount() = lines.size
                    override fun getItem(position: Int): Any = lines[position]
                    override fun getItemId(position: Int) = position.toLong()
                    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                        val l = lines[position]
                        val first = position == 0 || lines[position - 1].sha != l.sha
                        val row = LinearLayout(this@GitScreenActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            setBackgroundColor(shades[bands[position]])
                        }
                        row.addView(
                            TextView(this@GitScreenActivity).apply {
                                text = if (!first) "" else if (l.uncommitted) getString(R.string.git_not_committed) else "${l.short} ${l.author.take(12)}\n${GitUi.ago(this@GitScreenActivity, l.time)}"
                                setTextColor(if (l.uncommitted) GitUi.MODIFIED else palette.muted)
                                textSize = 9.5f
                                typeface = Typeface.MONOSPACE
                                setPadding(dp(6), dp(2), dp(4), dp(2))
                            },
                            LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT),
                        )
                        row.addView(
                            TextView(this@GitScreenActivity).apply {
                                text = "${l.line}"
                                setTextColor(palette.muted)
                                textSize = 10f
                                typeface = Typeface.MONOSPACE
                                gravity = Gravity.END
                                setPadding(0, dp(2), dp(6), dp(2))
                            },
                            LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT),
                        )
                        row.addView(
                            TextView(this@GitScreenActivity).apply {
                                text = l.text
                                setTextColor(palette.code)
                                textSize = 11.5f
                                typeface = Typeface.MONOSPACE
                                setPadding(0, dp(2), dp(6), dp(2))
                            },
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                        )
                        return row
                    }
                }
                list.setOnItemClickListener { _, _, i, _ ->
                    val l = lines[i]
                    if (!l.uncommitted) {
                        repo.show(l.sha) { res -> if (res is GitResult.Ok) {
                            tab = Tab.HISTORY
                            showCommit(res.value.commit)
                        } }
                    }
                }
                body.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
    }

    companion object {
        private const val REQ_FOLDER = 71
        private const val EXTRA_CWD = "cwd"
        private const val EXTRA_TAB = "tab"
        private const val EXTRA_PATH = "path"
        private const val EXTRA_REV = "rev"

        /** The pages reached from a page of the side bar, and the page each is under. */
        private val PARENT = mapOf(Tab.STASHES to Tab.CHANGES, Tab.TAGS to Tab.BRANCHES, Tab.REFLOG to Tab.HISTORY, Tab.SETTINGS to Tab.REMOTES)

        /** The most lanes the graph draws; more are squeezed into the last one. */
        private const val MAX_LANES = 10

        /** Opens a git screen. [path] is a file (for its history or blame) and [rev] a branch, tag or commit to start from. */
        fun open(context: Context, cwd: String, tab: Tab, path: String? = null, rev: String? = null) {
            context.startActivity(
                Intent(context, GitScreenActivity::class.java)
                    .putExtra(EXTRA_CWD, cwd)
                    .putExtra(EXTRA_TAB, tab.name)
                    .putExtra(EXTRA_PATH, path)
                    .putExtra(EXTRA_REV, rev),
            )
        }
    }
}
