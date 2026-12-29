package com.whatcode.hosting

import com.whatcode.lsp.Json

internal class GitHubApi(project: HostProject, token: String, private val web: HostHttp) : HostApi(project, web) {

    override val base = "https://api.github.com/repos/${project.path}"

    override val headers = mapOf(
        "Authorization" to "Bearer $token",
        "Accept" to "application/vnd.github+json",
        "X-GitHub-Api-Version" to "2022-11-28",
        "User-Agent" to "WhatCode",
    )

    override fun defaultBranch(): String = text(map(get(""))["default_branch"])

    override fun requests(): List<PullRequest> = maps(get("/pulls?state=open&per_page=$PAGE")).map(::read)

    override fun create(title: String, source: String, target: String, description: String): PullRequest =
        read(map(post("/pulls", mapOf("title" to title, "head" to source, "base" to target, "body" to description))))

    /** GitHub has two kinds: check runs (Actions and apps) and the older commit statuses. */
    override fun checks(sha: String): List<CiCheck> {
        val at = "/commits/${encode(sha)}"
        // Some tokens may not read check runs; the statuses can still be shown.
        var refused: HostError? = null
        val runs = try {
            maps(map(get("$at/check-runs?per_page=100"))["check_runs"]).map {
                CiCheck(text(it["name"]), runState(text(it["status"]), text(it["conclusion"])), text(it["html_url"]))
            }
        } catch (e: HostError) {
            if (e.status != 403) throw e
            refused = e
            emptyList()
        }
        val statuses = maps(map(get("$at/status?per_page=100"))["statuses"]).map {
            CiCheck(text(it["context"]), statusState(text(it["state"])), text(it["target_url"]))
        }
        if (runs.isEmpty() && statuses.isEmpty()) refused?.let { throw it }
        return runs + statuses
    }

    private val root = "https://api.github.com"

    fun repositories(): List<String> = (1..3).asSequence()
        .map { maps(call("GET", "$root/user/repos?per_page=100&sort=pushed&page=$it", null)) }
        .takeWhile { it.isNotEmpty() }.flatten().map { text(it["full_name"]) }.toList()

    /** Open issues; the service lists pull requests among them, which are left out. */
    fun issues(): List<Issue> = maps(get("/issues?state=open&per_page=$PAGE")).filter { it["pull_request"] == null }.map {
        Issue(number(it["number"]), text(it["title"]), text(map(it["user"])["login"]), number(it["comments"]), text(it["html_url"]), text(it["body"]))
    }

    fun createIssue(title: String, body: String) {
        post("/issues", mapOf("title" to title, "body" to body))
    }

    fun comment(issue: Long, body: String) {
        post("/issues/$issue/comments", mapOf("body" to body))
    }

    fun closeIssue(issue: Long) {
        call("PATCH", "$base/issues/$issue", Json.write(mapOf("state" to "closed")))
    }

    fun runs(): List<Run> = maps(map(get("/actions/runs?per_page=30"))["workflow_runs"]).map {
        Run(
            number(it["id"]), text(it["name"]), text(it["display_title"]), text(it["head_branch"]), number(it["run_number"]),
            runState(text(it["status"]), text(it["conclusion"])), text(it["html_url"]),
        )
    }

    /** [what] is rerun, rerun-failed-jobs or cancel. */
    fun runAction(run: Long, what: String) {
        call("POST", "$base/actions/runs/$run/$what", null, mayBeEmpty = true)
    }

    /** The end of the log of the first failed job of [run]. */
    fun failedLog(run: Long): String {
        val job = maps(map(get("/actions/runs/$run/jobs?per_page=50"))["jobs"]).firstOrNull { it["conclusion"] == "failure" }
            ?: return ""
        // The log is at a signed address elsewhere, which is asked without the token.
        val moved = web.send(HostRequest("GET", "$base/actions/jobs/${number(job["id"])}/logs", headers))
        val log = moved.location?.let { web.send(HostRequest("GET", it, emptyMap())) } ?: moved
        if (log.status !in 200..299) throw HostError(log.status, "The log could not be read.")
        return log.body.takeLast(6000)
    }

    fun releases(): List<Release> = maps(get("/releases?per_page=20")).map { r ->
        Release(
            text(r["tag_name"]), text(r["name"]), text(r["body"]), r["draft"] == true, r["prerelease"] == true, text(r["html_url"]),
            maps(r["assets"]).map { text(it["name"]) to text(it["browser_download_url"]) },
        )
    }

    /** Always a draft, so that nothing is made public before it was looked at. */
    fun draftRelease(tag: String, name: String, notes: String) {
        post("/releases", mapOf("tag_name" to tag, "name" to name, "body" to notes, "draft" to true))
    }

    fun notifications(): List<Notice> = maps(call("GET", "$root/notifications?per_page=$PAGE", null)).map {
        val subject = map(it["subject"])
        val repo = text(map(it["repository"])["full_name"])
        val number = text(subject["url"]).substringAfterLast('/')
        val page = when (text(subject["type"])) {
            "Issue" -> "/issues/$number"
            "PullRequest" -> "/pull/$number"
            else -> ""
        }
        Notice(text(it["id"]), text(subject["title"]), repo, text(it["reason"]).replace('_', ' '), "https://github.com/$repo$page")
    }

    fun markRead(thread: String) {
        call("PATCH", "$root/notifications/threads/$thread", null, mayBeEmpty = true)
    }

    private fun runState(status: String, conclusion: String): CiState = when {
        status != "completed" -> CiState.RUNNING
        conclusion == "success" -> CiState.PASSED
        conclusion == "skipped" || conclusion == "neutral" -> CiState.SKIPPED
        else -> CiState.FAILED
    }

    private fun statusState(state: String): CiState = when (state) {
        "success" -> CiState.PASSED
        "pending" -> CiState.RUNNING
        else -> CiState.FAILED
    }

    private fun read(m: Map<*, *>) = PullRequest(
        number(m["number"]), text(m["title"]), text(map(m["user"])["login"]), text(map(m["head"])["ref"]),
        text(map(m["base"])["ref"]), text(map(m["head"])["sha"]), m["draft"] == true, text(m["html_url"]), text(m["body"]),
    )
}

data class Issue(val number: Long, val title: String, val author: String, val comments: Long, val url: String, val body: String)

data class Run(val id: Long, val workflow: String, val title: String, val branch: String, val number: Long, val state: CiState, val url: String)

data class Release(
    val tag: String, val name: String, val notes: String, val draft: Boolean, val prerelease: Boolean, val url: String,
    /** Name and address of each file. */
    val assets: List<Pair<String, String>>,
)

data class Notice(val id: String, val title: String, val repo: String, val reason: String, val url: String)
