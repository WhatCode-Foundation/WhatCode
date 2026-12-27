package com.whatcode.git

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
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
            items.add(activity.getString(R.string.git_compare_with, Compare.label))
            acts.add { GitDiffActivity.open(activity, repo.cwd, GitDiffActivity.Kind.BETWEEN, null, a = from, b = rev) }
        }
        items.add(activity.getString(R.string.git_select_to_compare))
        acts.add {
            Compare.cwd = repo.cwd
            Compare.rev = rev
            Compare.label = label
            GitUi.toast(activity, activity.getString(R.string.git_compare_selected_toast, label))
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
                    GitUi.showMessage(activity, activity.getString(R.string.git_stopped_at_conflict, title), activity.getString(R.string.git_conflict_guidance, err))
                } else {
                    GitUi.showMessage(activity, activity.getString(R.string.git_action_failed, title), err)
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
                    GitUi.showMessage(activity, activity.getString(R.string.git_action_failed, title), err)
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
                else -> GitUi.showMessage(activity, activity.getString(R.string.git_commit_failed), err)
            }
        }
    }

    /** Takes the newest commit back off the branch and leaves its changes staged. */
    fun undoLastCommit() {
        repo.query(GitCommands.log(1, 0, all = false), parse = { GitParse.log(it, repo.remoteNames) }) { r ->
            if (!alive()) return@query
            val last = (r as? GitResult.Ok)?.value?.firstOrNull()
            when {
                last == null -> GitUi.showMessage(activity, activity.getString(R.string.git_nothing_to_undo), activity.getString(R.string.git_no_commit_yet))
                last.parents.isEmpty() -> GitUi.showMessage(activity, activity.getString(R.string.git_cannot_undo), activity.getString(R.string.git_first_commit_undo))
                last.isMerge -> GitUi.showMessage(activity, activity.getString(R.string.git_cannot_undo), activity.getString(R.string.git_merge_commit_undo))
                else -> repo.status { s ->
                    if (!alive()) return@status
                    val status = (s as? GitResult.Ok)?.value
                    val pushed = status?.upstream != null && status.ahead == 0
                    val warning = if (pushed) activity.getString(R.string.git_undo_pushed_warning) else ""
                    GitUi.confirm(activity, activity.getString(R.string.git_undo_last_commit_title), activity.getString(R.string.git_undo_last_commit_message, last.subject, warning), activity.getString(R.string.git_undo)) {
                        run(activity.getString(R.string.git_undo_commit), GitCommands.reset("soft", last.parents[0]))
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
                    activity, activity.getString(R.string.git_identity_title),
                    listOf(Triple(activity.getString(R.string.git_identity_name), name, false), Triple(activity.getString(R.string.git_identity_email), mail, false)), activity.getString(R.string.common_save),
                    message = activity.getString(R.string.git_identity_message),
                ) { v ->
                    val newName = v[0].trim()
                    val newMail = v[1].trim()
                    if (newName.isEmpty() || newMail.isEmpty()) {
                        GitUi.toast(activity, activity.getString(R.string.git_both_needed))
                        return@ask
                    }
                    repo.change(GitCommands.setConfig("user.name", newName)) { e1 ->
                        if (e1 != null) return@change GitUi.showMessage(activity, activity.getString(R.string.git_could_not_save), e1)
                        repo.change(GitCommands.setConfig("user.email", newMail)) { e2 ->
                            if (e2 != null) GitUi.showMessage(activity, activity.getString(R.string.git_could_not_save), e2) else then()
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ branches

    /** Asks for a name and makes that branch from HEAD (or [start]) and switches to it. */
    fun newBranch(start: String? = null) {
        GitUi.ask(activity, activity.getString(R.string.git_new_branch), listOf(Triple(activity.getString(R.string.git_identity_name), "", false)), activity.getString(R.string.git_create_and_switch)) { v ->
            val n = v[0].trim()
            if (!GitCommands.validRefName(n)) GitUi.toast(activity, activity.getString(R.string.git_invalid_branch_name))
            else run(activity.getString(R.string.git_new_branch), GitCommands.createBranch(n, start))
        }
    }

    /** What can be done with a branch, in a menu. [currentTitle] is where HEAD is, for the words of merge and rebase. */
    fun branchMenu(b: GitBranch, currentTitle: String) {
        val items = arrayListOf<String>()
        val acts = arrayListOf<() -> Unit>()
        if (!b.current) {
            items.add(activity.getString(R.string.git_switch_to_it))
            acts.add { run(activity.getString(R.string.git_switch), if (b.remote) GitCommands.switchTrack(b.name) else GitCommands.switchTo(b.name)) }
            items.add(activity.getString(R.string.git_merge_into, currentTitle))
            acts.add { run(activity.getString(R.string.git_merge), GitCommands.merge(b.name), mayConflict = true) }
            items.add(activity.getString(R.string.git_rebase_onto, currentTitle))
            acts.add { run(activity.getString(R.string.git_rebase), GitCommands.rebase(b.name), mayConflict = true) }
            items.add(activity.getString(R.string.git_branch_from_it))
            acts.add { newBranch(b.name) }
            items.add(activity.getString(R.string.git_compare_with_head))
            acts.add { GitDiffActivity.open(activity, repo.cwd, GitDiffActivity.Kind.BETWEEN, null, a = "HEAD", b = b.name) }
        }
        compareItems(b.name, b.name, items, acts)
        if (!b.remote) {
            if (!b.current) {
                items.add(activity.getString(R.string.common_delete))
                acts.add {
                    GitUi.confirm(activity, activity.getString(R.string.git_delete_branch_title, b.name), activity.getString(R.string.git_delete_branch_message), activity.getString(R.string.common_delete), danger = true) {
                        run(activity.getString(R.string.common_delete), GitCommands.deleteBranch(b.name, force = true))
                    }
                }
            }
            items.add(activity.getString(R.string.git_rename_ellipsis))
            acts.add {
                GitUi.ask(activity, activity.getString(R.string.git_rename_branch), listOf(Triple(activity.getString(R.string.git_new_name), b.name, false)), activity.getString(R.string.common_rename)) { v ->
                    val n = v[0].trim()
                    if (!GitCommands.validRefName(n)) GitUi.toast(activity, activity.getString(R.string.git_invalid_branch_name))
                    else run(activity.getString(R.string.common_rename), GitCommands.renameBranch(b.name, n))
                }
            }
        } else {
            items.add(activity.getString(R.string.git_delete_on_remote))
            acts.add {
                GitUi.confirm(activity, activity.getString(R.string.git_delete_remote_branch_title, b.shortName, b.remoteName), activity.getString(R.string.git_delete_remote_branch_message), activity.getString(R.string.common_delete), danger = true) {
                    network(activity.getString(R.string.git_deleting), GitCommands.deleteRemoteBranch(b.remoteName, b.shortName))
                }
            }
        }
        items.add(activity.getString(R.string.git_show_history))
        acts.add { GitScreenActivity.open(activity, repo.cwd, GitScreenActivity.Tab.HISTORY, rev = b.name) }
        items.add(activity.getString(R.string.git_copy_name))
        acts.add { GitUi.copy(activity, "branch", b.name) }
        GitUi.choose(activity, b.name, items) { k -> acts[k]() }
    }

    /** What can be done with a commit: the usual things first, the rest behind More. */
    fun commitMenu(c: GitCommit, open: (() -> Unit)? = null) {
        val items = arrayListOf<CharSequence>()
        val acts = arrayListOf<() -> Unit>()
        if (open != null) {
            items.add(activity.getString(R.string.common_open))
            acts.add(open)
        }
        items.add(activity.getString(R.string.git_branch_from_here))
        acts.add { newBranch(c.hash) }
        items.add(activity.getString(R.string.git_reset_to_here))
        acts.add { resetTo(c) }
        items.add(activity.getString(R.string.git_edit_commits_after))
        acts.add { GitRebaseActivity.open(activity, repo.cwd, c.hash) }
        items.add(activity.getString(R.string.git_more_ellipsis))
        acts.add { moreForCommit(c) }
        GitUi.choose(activity, c.short + "  " + c.subject.take(40), items) { k -> acts[k]() }
    }

    /** Asks for the oldest commit to change, then opens the editor on it and everything newer. */
    fun editCommits() {
        val names = repo.remoteNames
        repo.query(GitCommands.log(101, 0, all = false), parse = { GitParse.log(it, names) }) { r ->
            when (r) {
                is GitResult.Failed -> GitUi.showMessage(activity, activity.getString(R.string.git_cannot_edit_commits), r.failure.words())
                is GitResult.Ok -> {
                    val list = RebasePlan.editable(r.value)
                    if (list.isEmpty()) {
                        GitUi.showMessage(activity, activity.getString(R.string.git_cannot_edit_commits), activity.getString(R.string.git_nothing_to_edit))
                    } else {
                        GitUi.choose(activity, activity.getString(R.string.git_oldest_commit_to_edit), list.map { it.short + "  " + it.subject.take(50) }) { i ->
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
        items.add(activity.getString(R.string.git_show_all_changes))
        acts.add { GitDiffActivity.open(activity, repo.cwd, GitDiffActivity.Kind.COMMIT, null, a = c.hash) }
        items.add(activity.getString(R.string.git_checkout_detached))
        acts.add { run(activity.getString(R.string.git_check_out), GitCommands.detach(c.hash)) }
        items.add(activity.getString(R.string.git_cherry_pick))
        acts.add { run(activity.getString(R.string.git_cherry_pick), GitCommands.cherryPick(c.hash), mayConflict = true) }
        items.add(activity.getString(R.string.git_revert))
        acts.add { run(activity.getString(R.string.git_revert), GitCommands.revert(c.hash), mayConflict = true) }
        items.add(activity.getString(R.string.git_new_tag_here))
        acts.add {
            GitUi.ask(activity, activity.getString(R.string.git_new_tag), listOf(Triple(activity.getString(R.string.git_identity_name), "", false), Triple(activity.getString(R.string.git_tag_message_hint), "", false)), activity.getString(R.string.git_tag)) { v ->
                val n = v[0].trim()
                if (!GitCommands.validRefName(n)) GitUi.toast(activity, activity.getString(R.string.git_invalid_tag_name))
                else run(activity.getString(R.string.git_tag), GitCommands.tag(n, c.hash, v[1].trim().ifEmpty { null }))
            }
        }
        items.add(activity.getString(R.string.git_move_branch_here))
        acts.add {
            repo.branches { r ->
                val local = (r as? GitResult.Ok)?.value?.filter { !it.remote } ?: return@branches
                GitUi.choose(activity, activity.getString(R.string.git_move_which_branch), local.map { it.name }) { i -> moveBranch(local[i].name, local[i].current, c) }
            }
        }
        items.add(activity.getString(R.string.git_compare_with_worktree))
        acts.add { GitDiffActivity.open(activity, repo.cwd, GitDiffActivity.Kind.BETWEEN, null, a = c.hash, b = "") }
        items.add(activity.getString(R.string.git_compare_with_head))
        acts.add { GitDiffActivity.open(activity, repo.cwd, GitDiffActivity.Kind.BETWEEN, null, a = c.hash, b = "HEAD") }
        compareItems(c.hash, c.short, items, acts)
        items.add(activity.getString(R.string.git_copy_hash))
        acts.add { GitUi.copy(activity, "hash", c.hash) }
        GitUi.choose(activity, c.short, items) { k -> acts[k]() }
    }

    private fun resetTo(c: GitCommit) {
        GitUi.choose(activity, activity.getString(R.string.git_reset_to_title, c.short), listOf(activity.getString(R.string.git_reset_soft), activity.getString(R.string.git_reset_mixed), activity.getString(R.string.git_reset_hard))) { i ->
            val mode = listOf("soft", "mixed", "hard")[i]
            if (mode == "hard") {
                GitUi.confirm(activity, activity.getString(R.string.git_hard_reset_title), activity.getString(R.string.git_hard_reset_message, c.short), activity.getString(R.string.git_reset), danger = true) {
                    run(activity.getString(R.string.git_reset), GitCommands.reset(mode, c.hash))
                }
            } else {
                run(activity.getString(R.string.git_reset), GitCommands.reset(mode, c.hash))
            }
        }
    }

    /** A branch's head moved to [c]: the checked out one is reset, any other is only pointed there. */
    fun moveBranch(name: String, current: Boolean, c: GitCommit) {
        if (current) return resetTo(c)
        GitUi.confirm(activity, activity.getString(R.string.git_move_branch_title, name, c.short), activity.getString(R.string.git_move_branch_message, name), activity.getString(R.string.git_move), danger = true) {
            run(activity.getString(R.string.git_move), GitCommands.moveBranch(name, c.hash))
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
            text = activity.getString(R.string.git_working)
            setPadding(GitUi.dp(activity, 20), GitUi.dp(activity, 8), GitUi.dp(activity, 20), GitUi.dp(activity, 8))
        }
        val scroll = ScrollView(activity).apply { addView(log) }
        val box = LinearLayout(activity).apply { addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, GitUi.dp(activity, 140))) }
        val dialog: AlertDialog = AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setView(box)
            .setCancelable(false)
            .setNegativeButton(activity.getString(R.string.common_cancel)) { _, _ -> GitHub.cancelNetwork() }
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
                        activity, activity.getString(R.string.git_remote_newer_title),
                        activity.getString(R.string.git_remote_newer_message),
                        activity.getString(R.string.git_pull_and_push),
                    ) {
                        networkWith(activity.getString(R.string.git_pulling), GitCommands.pull("rebase"), user, pass) { networkWith(title, args, user, pass, then) }
                    }
                }
                else -> {
                    val conflict = GitUi.stoppedAtConflict(message)
                    GitUi.showMessage(activity, if (conflict) activity.getString(R.string.git_stopped_at_conflict, title) else activity.getString(R.string.git_action_failed, title), message)
                    changed()
                }
            }
        }
    }

    private fun askLogin(title: String, args: List<String>, user: String, then: () -> Unit) {
        GitUi.ask(
            activity, activity.getString(R.string.git_login_title),
            listOf(Triple(activity.getString(R.string.git_login_user), user, false), Triple(activity.getString(R.string.git_login_password), "", true)), activity.getString(R.string.git_login_action),
            message = activity.getString(R.string.git_login_message),
        ) { v ->
            Logins.user = v[0].trim()
            Logins.pass = v[1]
            networkWith(title, args, Logins.user, Logins.pass, then)
        }
    }
}
