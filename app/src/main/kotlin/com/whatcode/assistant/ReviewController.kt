package com.whatcode.assistant

import android.app.Activity
import android.view.View
import com.whatcode.R
import com.whatcode.editor.CodeEditText
import com.whatcode.files.TextEncoding
import com.whatcode.git.GitUi
import com.whatcode.plugins.api.TextSpan
import com.whatcode.ui.AppTheme
import java.io.File
import java.io.IOException

/** Proposed changes on the editor screen: shows them in their files and makes the ones the person accepts. */
class ReviewController(private val activity: Activity, private val host: Host) {

    interface Host {
        fun editor(): CodeEditText

        /** The path of the file on screen, or null. */
        fun shownPath(): String?

        /** The text of the open file at [path], unsaved changes and all, or null when it is not open. */
        fun openText(path: String): String?

        fun show(path: String)

        /** Makes [span] in the file at [path] as one undo step, opening it behind if needed. False when it cannot. */
        fun edit(path: String, span: TextSpan): Boolean

        /** Closes the file at [path] without asking. */
        fun close(path: String)
    }

    private val changes get() = Assistant.changes
    private var file: String? = null
    private var index = 0
    private var shown = false

    /** The file that was on screen at the last look, so that the selection follows only a change of files. */
    private var lastShown: String? = null

    private val bar = ReviewBar(
        activity,
        listOf(
            activity.getString(R.string.asst_review_prev) to { step(-1) },
            activity.getString(R.string.asst_review_next) to { step(1) },
            activity.getString(R.string.asst_review_accept_hunk) to ::accept,
            activity.getString(R.string.asst_review_reject_hunk) to ::reject,
            activity.getString(R.string.asst_review_accept_all) to ::acceptAll,
            activity.getString(R.string.asst_review_revert) to ::revert,
            activity.getString(R.string.common_close) to ::close,
        ),
    )
    val view: View get() = bar.view

    fun hasChanges() = changes.files.isNotEmpty()

    /** Shows the bar and the first change that waits. */
    fun open() {
        if (!hasChanges()) return GitUi.toast(activity, activity.getString(R.string.asst_review_none))
        shown = true
        val first = changes.files.firstOrNull { it.pending } ?: changes.files.first()
        go(first, 0)
    }

    /** Call when the text on screen, or the file on screen, changed. */
    fun refresh() {
        if (!shown) return
        val editor = host.editor()
        val path = host.shownPath()
        val here = path?.let { changes.file(it) }
        if (path != lastShown) {
            lastShown = path
            if (here != null && here.path != file) {
                file = here.path
                index = 0
            }
        }
        val current = changes.file(file ?: "")
        val stale = current != null && !fits(current)
        val waiting = current?.hunks?.filter { it.state == Hunk.State.PENDING }.orEmpty()
        index = index.coerceIn(0, maxOf(0, waiting.lastIndex))
        val marks = if (here == null || here !== current || stale) emptyList() else waiting.map {
            val range = here.range(it)
            com.whatcode.editor.ReviewLayer.Mark(range.first, range.last + 1, it.added)
        }
        editor.review.show(marks)
        bar.view.visibility = View.VISIBLE
        val name = File(current?.path ?: "").name
        val others = changes.files.count { it.pending }
        bar.title.text = when {
            current == null -> activity.getString(R.string.asst_review_none_short)
            stale -> activity.getString(R.string.asst_review_stale, name)
            waiting.isEmpty() -> activity.getString(R.string.asst_review_done, name, others)
            current.original == null -> activity.getString(R.string.asst_review_new_file, name, others)
            else -> activity.getString(R.string.asst_review_change_of, name, index + 1, waiting.size, others)
        }
    }

    private fun textOf(f: PendingFile): String? = host.openText(f.path) ?: onDisk(f.path)?.first

    private fun fits(f: PendingFile): Boolean {
        val disk = File(f.path)
        // A new file that nothing has been accepted into must still not exist.
        if (f.original == null && !f.accepted) return !disk.exists()
        return textOf(f)?.let(f::unchanged) == true
    }

    private fun go(f: PendingFile, at: Int) {
        file = f.path
        index = at
        lastShown = host.shownPath()
        if (f.original != null || f.accepted) host.show(f.path)
        // The file may still be loading; showing it calls refresh again.
        host.editor().post {
            refresh()
            val hunk = changes.file(f.path)?.hunks?.filter { it.state == Hunk.State.PENDING }?.getOrNull(index) ?: return@post
            if (host.shownPath() == f.path && fits(f)) host.editor().jumpTo(f.range(hunk).first)
            else if (f.original == null) preview(f, hunk)
        }
    }

