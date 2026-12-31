package com.whatcode.termuxfiles

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.explorer.ExplorerAddButton
import com.whatcode.explorer.ExplorerOptions
import com.whatcode.explorer.ExplorerRows
import com.whatcode.explorer.ExplorerSettings
import com.whatcode.explorer.ExplorerSheet
import com.whatcode.explorer.ExplorerTopBar
import com.whatcode.explorer.PlacesPopup
import com.whatcode.explorer.PullToRefresh
import com.whatcode.explorer.askName
import com.whatcode.explorer.askNewFile
import com.whatcode.explorer.iconFor
import com.whatcode.explorer.logic.ExplorerFormat
import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.explorer.logic.FileTemplates
import com.whatcode.explorer.logic.RowMenu
import com.whatcode.explorer.logic.SearchKind
import com.whatcode.files.FolderEntry
import com.whatcode.files.TextEncoding
import com.whatcode.files.transfer.FileClipboard
import com.whatcode.files.transfer.Held
import com.whatcode.files.transfer.Place
import com.whatcode.files.transfer.PlaceKind
import com.whatcode.files.transfer.TransferItem
import com.whatcode.files.transfer.TransferPaste
import com.whatcode.terminal.FsClash
import com.whatcode.terminal.FsClient
import com.whatcode.terminal.FsEntry
import com.whatcode.terminal.FsFailure
import com.whatcode.terminal.FsFileBytes
import com.whatcode.terminal.FsInfo
import com.whatcode.terminal.FsListing
import com.whatcode.terminal.FsResult
import com.whatcode.terminal.FsSaved
import com.whatcode.terminal.FsTrashItem
import com.whatcode.terminal.TerminalHub
import com.whatcode.termuxfiles.TermuxFilesScreen.Clip
import com.whatcode.termuxfiles.TermuxFilesScreen.Row
import com.whatcode.termuxfiles.TermuxFilesScreen.Undo
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import com.whatcode.ui.Icon
import com.whatcode.ui.ui
import java.util.concurrent.atomic.AtomicBoolean

internal fun TermuxFilesScreen.make(dir: Boolean) {
    val folder = path
    if (dir) {
        askName(activity, font, activity.getString(R.string.termux_new_folder), "", activity.getString(R.string.common_create)) { name ->
            one<String>({ client.create(TermuxPaths.child(folder, name), true, it) }) {}
        }
        return
    }
    askNewFile(activity, font, palette) { name, template ->
        one<String>({ client.create(TermuxPaths.child(folder, name), false, it) }) { created ->
            // The file exists now; the template's text goes in as a normal save. A shell script is made runnable.
            val body = FileTemplates.render(template.id, TermuxDocument.nameOf(created))
            if (body.isNotEmpty()) {
                one<FsSaved>({ client.save(created, body.toByteArray(Charsets.UTF_8), 0, AtomicBoolean(false), it) }) {}
            }
            if (template.id == "shell") one<String>({ client.chmod(created, "755", it) }) {}
        }
    }
}

internal fun TermuxFilesScreen.rename(row: Row) {
    val folder = TermuxPaths.parent(row.path) ?: return
    askName(activity, font, activity.getString(R.string.common_rename), row.name, activity.getString(R.string.common_rename)) { name ->
        if (name == row.name) return@askName
        one<String>({ client.move(row.path, TermuxPaths.child(folder, name), FsClash.FAIL, it) }) {
            // What waits to be pasted may no longer be where it was.
            if (clip?.paths?.any { p -> TermuxChanges.isInside(p, row.path) } == true) clip = null
        }
    }
}

internal fun TermuxFilesScreen.hold(sources: List<String>, move: Boolean) {
    val items = sources.mapNotNull { source ->
        val e = byPath[source] ?: return@mapNotNull null
        TransferItem(source, e.name, e.isDir, if (e.isFile && !e.isLink) e.size else -1, e.isLink, !e.isDir && !e.isFile)
    }
    if (items.isEmpty()) return
    FileClipboard.held = Held(Place(PlaceKind.TERMUX), items, move)
    showNote()
}

internal fun TermuxFilesScreen.askTrash(chosen: List<Row>) {
    if (chosen.isEmpty()) return
    if (!explorerSettings.confirmDelete) {
        trash(chosen)
        return
    }
    AppTheme.dialogBuilder(activity)
        .setTitle(activity.getString(R.string.termux_move_to_trash_title, TermuxMenu.things(chosen.map { it.path })))
        .setMessage(activity.getString(R.string.termux_move_to_trash_message))
        .setPositiveButton(activity.getString(R.string.termux_move_to_trash)) { _, _ -> trash(chosen) }
        .setNegativeButton(activity.getString(R.string.common_cancel), null)
        .show().also { AppTheme.styleDialog(it, activity) }
}

