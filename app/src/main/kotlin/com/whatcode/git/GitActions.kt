package com.whatcode.git

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.ui.AppTheme

/**
 * What the git screens do with a repository, with the same answers everywhere: a failure shows git's own words, a
 * commit asks who you are when git does not know, a push or pull shows its progress and asks for a login when the
 * remote wants one. [changed] is called after something worked, so the screen can look again.
 */
class GitActions(private val activity: Activity, val repo: GitRepo, private val changed: () -> Unit) {

    private fun alive() = !activity.isFinishing && !activity.isDestroyed

    /** What the person picked to compare other things with: the folder, the revision and the name to show. */
    private object Compare {
        var cwd = ""
        var rev = ""
        var label = ""
    }

    /** The entries that compare [rev] with another commit, branch or tag picked before. */
    fun compareItems(rev: String, label: String, items: MutableList<String>, acts: MutableList<() -> Unit>) {
        if (Compare.cwd == repo.cwd && Compare.rev.isNotEmpty() && Compare.rev != rev) {
            val from = Compare.rev
            items.add("Compare with ${Compare.label}")
            acts.add { GitDiffActivity.open(activity, repo.cwd, GitDiffActivity.Kind.BETWEEN, null, a = from, b = rev) }
        }
        items.add("Select to compare")
        acts.add {
            Compare.cwd = repo.cwd
            Compare.rev = rev
            Compare.label = label
            GitUi.toast(activity, "Now open another commit, branch or tag and choose Compare with $label")
        }
    }

    /**
     * Runs a change. On success [then] is called (and the screen refreshed); on failure git's message is shown. With
     * [mayConflict] a stop at a conflict, which is part of a merge and not a mistake, is told in plain words.
     */
    fun run(title: String, args: List<String>, stdin: String = "", mayConflict: Boolean = false, then: () -> Unit = {}) {
        repo.change(args, GitRunOptions(stdin = stdin)) { err ->
            if (!alive()) return@change
            if (err == null) {
                changed()
                then()
            } else {
                if (mayConflict && GitUi.stoppedAtConflict(err)) {
                    GitUi.showMessage(activity, "$title stopped at a conflict", "Open the Git panel to settle the conflicts, then continue.\n\n$err")
                } else {
                    GitUi.showMessage(activity, "$title failed", err)
                }
                changed()
            }
        }
    }

    /** Runs several changes one after the other and stops at the first that fails. */
    fun runAll(title: String, steps: List<List<String>>, then: () -> Unit = {}) {
        fun next(i: Int) {
            if (i >= steps.size) {
                changed()
                then()
                return
            }
            repo.change(steps[i]) { err ->
                if (!alive()) return@change
                if (err != null) {
                    GitUi.showMessage(activity, "$title failed", err)
                    changed()
                } else {
                    next(i + 1)
                }
            }
        }
        next(0)
    }

    // ------------------------------------------------------------------ commit

    fun commit(message: String, amend: Boolean, signoff: Boolean, all: Boolean, then: () -> Unit) {
        val args = GitCommands.commit(amend = amend, signoff = signoff, all = all)
        repo.change(args, GitRunOptions(stdin = message)) { err ->
            if (!alive()) return@change
            when {
                err == null -> {
                    changed()
                    then()
                }
                GitUi.needsIdentity(err) -> askIdentity { commit(message, amend, signoff, all, then) }
                else -> GitUi.showMessage(activity, "Commit failed", err)
            }
        }
    }

    /** Takes the newest commit back off the branch and leaves its changes staged. */
    fun undoLastCommit() {
        repo.query(GitCommands.log(1, 0, all = false), parse = { GitParse.log(it, repo.remoteNames) }) { r ->
            if (!alive()) return@query
            val last = (r as? GitResult.Ok)?.value?.firstOrNull()
            when {
                last == null -> GitUi.showMessage(activity, "Nothing to undo", "There is no commit yet.")
                last.parents.isEmpty() -> GitUi.showMessage(activity, "Cannot undo", "This is the first commit, so there is nothing to go back to.")
                last.isMerge -> GitUi.showMessage(activity, "Cannot undo", "The last commit is a merge. Use Reset to here on an older commit if you mean to remove it.")
                else -> repo.status { s ->
                    if (!alive()) return@status
                    val status = (s as? GitResult.Ok)?.value
                    val pushed = status?.upstream != null && status.ahead == 0
                    val warning = if (pushed) "\n\nThis commit is already on the remote, so pushing again will need a force push." else ""
                    GitUi.confirm(activity, "Undo last commit?", "\u201C${last.subject}\u201D is removed and its changes stay staged.$warning", "Undo") {
                        run("Undo commit", GitCommands.reset("soft", last.parents[0]))
                    }
                }
            }
        }
    }

