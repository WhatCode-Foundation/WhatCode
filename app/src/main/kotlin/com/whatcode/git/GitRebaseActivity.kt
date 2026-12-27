package com.whatcode.git

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.ui.AppTheme

/**
 * Editing the commits of the current branch after one of them: drag or use the arrows to reorder, and reword, squash,
 * fix up or drop. Oldest is at the top, as git runs them.
 */
class GitRebaseActivity : Activity() {

    private lateinit var palette: AppTheme.Palette
    private lateinit var list: LinearLayout
    private var steps: MutableList<RebaseStep> = ArrayList()
    private var cwd = ""
    private var base = ""
    private var busy = false

    /** The newest commit before anything was edited, which Undo goes back to. */
    private var original = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        cwd = intent.getStringExtra(EXTRA_CWD).orEmpty()
        base = intent.getStringExtra(EXTRA_BASE).orEmpty()
        if (cwd.isEmpty() || base.isEmpty()) return finish()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        root.addView(line("Edit commits", 18f, palette.text).apply { setPadding(dp(14), dp(12), dp(14), 0) })
        root.addView(line("Oldest first. Hold a commit and drag it, or use the arrows. Tap its action to change it.", 12f, palette.muted).apply {
            setPadding(dp(14), dp(2), dp(14), dp(8))
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(GitUi.smallButton(this, palette, "Apply", true) { apply() }, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(12), dp(6), dp(12), dp(12))
        })
        AppTheme.fitSystemBars(root)
        setContentView(root)
        load()
    }

    private fun dp(v: Int) = GitUi.dp(this, v)

    private fun line(words: String, size: Float, color: Int) = TextView(this).apply {
        text = words
        textSize = size
        setTextColor(color)
    }

    private fun load() {
        busy = true
        if (GitAccess.appCanReach(cwd)) {
            Thread {
                val read = runCatching { NativeRebase.commits(cwd, base) }
                runOnUiThread { loaded(read) }
            }.start()
        } else {
            loadFromTermux()
        }
    }

    private fun loaded(read: Result<List<RebaseStep>>) {
        busy = false
        if (isFinishing || isDestroyed) return
        read.onSuccess {
            steps = it.toMutableList()
            original = it.last().hash
            draw()
        }.onFailure {
            list.removeAllViews()
            list.addView(line(it.message ?: "The commits could not be read.", 14f, palette.muted).apply { setPadding(dp(14), dp(14), dp(14), dp(14)) })
        }
    }

    /** The same checks and list as [NativeRebase.commits], asked of the git in Termux. */
    private fun loadFromTermux() {
        val repo = GitRepo(cwd)
        fun fail(words: String) = loaded(Result.failure(IllegalStateException(words)))
        repo.state { s ->
            if (s is GitResult.Failed) return@state fail(s.failure.words())
            if ((s as GitResult.Ok).value.any) return@state fail("Finish what is in progress first.")
            repo.status { st ->
                if (st is GitResult.Failed) return@status fail(st.failure.words())
                if ((st as GitResult.Ok).value.changes.any { !it.untracked }) return@status fail("Commit or stash your changes first.")
                repo.query(TermuxRebase.log(base), parse = { it }) { r ->
                    when (r) {
                        is GitResult.Failed -> fail(r.failure.words())
                        is GitResult.Ok -> loaded(runCatching { TermuxRebase.steps(r.value) })
                    }
                }
            }
        }
    }

    /** Runs the list and calls [done] with null when it worked, else with what to tell the person. */
    private fun rewrite(plan: List<RebaseStep>, done: (String?) -> Unit) {
        if (GitAccess.appCanReach(cwd)) {
            Thread {
                val result = runCatching { NativeRebase.run(cwd, base, plan) }
                runOnUiThread { done(result.getOrElse { it.message ?: "The rebase failed." }) }
            }.start()
            return
        }
        GitRepo(cwd).exec(TermuxRebase.rebase(base), GitRunOptions(todo = TermuxRebase.todo(plan))) { r ->
            done(
                when {
                    r is GitResult.Failed -> r.failure.words()
                    !(r as GitResult.Ok).value.followedTodo -> "The server in Termux is older than this app. Restart it, then try again."
                    r.value.ok -> null
                    else -> r.value.message()
                },
            )
        }
    }

    private fun draw() {
        list.removeAllViews()
        steps.forEachIndexed { i, step -> list.addView(row(i, step)) }
    }

    private fun move(from: Int, to: Int) {
        RebasePlan.move(steps, from, to)
        draw()
    }

    private fun row(index: Int, step: RebaseStep): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(8), dp(2), dp(4), dp(2))
            setBackgroundColor(palette.background)
        }
        fun button(label: String, says: String, tap: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            minWidth = dp(44)
            minHeight = dp(48)
            setTextColor(palette.accent)
            contentDescription = says
            setOnClickListener { tap() }
        }
        row.addView(button(step.action.label, "Action for ${step.subject}: ${step.action.label}") { choose(step) }, LinearLayout.LayoutParams(dp(70), -2))
        val words = line(step.subject, 14f, if (step.action == RebaseAction.DROP) palette.muted else palette.text).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(button("\u2191", "Move ${step.subject} up") { move(index, index - 1) })
        row.addView(button("\u2193", "Move ${step.subject} down") { move(index, index + 1) })
        row.setOnLongClickListener {
            val data = ClipData.newPlainText("commit", step.hash)
            val shadow = View.DragShadowBuilder(row)
            if (Build.VERSION.SDK_INT >= 24) row.startDragAndDrop(data, shadow, index, 0) else {
                @Suppress("DEPRECATION")
                row.startDrag(data, shadow, index, 0)
            }
            true
        }
        row.setOnDragListener { _, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_ENTERED -> row.setBackgroundColor(palette.key)
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> row.setBackgroundColor(palette.background)
                DragEvent.ACTION_DROP -> (event.localState as? Int)?.let { from -> list.post { move(from, index) } }
            }
            true
        }
        return row
    }

    private fun choose(step: RebaseStep) {
        val actions = RebaseAction.values()
        val labels = listOf("Pick: keep it", "Reword: change its message", "Squash: join the one above, keep both messages", "Fixup: join the one above, drop this message", "Drop: remove it")
        GitUi.choose(this, step.subject.take(40), labels) { i ->
            val action = actions[i]
            if (action == RebaseAction.REWORD) {
                GitUi.editText(this, "Commit message", step.newMessage.trimEnd(), "Done") { text ->
                    step.newMessage = text.trim() + "\n"
                    step.action = action
                    draw()
                }
            } else {
                step.newMessage = step.message
                step.action = action
                draw()
            }
        }
    }

    private fun apply() {
        if (busy || steps.isEmpty()) return
        RebasePlan.problem(steps)?.let { return GitUi.showMessage(this, "Cannot apply", it) }
        GitUi.confirm(this, "Rewrite history?", "These commits are made again. If they were already pushed, a force push is needed. The reflog keeps the old ones.", "Apply", danger = true) {
            busy = true
            val plan = ArrayList(steps)
            val before = original
            rewrite(plan) { problem ->
                busy = false
                changed = true
                if (isFinishing || isDestroyed) return@rewrite
                if (problem == null) {
                    offerUndo(before)
                } else {
                    GitUi.showMessage(this, "Rebase stopped", "$problem\n\nIf a rebase is in progress, continue or abort it in the Git panel.")
                }
            }
        }
    }

    /** Says the edit worked, with a way back while the screen is still open. */
    private fun offerUndo(before: String) {
        val repo = GitRepo(cwd)
        repo.exec(GitCommands.hasCommits()) { head ->
            val after = (head as? GitResult.Ok)?.value?.out?.trim().orEmpty()
            if (isFinishing || isDestroyed) return@exec
            val dialog = AppTheme.dialogBuilder(this)
                .setTitle("Commits edited")
                .setMessage("Undo puts the branch back as it was before.")
                .setPositiveButton("Keep") { _, _ -> finish() }
                .setNegativeButton("Undo") { _, _ -> undo(repo, before, after) }
                .setOnCancelListener { finish() }
                .show()
            AppTheme.styleDialog(dialog, this)
        }
    }

    /** Goes back to [before], but only while the branch is still at [after] with nothing new in the folder. */
    private fun undo(repo: GitRepo, before: String, after: String) {
        fun refuse(words: String) {
            GitUi.showMessage(this, "Could not undo", "$words\n\nThe old commits are still in the reflog.")
        }
        repo.exec(GitCommands.hasCommits()) { head ->
            repo.status { s ->
                val clean = (s as? GitResult.Ok)?.value?.changes?.none { it.staged || it.unstaged && !it.untracked } == true
                if ((head as? GitResult.Ok)?.value?.out?.trim() != after || !clean) {
                    refuse("The branch or its files changed since the edit.")
                } else {
                    repo.change(GitCommands.reset("hard", before)) { err ->
                        if (err != null) refuse(err) else {
                            GitUi.toast(this, "Put back")
                            finish()
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_CWD = "cwd"
        private const val EXTRA_BASE = "base"

        /** Set when a rebase ran, so that the screen underneath reads the history again. */
        var changed = false

        fun open(context: Context, cwd: String, base: String) {
            context.startActivity(Intent(context, GitRebaseActivity::class.java).putExtra(EXTRA_CWD, cwd).putExtra(EXTRA_BASE, base))
        }
    }
}
