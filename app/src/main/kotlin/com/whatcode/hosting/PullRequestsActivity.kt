package com.whatcode.hosting

import com.whatcode.tools.Tool
import com.whatcode.tools.ToolFrame
import com.whatcode.tools.Tools
import com.whatcode.ui.ui
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import android.view.ViewGroup
import android.widget.LinearLayout
import com.whatcode.ErrorLog
import com.whatcode.R
import com.whatcode.git.GitCommands
import com.whatcode.git.GitRepo
import com.whatcode.git.GitResult
import com.whatcode.git.GitUi
import com.whatcode.settings.GitHostingActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/**
 * The open pull requests (GitHub) or merge requests (GitLab) of the opened repository, what CI says about the current
 * commit, and making a new request from the current branch.
 */
class PullRequestsActivity : SettingsPage("Pull requests and CI") {

    override val tool get() = Tool.CI

    /** 0 is the pull requests, 1 the checks, then issues, Actions, releases and notifications. */
    private var shownPage = 0

    override fun makeFrame() = ToolFrame(this, Tool.CI, listOf(
        R.string.ci_page_requests, R.string.ci_page_checks, R.string.gh_page_issues, R.string.gh_page_actions,
        R.string.gh_page_releases, R.string.gh_page_notices,
    ), { shownPage }, {
        shownPage = it
        render()
    })

    override fun innerBack(): Boolean {
        if (shownPage == 0) return false
        shownPage = 0
        render()
        return true
    }

    override val emptyExperimental: Boolean get() = false

    /** What was read from the service; [checks] is null when the current commit could not be looked up. */
    private class Loaded(
        val project: HostProject,
        val api: HostApi,
        val requests: List<PullRequest>,
        val checks: List<CiCheck>?,
        val checksProblem: String?,
        val branch: String?,
        val pushed: Boolean,
        val ahead: Int,
    )

    private lateinit var repo: GitRepo
    private val settings by lazy { hostSettings(this) }
    private var loaded: Loaded? = null
    private var status = ""
    private var needsSettings = false

    /** What the GitHub pages have read since the last [load], by page, and the pages being read. */
    private val read = HashMap<Int, Result<List<Any>>>()
    private val reading = HashSet<Int>()

    /** The repository picked on this screen, as owner/name; null to follow the editor folder's remote. */
    private var chosen: String?
        get() = getSharedPreferences("hosting_repo", Context.MODE_PRIVATE).getString("repo", null)
        set(value) = getSharedPreferences("hosting_repo", Context.MODE_PRIVATE).edit().putString("repo", value).apply()

    /** Answers that belong to an earlier look are dropped. */
    private var generation = 0

    override fun onPrepare() {
        repo = GitRepo(intent.getStringExtra(EXTRA_CWD) ?: Tools.folder(this).orEmpty())
        status = getString(R.string.host_loading)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val folder = intent.getStringExtra(EXTRA_CWD) ?: return
        if (folder == repo.cwd) return
        // Another folder was opened since: the page starts again for it.
        setIntent(intent)
        recreate()
    }

    override fun onStart() {
        super.onStart()
        load()
    }

    private fun load() {
        val mine = ++generation
        loaded = null
        read.clear()
        reading.clear()
        needsSettings = !settings.enabled
        status = if (needsSettings) getString(R.string.host_switched_off) else getString(R.string.host_loading)
        render()
        if (needsSettings) return
        chosen?.let { return loadChosen(mine, it) }
        repo.remotes { remotes ->
            if (mine != generation || isDestroyed) return@remotes
            if (remotes !is GitResult.Ok) return@remotes fail((remotes as GitResult.Failed).failure.words())
            val gitlab = settings.gitlabHost
            val found = remotes.value.sortedBy { if (it.name == "origin") 0 else 1 }
                .firstNotNullOfOrNull { r -> HostProject.parse(r.fetchUrl, gitlab)?.let { r.name to it } }
                ?: return@remotes fail(getString(R.string.host_no_matching_remote, gitlab))
            val (remote, project) = found
            val token = settings.token(project.provider)
            if (token == null) {
                needsSettings = true
                return@remotes fail(getString(R.string.host_add_token, project.provider.label, project.host))
            }
            repo.status { state ->
                if (mine != generation || isDestroyed) return@status
                if (state !is GitResult.Ok) return@status fail((state as GitResult.Failed).failure.words())
                val s = state.value
                val upstream = s.upstream?.takeIf { it.startsWith("$remote/") }
                val branch = upstream?.removePrefix("$remote/") ?: s.branch
                fetch(mine, project, HostApi.of(project, token, HttpsHostHttp()), s.oid, branch, upstream != null, s.ahead)
            }
        }
    }