    /** Asks for the name and e-mail that go on commits and keeps them in git's global settings. */
    fun askIdentity(then: () -> Unit) {
        repo.exec(GitCommands.getConfig("user.name")) { n ->
            repo.exec(GitCommands.getConfig("user.email")) { m ->
                val name = (n as? GitResult.Ok)?.value?.out?.trim().orEmpty()
                val mail = (m as? GitResult.Ok)?.value?.out?.trim().orEmpty()
                GitUi.ask(
                    activity, "Who are you?",
                    listOf(Triple("Name", name, false), Triple("E-mail", mail, false)), "Save",
                    message = "Git puts a name and an e-mail on every commit. They are kept in git's settings in Termux.",
                ) { v ->
                    val newName = v[0].trim()
                    val newMail = v[1].trim()
                    if (newName.isEmpty() || newMail.isEmpty()) {
                        GitUi.toast(activity, "Both are needed")
                        return@ask
                    }
                    repo.change(GitCommands.setConfig("user.name", newName)) { e1 ->
                        if (e1 != null) return@change GitUi.showMessage(activity, "Could not save", e1)
                        repo.change(GitCommands.setConfig("user.email", newMail)) { e2 ->
                            if (e2 != null) GitUi.showMessage(activity, "Could not save", e2) else then()
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ branches

    /** Asks for a name and makes that branch from HEAD (or [start]) and switches to it. */
    fun newBranch(start: String? = null) {
        GitUi.ask(activity, "New branch", listOf(Triple("Name", "", false)), "Create and switch") { v ->
            val n = v[0].trim()
            if (!GitCommands.validRefName(n)) GitUi.toast(activity, "That is not a valid branch name")
            else run("New branch", GitCommands.createBranch(n, start))
        }
    }

    /** What can be done with a branch, in a menu. [currentTitle] is where HEAD is, for the words of merge and rebase. */
    fun branchMenu(b: GitBranch, currentTitle: String) {
        val items = arrayListOf<String>()
        val acts = arrayListOf<() -> Unit>()
        if (!b.current) {
            items.add("Switch to it")
            acts.add { run("Switch", if (b.remote) GitCommands.switchTrack(b.name) else GitCommands.switchTo(b.name)) }
            items.add("Merge it into $currentTitle")
            acts.add { run("Merge", GitCommands.merge(b.name), mayConflict = true) }
            items.add("Rebase $currentTitle onto it")
            acts.add { run("Rebase", GitCommands.rebase(b.name), mayConflict = true) }
            items.add("Branch from it…")
            acts.add { newBranch(b.name) }
            items.add("Compare with HEAD")
            acts.add { GitDiffActivity.open(activity, repo.cwd, GitDiffActivity.Kind.BETWEEN, null, a = "HEAD", b = b.name) }
        }
        compareItems(b.name, b.name, items, acts)
        if (!b.remote) {
            if (!b.current) {
                items.add("Delete")
                acts.add {
                    GitUi.confirm(activity, "Delete ${b.name}?", "Commits only on this branch can be lost.", "Delete", danger = true) {
                        run("Delete", GitCommands.deleteBranch(b.name, force = true))
                    }
                }
            }
            items.add("Rename…")
            acts.add {
                GitUi.ask(activity, "Rename branch", listOf(Triple("New name", b.name, false)), "Rename") { v ->
                    val n = v[0].trim()
                    if (!GitCommands.validRefName(n)) GitUi.toast(activity, "That is not a valid branch name")
                    else run("Rename", GitCommands.renameBranch(b.name, n))
                }
            }
        } else {
            items.add("Delete on the remote")
            acts.add {
                GitUi.confirm(activity, "Delete ${b.shortName} on ${b.remoteName}?", "The branch is removed from the remote repository.", "Delete", danger = true) {
                    network("Deleting", GitCommands.deleteRemoteBranch(b.remoteName, b.shortName))
                }
            }
        }
        items.add("Show its history")
        acts.add { GitScreenActivity.open(activity, repo.cwd, GitScreenActivity.Tab.HISTORY, rev = b.name) }
        items.add("Copy the name")
        acts.add { GitUi.copy(activity, "branch", b.name) }
        GitUi.choose(activity, b.name, items) { k -> acts[k]() }
    }

    /** What can be done with a commit: the usual things first, the rest behind More. */
    fun commitMenu(c: GitCommit, open: (() -> Unit)? = null) {
        val items = arrayListOf<CharSequence>()
        val acts = arrayListOf<() -> Unit>()
        if (open != null) {
            items.add("Open")
            acts.add(open)
        }
        items.add("Branch from here\u2026")
        acts.add { newBranch(c.hash) }
        items.add("Reset to here\u2026")
        acts.add { resetTo(c) }
        val blocked = editBlocked()
        val edit = "Edit the commits after this\u2026"
        if (blocked == null) {
            items.add(edit)
            acts.add { GitRebaseActivity.open(activity, repo.cwd, c.hash) }
        } else {
            // Greyed rather than hidden, so that tapping it says why.
            items.add(SpannableString(edit).apply {
                setSpan(ForegroundColorSpan(AppTheme.palette(activity).muted), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            })
            acts.add { GitUi.showMessage(activity, "Cannot edit commits here", blocked) }
        }
        items.add("More\u2026")
        acts.add { moreForCommit(c) }
        GitUi.choose(activity, c.short + "  " + c.subject.take(40), items) { k -> acts[k]() }
    }

    /** Why commits cannot be edited in this folder, or null when they can. */
    private fun editBlocked(): String? =
        if (GitAccess.appCanReach(repo.cwd)) null
        else "Editing commits works only in folders WhatCode can open itself. It cannot open this one, for example because it is inside Termux's private storage."

    /** Asks for the oldest commit to change, then opens the editor on it and everything newer. */
    fun editCommits() {
        editBlocked()?.let { return GitUi.showMessage(activity, "Cannot edit commits here", it) }
        val names = repo.remoteNames
        repo.query(GitCommands.log(101, 0, all = false), parse = { GitParse.log(it, names) }) { r ->
            when (r) {
                is GitResult.Failed -> GitUi.showMessage(activity, "Cannot edit commits", r.failure.words())
                is GitResult.Ok -> {
                    val list = RebasePlan.editable(r.value)
                    if (list.isEmpty()) {
                        GitUi.showMessage(activity, "Cannot edit commits", "There is nothing to edit: the newest commit is a merge or the first commit.")
                    } else {
                        GitUi.choose(activity, "Oldest commit to edit", list.map { it.short + "  " + it.subject.take(50) }) { i ->
                            GitRebaseActivity.open(activity, repo.cwd, list[i].parents.single())
                        }
                    }
                }
            }
        }
    }

    private fun moreForCommit(c: GitCommit) {
        val items = arrayListOf<String>()
        val acts = arrayListOf<() -> Unit>()
        items.add("Show all its changes")
        acts.add { GitDiffActivity.open(activity, repo.cwd, GitDiffActivity.Kind.COMMIT, null, a = c.hash) }
        items.add("Check out (detached)")
        acts.add { run("Check out", GitCommands.detach(c.hash)) }
        items.add("Cherry-pick")
        acts.add { run("Cherry-pick", GitCommands.cherryPick(c.hash), mayConflict = true) }
        items.add("Revert")
        acts.add { run("Revert", GitCommands.revert(c.hash), mayConflict = true) }
        items.add("New tag here\u2026")
        acts.add {
            GitUi.ask(activity, "New tag", listOf(Triple("Name", "", false), Triple("Message (makes an annotated tag)", "", false)), "Tag") { v ->
                val n = v[0].trim()
                if (!GitCommands.validRefName(n)) GitUi.toast(activity, "That is not a valid tag name")
                else run("Tag", GitCommands.tag(n, c.hash, v[1].trim().ifEmpty { null }))
            }
        }
        items.add("Move a branch here\u2026")
        acts.add {
            repo.branches { r ->
                val local = (r as? GitResult.Ok)?.value?.filter { !it.remote } ?: return@branches
                GitUi.choose(activity, "Move which branch?", local.map { it.name }) { i -> moveBranch(local[i].name, local[i].current, c) }
            }
        }
        items.add("Compare with the working tree")
        acts.add { GitDiffActivity.open(activity, repo.cwd, GitDiffActivity.Kind.BETWEEN, null, a = c.hash, b = "") }
        items.add("Compare with HEAD")
        acts.add { GitDiffActivity.open(activity, repo.cwd, GitDiffActivity.Kind.BETWEEN, null, a = c.hash, b = "HEAD") }
        compareItems(c.hash, c.short, items, acts)
        items.add("Copy the hash")
        acts.add { GitUi.copy(activity, "hash", c.hash) }
        GitUi.choose(activity, c.short, items) { k -> acts[k]() }
    }

    private fun resetTo(c: GitCommit) {
        GitUi.choose(activity, "Reset to ${c.short}", listOf("Soft: keep the changes staged", "Mixed: keep the changes, unstaged", "Hard: throw the changes away")) { i ->
            val mode = listOf("soft", "mixed", "hard")[i]
            if (mode == "hard") {
                GitUi.confirm(activity, "Hard reset?", "Every change that is not committed is lost, and commits after ${c.short} leave the branch (the reflog still has them).", "Reset", danger = true) {
                    run("Reset", GitCommands.reset(mode, c.hash))
                }
            } else {
                run("Reset", GitCommands.reset(mode, c.hash))
            }
        }
    }

    /** A branch's head moved to [c]: the checked out one is reset, any other is only pointed there. */
    fun moveBranch(name: String, current: Boolean, c: GitCommit) {
        if (current) return resetTo(c)
        GitUi.confirm(activity, "Move $name to ${c.short}?", "Commits only on $name can be left behind. The reflog keeps them.", "Move", danger = true) {
            run("Move", GitCommands.moveBranch(name, c.hash))
        }
    }

    // ------------------------------------------------------------------ network

    /** Remembered only while the app runs: a login the person typed. */
    private object Logins {
        var user = ""
        var pass = ""
    }

    /**
     * Runs a command that talks to a remote, with its progress in a dialog that can be cancelled. When the remote
     * asks for a login the person is asked for it, and the command runs again.
     */
    fun network(title: String, args: List<String>, then: () -> Unit = {}) = networkWith(title, args, Logins.user, Logins.pass, then)

    private fun networkWith(title: String, args: List<String>, user: String, pass: String, then: () -> Unit) {
        if (!alive()) return
        val p = AppTheme.palette(activity)
        val log = TextView(activity).apply {
            setTextColor(p.muted)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            text = "Working…"
            setPadding(GitUi.dp(activity, 20), GitUi.dp(activity, 8), GitUi.dp(activity, 20), GitUi.dp(activity, 8))
        }
        val scroll = ScrollView(activity).apply { addView(log) }
        val box = LinearLayout(activity).apply { addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, GitUi.dp(activity, 140))) }
        val dialog: AlertDialog = AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("Cancel") { _, _ -> GitHub.cancelNetwork() }
            .show()
        AppTheme.styleDialog(dialog, activity)
        val shown = StringBuilder()
        repo.exec(args, GitRunOptions(stream = true, user = user, pass = pass), onLog = { text ->
            // Progress comes with carriage returns that redraw one line; keep the last version of it.
            shown.append(text.replace("\r\n", "\n"))
            val lines = shown.toString().split('\n').map { it.substringAfterLast('\r') }.filter { it.isNotBlank() }
            log.text = lines.takeLast(40).joinToString("\n")
            scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
        }) { r ->
            if (alive() && dialog.isShowing) dialog.dismiss()
            if (!alive()) return@exec
            val message: String? = when (r) {
                is GitResult.Failed -> if (r.failure.code == "cancelled") "" else r.failure.words()
                // A pull tells of a conflict on its normal output, after its progress on the other one.
                is GitResult.Ok -> if (r.value.ok) null else listOf(r.value.err, r.value.out).filter { it.isNotBlank() }
                    .joinToString("\n").trim().ifEmpty { r.value.message() }
            }
            when {
                message == null -> {
                    changed()
                    then()
                }
                message.isEmpty() -> changed()
                GitUi.needsLogin(message) -> askLogin(title, args, user, then)
                GitSync.canPullAndPush(args) && GitSync.pushRejected(message) -> {
                    changed()
                    GitUi.confirm(
                        activity, "The remote has newer commits",
                        "Your push was refused because someone else pushed first. Pull their commits, put yours on top and push again?",
                        "Pull and push",
                    ) {
                        networkWith("Pulling", GitCommands.pull("rebase"), user, pass) { networkWith(title, args, user, pass, then) }
                    }
                }
                else -> {
                    val conflict = GitUi.stoppedAtConflict(message)
                    GitUi.showMessage(activity, if (conflict) "$title stopped at a conflict" else "$title failed", message)
                    changed()
                }
            }
        }
    }

    private fun askLogin(title: String, args: List<String>, user: String, then: () -> Unit) {
        GitUi.ask(
            activity, "Log in to the remote",
            listOf(Triple("User name", user, false), Triple("Password or access token", "", true)), "Log in",
            message = "The remote asked for a login. Most services want an access token in place of the password. It is kept only while the app is open.",
        ) { v ->
            Logins.user = v[0].trim()
            Logins.pass = v[1]
            networkWith(title, args, Logins.user, Logins.pass, then)
        }
    }
}