internal fun TermuxFilesScreen.trash(chosen: List<Row>) {
    each(activity.getString(R.string.termux_moving_to_trash), chosen.map { it.path }, { path, done -> client.trash(path, done) }) { outcome ->
        val gone = outcome.done.map { it.first }
        if (clip?.paths?.any { held -> gone.any { TermuxChanges.isInside(held, it) } } == true) clip = null
        val items = outcome.done.map { it.second }
        if (items.isNotEmpty()) {
            undo = Undo(activity.getString(R.string.termux_moved_to_trash, TermuxMenu.things(gone))) { restore(items) }
        }
    }
}

/** Puts [items] back from the Trash where they were, keeping both when a name is taken again. */
internal fun TermuxFilesScreen.restore(items: List<FsTrashItem>) {
    undo = null
    showNote()
    each(activity.getString(R.string.termux_restoring), items, { item, done -> client.restore(item.id, "", FsClash.KEEP_BOTH, done) }) {}
}

internal fun TermuxFilesScreen.askDelete(chosen: List<Row>) {
    if (chosen.isEmpty()) return
    AppTheme.dialogBuilder(activity)
        .setTitle(activity.getString(R.string.termux_delete_forever_title, TermuxMenu.things(chosen.map { it.path })))
        .setMessage(activity.getString(R.string.termux_delete_forever_message))
        .setPositiveButton(activity.getString(R.string.common_delete)) { _, _ -> delete(chosen) }
        .setNegativeButton(activity.getString(R.string.common_cancel), null)
        .show().also { AppTheme.styleDialog(it, activity) }
}

internal fun TermuxFilesScreen.delete(chosen: List<Row>) {
    each(activity.getString(R.string.termux_deleting), chosen.map { it.path }, { path, done -> client.delete(path, done) }) { outcome ->
        val gone = outcome.done.map { it.first }
        if (clip?.paths?.any { held -> gone.any { TermuxChanges.isInside(held, it) } } == true) clip = null
    }
}

/**
 * Does [step] for each of [items] in turn behind a box with a Cancel, then reads the folder again and says why
 * if one failed. [after] sees what worked, before the folder is read again.
 */
internal fun <I, O> TermuxFilesScreen.each(
    title: String,
    items: List<I>,
    step: (I, (FsResult<O>) -> Unit) -> Unit,
    after: (TermuxChanges.Outcome<I, O>) -> Unit,
) {
    undo = null
    showNote()
    val cancelled = AtomicBoolean(false)
    val busy = BusyDialog(activity, ui, title, onCancel = { cancelled.set(true) })
    busy.start()
    jobs++
    TermuxChanges.inTurn<I, O>(items, { cancelled.get() }, skipTaken = false, step = step) { outcome ->
        ui.post {
            busy.end()
            after(outcome)
            finishJob(outcome.failure)
        }
    }
}

internal fun TermuxFilesScreen.paste() {
    val held = clip ?: return
    val folder = path
    val chosen = when (explorerSettings.clash) {
        ExplorerSettings.Clash.ASK -> null
        ExplorerSettings.Clash.KEEP_BOTH -> FsClash.KEEP_BOTH
        ExplorerSettings.Clash.REPLACE -> FsClash.REPLACE
        ExplorerSettings.Clash.SKIP -> FsClash.FAIL
    }
    if (chosen != null) {
        pasteWith(held, folder, chosen)
        return
    }
    val names = byPath.keys.mapTo(HashSet()) { it.substringAfterLast('/') }
    if (TermuxChanges.taken(held.paths, folder, names) == 0) {
        // Nothing is in the way as far as the list shows; if something has appeared since, it is left alone.
        pasteWith(held, folder, FsClash.FAIL)
        return
    }
    AppTheme.dialogBuilder(activity)
        .setTitle(activity.getString(R.string.termux_name_taken_title))
        .setMessage(activity.getString(R.string.termux_name_taken_message, held.paths.first().substringAfterLast('/')))
        .setPositiveButton(activity.getString(R.string.termux_keep_both)) { _, _ -> pasteWith(held, folder, FsClash.KEEP_BOTH) }
        .setNeutralButton(activity.getString(R.string.termux_replace)) { _, _ -> pasteWith(held, folder, FsClash.REPLACE) }
        .setNegativeButton(activity.getString(R.string.termux_skip)) { _, _ -> pasteWith(held, folder, FsClash.FAIL) }
        .show().also { AppTheme.styleDialog(it, activity) }
}

internal fun TermuxFilesScreen.pasteWith(held: Clip, folder: String, chosen: FsClash) {
    clip = null
    undo = null
    showNote()
    val cancelled = AtomicBoolean(false)
    val busy = BusyDialog(activity, ui, if (held.move) activity.getString(R.string.termux_moving) else activity.getString(R.string.termux_copying), onCancel = { cancelled.set(true) })
    busy.start()
    jobs++
    TermuxChanges.inTurn<String, String>(
        held.paths, { cancelled.get() }, skipTaken = chosen == FsClash.FAIL,
        step = { source, done ->
            val dest = TermuxPaths.child(folder, source.substringAfterLast('/'))
            val clash = TermuxChanges.clashFor(source, folder, held.move, chosen)
            if (held.move) client.move(source, dest, clash, done) else client.copy(source, dest, clash, done)
        },
    ) { outcome ->
        ui.post {
            busy.end()
            // Only what really moved, and to another folder, can be moved back.
            val moved = if (held.move) outcome.done.filter { it.first != it.second } else emptyList()
            if (moved.isNotEmpty()) {
                val what = if (moved.size == 1) moved[0].first.substringAfterLast('/') else activity.resources.getQuantityString(R.plurals.termux_items_count, moved.size, moved.size)
                undo = Undo(activity.getString(R.string.termux_moved_summary, what)) {
                    for ((from, to) in moved) one<String>({ client.move(to, from, FsClash.KEEP_BOTH, it) }) {}
                }
            }
            if (outcome.skipped > 0) toast(activity.getString(R.string.termux_skipped_taken, outcome.skipped))
            finishJob(outcome.failure)
        }
    }
}

