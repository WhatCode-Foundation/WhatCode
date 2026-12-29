package com.whatcode.hosting

import com.whatcode.tools.Tool
import com.whatcode.tools.ToolFrame
import com.whatcode.tools.Tools
import com.whatcode.ui.ui
import android.content.Context
import android.content.Intent
import android.net.Uri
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

    /** 0 is the pull requests, 1 the current commit's checks. */
    private var shownPage = 0

    override fun makeFrame() = ToolFrame(this, Tool.CI, listOf(R.string.ci_page_requests, R.string.ci_page_checks), { shownPage }, {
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
        needsSettings = !settings.enabled
        status = if (needsSettings) getString(R.string.host_switched_off) else getString(R.string.host_loading)
        render()
        if (needsSettings) return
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
        if (needsSettings) action(getString(R.string.host_settings)) { startActivity(Intent(this, GitHostingActivity::class.java)) }
        if (now == null) {
            if (!needsSettings && status != getString(R.string.host_loading)) action(getString(R.string.host_try_again)) { load() }
            return
        }
        val provider = now.project.provider
        content.addView(muted("${now.project.host}/${now.project.path}"))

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