    /** A picked repository needs no clone: its checks are those of the default branch. */
    private fun loadChosen(mine: Int, path: String) {
        val project = HostProject(Provider.GITHUB, "github.com", path)
        val token = settings.token(Provider.GITHUB)
        if (token == null) {
            needsSettings = true
            return fail(getString(R.string.host_add_token, project.provider.label, project.host))
        }
        val api = HostApi.of(project, token, HttpsHostHttp())
        background(getString(R.string.host_reading_from, project.provider.label), mine) {
            val requests = api.requests()
            var checks: List<CiCheck>? = null
            var problem: String? = null
            try {
                checks = api.checks(api.defaultBranch())
            } catch (e: HostError) {
                problem = e.message
            }
            val result = Loaded(project, api, requests, checks, problem, null, true, 0)
            show(mine) {
                loaded = result
                status = ""
            }
        }
    }

    private fun fetch(mine: Int, project: HostProject, api: HostApi, sha: String?, branch: String?, pushed: Boolean, ahead: Int) =
        background(getString(R.string.host_reading_from, project.provider.label), mine) {
            val requests = api.requests()
            var checks: List<CiCheck>? = null
            var problem: String? = null
            if (sha != null) {
                try {
                    checks = api.checks(sha)
                } catch (e: HostError) {
                    // A commit that was never pushed is unknown to the service.
                    problem = if (e.status == 404 || e.status == 422) getString(R.string.host_commit_not_pushed, project.provider.label) else e.message
                }
            }
            val result = Loaded(project, api, requests, checks, problem, branch, pushed, ahead)
            show(mine) {
                loaded = result
                status = ""
            }
        }

    private fun fail(message: String) {
        status = message
        render()
    }

    override fun render() {
        content.removeAllViews()
        if (status.isNotEmpty()) content.addView(muted(status))
        val now = loaded
        if (needsSettings) {
            action(getString(R.string.host_settings)) { startActivity(Intent(this, GitHostingActivity::class.java)) }
        } else {
            val name = chosen ?: now?.project?.path ?: getString(R.string.gh_choose_repo)
            action("$name  \u25BE") { pickRepo() }
            // Notifications belong to the account, so they need no repository.
            if (shownPage == 5) return noticesPage()
        }
        if (now == null) {
            if (!needsSettings && status != getString(R.string.host_loading)) action(getString(R.string.host_try_again)) { load() }
            return
        }
        val provider = now.project.provider
        if (shownPage >= 2) {
            val api = now.api as? GitHubApi ?: run {
                content.addView(muted(getString(R.string.gh_only_github)))
                return
            }
            when (shownPage) {
                2 -> issuesPage(api)
                3 -> runsPage(api)
                4 -> releasesPage(api)
            }
            return
        }

        if (shownPage == 1) {
            content.addView(sectionTitle(getString(R.string.host_ci_header)))
            val checks = now.checks
            when {
                now.checksProblem != null -> content.addView(muted(now.checksProblem))
                checks == null -> content.addView(muted(getString(R.string.host_no_commit_yet)))
                checks.isEmpty() -> content.addView(muted(getString(R.string.host_no_checks)))
                else -> {
                    content.addView(muted(getString(R.string.host_overall, CiCheck.overall(checks)?.words)))
                    for (c in checks) action("${mark(c.state)}  ${c.name}") { browse(c.url) }
                }
            }
            action(getString(R.string.host_refresh)) { load() }
            return
        }

        content.addView(sectionTitle(provider.requests.uppercase()))
        action(getString(R.string.host_new_request, provider.request)) { newRequest(now) }
        if (now.requests.isEmpty()) content.addView(muted(getString(R.string.host_none_open)))
        for (r in now.requests) {
            val draft = if (r.draft) getString(R.string.host_draft_prefix) else ""
            action("#${r.number}  $draft${r.title}") { open(now, r) }
        }
        if (now.requests.size >= HostApi.PAGE) content.addView(muted(getString(R.string.host_page_limit, HostApi.PAGE)))
        action(getString(R.string.host_refresh)) { load() }
    }

    private fun mark(state: CiState) = when (state) {
        CiState.PASSED -> "\u2713"
        CiState.FAILED -> "\u2717"
        CiState.RUNNING -> "\u25CF"
        CiState.SKIPPED -> "\u2013"
    }