    private fun preview(f: PendingFile, hunk: Hunk) {
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.asst_review_create_title, File(f.path).name))
            .setMessage(f.path + "\n\n" + hunk.added.joinToString("\n"))
            .setPositiveButton(R.string.common_create) { _, _ -> accept() }
            .setNegativeButton(R.string.asst_review_reject) { _, _ -> reject() }
            .setNeutralButton(R.string.asst_review_later, null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun current(): Pair<PendingFile, Hunk>? {
        val f = changes.file(file ?: "") ?: return null
        val hunk = f.hunks.filter { it.state == Hunk.State.PENDING }.getOrNull(index) ?: return null
        return f to hunk
    }

    /** Previous and Next go through every waiting change of every file. */
    private fun step(by: Int) {
        val all = changes.files.flatMap { f -> f.hunks.filter { it.state == Hunk.State.PENDING }.indices.map { f to it } }
        if (all.isEmpty()) return
        val at = all.indexOfFirst { it.first.path == file && it.second == index }
        val (f, i) = all[if (at < 0) 0 else (at + by + all.size) % all.size]
        go(f, i)
    }

    private fun accept() {
        val (f, hunk) = current() ?: return
        apply(f) { text -> f.accept(hunk, text) }
        next(f)
    }

    private fun reject() {
        val (f, hunk) = current() ?: return
        f.reject(hunk)
        next(f)
    }

    private fun next(f: PendingFile) {
        val after = if (f.pending) f else changes.files.firstOrNull { it.pending }
        if (after == null) refresh() else go(after, if (after === f) index else 0)
    }

    private fun acceptAll() {
        val refused = changes.files.filter { it.pending }.filterNot { f -> apply(f, quiet = true) { f.acceptAll(it) } }
        if (refused.isNotEmpty()) GitUi.toast(activity, activity.getString(R.string.asst_review_not_applied_list, names(refused)))
        refresh()
    }

    private fun revert() {
        val done = changes.files.filter { it.accepted }
        if (done.isEmpty()) return GitUi.toast(activity, activity.getString(R.string.asst_review_nothing_accepted))
        val refused = done.filterNot { f ->
            if (f.original != null) return@filterNot apply(f, quiet = true) { f.revert(it) }
            // A file this review made is removed again, only while it holds exactly what was put in it.
            val text = textOf(f) ?: return@filterNot false
            if (f.revert(text) == null) return@filterNot false
            host.close(f.path)
            File(f.path).delete()
        }
        if (refused.isNotEmpty()) GitUi.toast(activity, activity.getString(R.string.asst_review_not_reverted_list, names(refused)))
        refresh()
    }

    private fun names(files: List<PendingFile>) = files.joinToString(", ") { File(it.path).name }

    /** Runs [edit] on the file's text now and makes the change it gives. */
    private fun apply(f: PendingFile, quiet: Boolean = false, edit: (String) -> TextSpan?): Boolean {
        val ok = if (f.original == null) create(f, edit) else {
            val states = f.hunks.map { it.state }
            val span = textOf(f)?.let(edit)
            val made = span != null && host.edit(f.path, span)
            if (!made) f.hunks.forEachIndexed { i, h -> h.state = states[i] }
            made
        }
        if (!ok && !quiet) GitUi.toast(activity, activity.getString(R.string.asst_review_not_applied))
        return ok
    }

    private fun create(f: PendingFile, edit: (String) -> TextSpan?): Boolean {
        val target = File(f.path)
        if (target.exists() || host.openText(f.path) != null) return false
        val text = edit("")?.text ?: return false
        return try {
            target.parentFile?.mkdirs()
            target.writeText(text)
            host.show(f.path)
            true
        } catch (e: IOException) {
            f.hunks.forEach { it.state = Hunk.State.PENDING }
            false
        }
    }

    private fun close() {
        val waiting = changes.files.count { it.pending }
        if (waiting == 0) return discard()
        AppTheme.dialogBuilder(activity)
            .setTitle(R.string.asst_review_discard_title)
            .setMessage(activity.getString(R.string.asst_review_discard_msg, waiting))
            .setPositiveButton(R.string.asst_review_discard) { _, _ -> discard() }
            .setNegativeButton(R.string.asst_review_keep_reviewing, null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun discard() {
        shown = false
        changes.clear()
        host.editor().review.show(emptyList())
        bar.view.visibility = View.GONE
    }

    companion object {
        const val MAX_BYTES = 200_000L

        /** The text of the file and its encoding, or null when it cannot be read and written back byte for byte. */
        fun onDisk(path: String): Pair<String, TextEncoding.Spec>? = try {
            val file = File(path)
            if (!file.isFile || file.length() > MAX_BYTES) null else {
                val bytes = file.readBytes()
                val read = TextEncoding.detectAndDecode(bytes)
                if (TextEncoding.encode(read.text, read.spec).contentEquals(bytes)) read.text to read.spec else null
            }
        } catch (e: IOException) {
            null
        }
    }
}