/** Runs one change, says why if it failed, and reads the folder again. [done] runs only when it worked. */
internal fun <T> TermuxFilesScreen.one(start: ((FsResult<T>) -> Unit) -> Unit, done: (T) -> Unit) {
    undo = null
    showNote()
    jobs++
    start { result ->
        ui.post {
            if (result is FsResult.Ok) done(result.value)
            finishJob((result as? FsResult.Failed)?.failure)
        }
    }
}

internal fun TermuxFilesScreen.finishJob(failure: FsFailure?) {
    jobs--
    if (activity.isFinishing || activity.isDestroyed) return
    if (!visible) {
        if (jobs == 0) client.close()
    } else {
        reload()
    }
    showNote()
    if (failure != null) {
        if (failure.code == "old") failed(failure, "") else notice(activity.getString(R.string.termux_not_done), failure.words())
    }
}

/** The bar above the status line: what waits to be pasted, or else what can be undone. */
internal fun TermuxFilesScreen.showNote() {
    val held = clip
    val foreign = FileClipboard.held?.takeIf { it.place.kind != PlaceKind.TERMUX }
    val last = undo
    note.visibility = if (held == null && foreign == null && last == null) View.GONE else View.VISIBLE
    if (foreign != null) {
        noteText.text = TransferPaste.describe(activity, foreign)
        noteAction.text = activity.getString(R.string.termux_paste_here)
        noteAction.setOnClickListener {
            if (list.visibility == View.VISIBLE) {
                TransferPaste.paste(activity, foreign, Place(PlaceKind.TERMUX), path) { if (visible) reload() }
            }
        }
        noteCancel.text = activity.getString(R.string.common_cancel)
        noteCancel.setOnClickListener {
            FileClipboard.held = null
            showNote()
        }
    } else if (held != null) {
        val what = TermuxMenu.things(held.paths)
        noteText.text = if (held.move) activity.getString(R.string.termux_moving_prefix, what) else activity.getString(R.string.termux_copying_prefix, what)
        noteAction.text = activity.getString(R.string.termux_paste_here)
        noteAction.setOnClickListener { if (list.visibility == View.VISIBLE) paste() }
        noteCancel.text = activity.getString(R.string.common_cancel)
        noteCancel.setOnClickListener {
            clip = null
            showNote()
        }
    } else if (last != null) {
        noteText.text = noteText.context.ui(last.summary)
        noteAction.text = activity.getString(R.string.termux_undo)
        noteAction.setOnClickListener { last.run() }
        noteCancel.text = activity.getString(R.string.common_dismiss)
        noteCancel.setOnClickListener {
            undo = null
            showNote()
        }
    }
}

internal fun TermuxFilesScreen.properties(row: Row) {
    val e = byPath[row.path] ?: return
    val kind = when {
        e.isLink && e.targetKind == "dir" -> activity.getString(R.string.termux_prop_kind_dir_link)
        e.isLink && e.targetKind == "file" -> activity.getString(R.string.termux_prop_kind_file_link)
        e.isLink && e.targetKind == "missing" -> activity.getString(R.string.termux_prop_kind_broken_link)
        e.isLink -> activity.getString(R.string.termux_prop_kind_link)
        e.kind == "dir" -> activity.getString(R.string.termux_prop_kind_folder)
        e.kind == "file" -> activity.getString(R.string.termux_prop_kind_file)
        else -> activity.getString(R.string.termux_prop_kind_special)
    }
    val date = ExplorerFormat.date(
        e.modified, System.currentTimeMillis(), ExplorerFormat.DateStyle.ABSOLUTE,
        android.text.format.DateFormat.is24HourFormat(activity),
    )
    val text = buildString {
        append(activity.getString(R.string.termux_prop_path, row.path))
        append(activity.getString(R.string.termux_prop_kind, kind))
        if (e.target != null) append(activity.getString(R.string.termux_prop_points_to, e.target))
        if (e.isFile) append(activity.getString(R.string.termux_prop_size, ExplorerSort.sizeLabel(e.size), e.size))
        if (date.isNotEmpty()) append(activity.getString(R.string.termux_prop_changed, date))
        if (e.mode.isNotEmpty()) append(activity.getString(R.string.termux_prop_permissions, e.mode))
        append(activity.getString(R.string.termux_prop_owner, e.uid.toString()))
    }
    notice(row.name, text)
}