    private fun action(label: String, run: () -> Unit) = content.addView(
        wide(label, run).apply { isAllCaps = false },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(0, dp(4), 0, dp(4)) },
    )

    /** One request with its CI, which is read when it is opened. */
    private fun open(now: Loaded, r: PullRequest) {
        status = getString(R.string.host_reading_request, r.number)
        render()
        val mine = generation
        background(getString(R.string.host_reading_a_request, now.project.provider.request), mine) {
            val checks = try {
                val list = if (r.sha.isEmpty()) emptyList() else now.api.checks(r.sha)
                if (list.isEmpty()) getString(R.string.host_no_checks) else list.joinToString("\n") { "${mark(it.state)}  ${it.name}: ${it.state.words}" }
            } catch (e: Exception) {
                ErrorLog.log(applicationContext, "Reading CI", e)
                getString(R.string.host_ci_read_failed, e.message)
            }
            show(mine) {
                status = ""
                val words = "${r.source} \u2192 ${r.target}\nby ${r.author}\n\n$checks\n\n${r.body.take(4000)}".trim()
                AppTheme.dialogBuilder(this)
                    .setTitle("#${r.number}  ${r.title}")
                    .setMessage(this@PullRequestsActivity.ui(words))
                    .setPositiveButton(getString(R.string.host_open_in_browser)) { _, _ -> browse(r.url) }
                    .setNeutralButton(getString(R.string.host_copy_link)) { _, _ -> GitUi.copy(this, "Link", r.url) }
                    .setNegativeButton(getString(R.string.common_close), null)
                    .show().also { AppTheme.styleDialog(it, this) }
            }
        }
    }

    private fun newRequest(now: Loaded) {
        val provider = now.project.provider
        if (chosen != null) return newRemoteRequest(now)
        val branch = now.branch ?: return GitUi.toast(this, getString(R.string.host_checkout_branch_first))
        if (!now.pushed) return GitUi.toast(this, getString(R.string.host_push_branch_first))
        val mine = generation
        repo.exec(GitCommands.lastMessage()) { last ->
            val message = (last as? GitResult.Ok)?.value?.takeIf { it.ok }?.out?.trim().orEmpty()
            background(getString(R.string.host_reading_default_branch), mine) {
                val target = now.api.defaultBranch()
                show(mine) {
                    val behind = if (now.ahead > 0) getString(R.string.host_ahead_warning, now.ahead) else ""
                    GitUi.ask(
                        this, getString(R.string.host_new_request_title, provider.request),
                        listOf(
                            Triple(getString(R.string.host_field_title), message.substringBefore('\n'), false),
                            Triple(getString(R.string.host_field_merge_into), target, false),
                            Triple(getString(R.string.host_field_description), message.substringAfter('\n', "").trim(), false),
                        ),
                        getString(R.string.common_create), message = getString(R.string.host_from_branch, branch, behind),
                    ) { v -> create(now, v[0].trim(), branch, v[1].trim(), v[2].trim()) }
                }
            }
        }
    }

    private fun newRemoteRequest(now: Loaded) {
        GitUi.ask(
            this, getString(R.string.host_new_request_title, now.project.provider.request),
            listOf(
                Triple(getString(R.string.gh_from_branch_field), "", false),
                Triple(getString(R.string.host_field_title), "", false),
                Triple(getString(R.string.host_field_merge_into), "main", false),
                Triple(getString(R.string.host_field_description), "", false),
            ),
            getString(R.string.common_create),
        ) { v -> create(now, v[1].trim(), v[0].trim(), v[2].trim(), v[3].trim()) }
    }

    // ------------------------------------------------------------------ GitHub pages

    private fun pickRepo() {
        val token = settings.token(Provider.GITHUB)
            ?: return GitUi.toast(this, getString(R.string.host_add_token, Provider.GITHUB.label, "github.com"))
        val api = GitHubApi(HostProject(Provider.GITHUB, "github.com", ""), token, HttpsHostHttp())
        val mine = generation
        GitUi.toast(this, getString(R.string.host_loading))
        background(getString(R.string.host_reading_from, Provider.GITHUB.label), mine) {
            val all = api.repositories()
            runOnUiThread { if (!isDestroyed && mine == generation) searchRepos(all) }
        }
    }

    private fun searchRepos(all: List<String>) {
        val builder = AppTheme.dialogBuilder(this)
        val search = EditText(builder.context).apply {
            hint = getString(R.string.gh_search)
            setSingleLine()
        }
        val matches = ArrayAdapter(builder.context, android.R.layout.simple_list_item_1, ArrayList(all))
        val list = ListView(builder.context).apply { adapter = matches }
        val column = LinearLayout(builder.context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
            addView(search)
            addView(list)
        }
        val dialog = builder.setView(column)
            .setNeutralButton(getString(R.string.gh_editor_remote)) { _, _ ->
                chosen = null
                load()
            }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show()
        AppTheme.styleDialog(dialog, this)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                matches.clear()
                matches.addAll(all.filter { it.contains(s.toString().trim(), ignoreCase = true) })
            }
        })
        list.setOnItemClickListener { _, _, position, _ ->
            chosen = matches.getItem(position)
            dialog.dismiss()
            load()
        }
    }

    /** Reads the list of [page] once, then draws it with [draw]. */
    private fun <T : Any> listed(page: Int, fetchList: () -> List<T>, draw: (List<T>) -> Unit) {
        val result = read[page]
        if (result == null) {
            content.addView(muted(getString(R.string.host_loading)))
            if (!reading.add(page)) return
            val mine = generation
            background(getString(R.string.host_reading_from, Provider.GITHUB.label), mine) {
                val got: Result<List<Any>> = runCatching { fetchList() }
                show(mine) {
                    read[page] = got
                    reading.remove(page)
                }
            }
            return
        }
        @Suppress("UNCHECKED_CAST")
        val items = result.getOrNull() as List<T>?
        when {
            items == null -> content.addView(muted(result.exceptionOrNull()?.message.orEmpty()))
            items.isEmpty() -> content.addView(muted(getString(R.string.gh_nothing)))
            else -> draw(items)
        }
        action(getString(R.string.host_refresh)) { load() }
    }

    /** A change on the service, after which everything is read again. */
    private fun change(work: () -> Unit) {
        val mine = generation
        background(getString(R.string.host_reading_from, Provider.GITHUB.label), mine) {
            work()
            show(mine) {
                GitUi.toast(this, getString(R.string.gh_done))
                load()
            }
        }
    }

    /** A dialog about one item, with at most two things to do besides closing it. */
    private fun detail(title: String, words: String, first: Pair<String, () -> Unit>, second: Pair<String, () -> Unit>? = null) {
        val builder = AppTheme.dialogBuilder(this)
            .setTitle(title)
            .setMessage(ui(words))
            .setPositiveButton(first.first) { _, _ -> first.second() }
            .setNegativeButton(getString(R.string.common_close), null)
        if (second != null) builder.setNeutralButton(second.first) { _, _ -> second.second() }
        AppTheme.styleDialog(builder.show(), this)
    }

    private fun issuesPage(api: GitHubApi) {
        action(getString(R.string.gh_new_issue)) {
            GitUi.ask(
                this, getString(R.string.gh_new_issue),
                listOf(Triple(getString(R.string.host_field_title), "", false), Triple(getString(R.string.host_field_description), "", false)),
                getString(R.string.common_create),
            ) { v -> if (v[0].isNotBlank()) change { api.createIssue(v[0].trim(), v[1].trim()) } }
        }
        listed(2, api::issues) { issues ->
            for (i in issues) action("#${i.number}  ${i.title}") { openIssue(api, i) }
        }
    }

    private fun openIssue(api: GitHubApi, i: Issue) {
        val words = "by ${i.author} \u00B7 ${i.comments} comments\n\n${i.body.take(4000)}".trim()
        detail("#${i.number}  ${i.title}", words, getString(R.string.gh_comment) to {
            GitUi.ask(
                this, getString(R.string.gh_comment), listOf(Triple(getString(R.string.gh_comment), "", false)),
                getString(R.string.gh_comment), multiline = true,
            ) { v -> if (v[0].isNotBlank()) change { api.comment(i.number, v[0].trim()) } }
        }, getString(R.string.gh_close_issue) to {
            GitUi.confirm(
                this, getString(R.string.gh_close_issue), getString(R.string.gh_close_confirm, i.number), getString(R.string.gh_close_issue),
            ) { change { api.closeIssue(i.number) } }
        })
    }

    private fun runsPage(api: GitHubApi) = listed(3, api::runs) { runs ->
        for (r in runs) action("${mark(r.state)}  ${r.title}\n${r.workflow} #${r.number} \u00B7 ${r.branch}") { openRun(api, r) }
    }

    private fun openRun(api: GitHubApi, r: Run) {
        val words = "${r.workflow} #${r.number}\n${r.branch}\n${r.state.words}"
        val again = when (r.state) {
            CiState.RUNNING -> getString(R.string.gh_cancel_run) to { change { api.runAction(r.id, "cancel") } }
            CiState.FAILED -> getString(R.string.gh_rerun_failed) to { change { api.runAction(r.id, "rerun-failed-jobs") } }
            else -> getString(R.string.gh_rerun) to { change { api.runAction(r.id, "rerun") } }
        }
        val look = if (r.state == CiState.FAILED) {
            getString(R.string.gh_failed_log) to { showLog(api, r) }
        } else {
            getString(R.string.host_open_in_browser) to { browse(r.url) }
        }
        detail(r.title, words, look, again)
    }

    private fun showLog(api: GitHubApi, r: Run) {
        val mine = generation
        GitUi.toast(this, getString(R.string.host_loading))
        background(getString(R.string.gh_failed_log), mine) {
            val log = api.failedLog(r.id).ifEmpty { getString(R.string.gh_no_failed_job) }
            runOnUiThread {
                if (isDestroyed || mine != generation) return@runOnUiThread
                detail(
                    getString(R.string.gh_failed_log), log,
                    getString(R.string.host_copy_link) to { GitUi.copy(this, "Link", r.url) },
                    getString(R.string.host_open_in_browser) to { browse(r.url) },
                )
            }
        }
    }

    private fun releasesPage(api: GitHubApi) {
        action(getString(R.string.gh_new_release)) {
            GitUi.ask(
                this, getString(R.string.gh_new_release),
                listOf(R.string.gh_tag, R.string.gh_name, R.string.gh_notes).map { Triple(getString(it), "", false) },
                getString(R.string.common_create),
            ) { v -> if (v[0].isNotBlank()) change { api.draftRelease(v[0].trim(), v[1].trim(), v[2].trim()) } }
        }
        listed(4, api::releases) { releases ->
            for (r in releases) {
                val kind = when {
                    r.draft -> " \u00B7 ${getString(R.string.gh_draft)}"
                    r.prerelease -> " \u00B7 ${getString(R.string.gh_prerelease)}"
                    else -> ""
                }
                action("${r.tag}$kind") {
                    val files = if (r.assets.isEmpty()) null else getString(R.string.gh_files) to {
                        GitUi.choose(this, r.tag, r.assets.map { it.first }) { browse(r.assets[it].second) }
                    }
                    detail(r.name.ifEmpty { r.tag }, r.notes.take(4000), getString(R.string.host_open_in_browser) to { browse(r.url) }, files)
                }
            }
        }
    }

    private fun noticesPage() {
        val token = settings.token(Provider.GITHUB)
        if (token == null) {
            content.addView(muted(getString(R.string.host_add_token, Provider.GITHUB.label, "github.com")))
            return
        }
        val api = GitHubApi(HostProject(Provider.GITHUB, "github.com", ""), token, HttpsHostHttp())
        listed(5, api::notifications) { notices ->
            for (n in notices) action("${n.title}\n${n.repo} \u00B7 ${n.reason}") {
                detail(
                    n.title, "${n.repo}\n${n.reason}",
                    getString(R.string.host_open_in_browser) to { browse(n.url) },
                    getString(R.string.gh_mark_read) to { change { api.markRead(n.id) } },
                )
            }
        }
    }

    private fun create(now: Loaded, title: String, source: String, target: String, description: String) {
        if (title.isEmpty() || target.isEmpty()) return GitUi.toast(this, getString(R.string.host_title_and_target_needed))
        if (source == target) return GitUi.toast(this, getString(R.string.host_same_target_branch))
        status = getString(R.string.host_creating)
        render()
        val mine = generation
        background(getString(R.string.host_creating_a_request, now.project.provider.request), mine) {
            val made = now.api.create(title, source, target, description)
            show(mine) {
                GitUi.toast(this, getString(R.string.host_created, made.number))
                load()
            }
        }
    }

    private fun browse(url: String) {
        // Only web pages: the address comes from the service and is not trusted to start anything else.
        if (!url.startsWith("https://")) return GitUi.toast(this, getString(R.string.host_no_page))
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            ErrorLog.log(applicationContext, "Opening a page", e)
            GitUi.toast(this, getString(R.string.host_no_browser))
        }
    }

    private fun show(mine: Int, update: () -> Unit) = runOnUiThread {
        if (isDestroyed || mine != generation) return@runOnUiThread
        update()
        render()
    }

    private fun background(what: String, mine: Int, work: () -> Unit) {
        Thread({
            try {
                work()
            } catch (e: Exception) {
                ErrorLog.log(applicationContext, what, e)
                show(mine) { status = getString(R.string.host_op_failed, what, e.message) }
            }
        }, "hosting").apply { isDaemon = true }.start()
    }

    companion object {
        private const val EXTRA_CWD = "cwd"

        fun open(context: Context, cwd: String) =
            context.startActivity(Intent(context, PullRequestsActivity::class.java).putExtra(EXTRA_CWD, cwd))
    }
}
