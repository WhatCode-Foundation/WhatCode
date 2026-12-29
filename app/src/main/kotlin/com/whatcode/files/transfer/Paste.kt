package com.whatcode.files.transfer

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.whatcode.R
import com.whatcode.explorer.ExplorerSettings
import com.whatcode.files.JobProgress
import com.whatcode.remote.remoteLink
import com.whatcode.remote.remoteStore
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import com.whatcode.ui.ui
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

enum class PlaceKind { PHONE, TERMUX, SERVER }

/** A place files can be in; [id] and [label] are those of the saved connection for a server. */
data class Place(val kind: PlaceKind, val id: String = "", val label: String = "") {
    fun sameAs(other: Place) = kind == other.kind && id == other.id
}

/** What the Copy or Move of one of the file screens holds until it is pasted, into that screen or another. */
data class Held(val place: Place, val items: List<TransferItem>, val move: Boolean)

/** The one file clipboard of the app, shared by the explorer, the Termux files and the Remote files. */
object FileClipboard {
    var held: Held? = null
}

/** Pastes what is held from another place (or within one server) into a folder. Main thread only. */
object TransferPaste {

    private var running = false

    /** The words for the line that offers the paste. */
    fun describe(activity: Activity, held: Held): String {
        val what = held.items.singleOrNull()?.name ?: activity.getString(R.string.exp_note_items, held.items.size)
        val where = when (held.place.kind) {
            PlaceKind.PHONE -> activity.getString(R.string.transfer_this_phone)
            PlaceKind.TERMUX -> "Termux"
            PlaceKind.SERVER -> held.place.label
        }
        return activity.getString(if (held.move) R.string.transfer_note_moving else R.string.transfer_note_copying, what, where)
    }

    /** Puts [held] into [folder] of [dest]; [after] runs when it is over, however it went. */
    fun paste(activity: Activity, held: Held, dest: Place, folder: String, after: () -> Unit) {
        if (running) {
            Toast.makeText(activity, activity.getString(R.string.transfer_busy), Toast.LENGTH_SHORT).show()
            return
        }
        val from: TransferStore
        val to: TransferStore
        try {
            from = store(activity, held.place)
            to = store(activity, dest)
        } catch (e: Exception) {
            notice(activity, e.message.orEmpty())
            return
        }
        running = true
        val ui = Handler(Looper.getMainLooper())
        fun close() {
            running = false
            Thread {
                runCatching { from.close() }
                runCatching { to.close() }
            }.start()
        }

        fun go(clash: TransferClash) {
            val stop = AtomicBoolean(false)
            val progress = JobProgress()
            val title = activity.getString(if (held.move) R.string.exp_moving else R.string.exp_copying)
            val box = BusyDialog(activity, ui, title) { stop.set(true) }.withHide()
            box.watch(progress)
            box.start()
            val staging = File(activity.cacheDir, "transfer")
            Thread {
                // What an earlier transfer left behind when the app was closed during it.
                staging.listFiles()?.forEach { it.delete() }
                staging.mkdirs()
                var shown = 0L
                val result = Transfers.run(
                    from, to, held.place.sameAs(dest), held.items, folder, clash, held.move, staging, { stop.get() },
                ) { name, done, total ->
                    progress.current = name
                    if (progress.total != total) progress.setTotal(total)
                    progress.add(done - shown)
                    shown = done
                }
                ui.post {
                    box.end()
                    close()
                    // A move forgets what has arrived; a copy from elsewhere is forgotten once all of it did.
                    if (FileClipboard.held === held) {
                        val left = held.items - result.done.toSet()
                        FileClipboard.held = if (left.isEmpty()) null else held.copy(items = left)
                    }
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        val words = listOfNotNull(
                            result.failure,
                            result.skipped.takeIf { it > 0 }?.let { activity.getString(R.string.transfer_skipped, it) },
                            result.leftOut.takeIf { it > 0 }?.let { activity.getString(R.string.transfer_left_out, it) },
                        )
                        if (words.isNotEmpty()) notice(activity, words.joinToString("\n\n"))
                        after()
                    }
                }
            }.start()
        }

        val fixed = when (ExplorerSettings(activity).clash) {
            ExplorerSettings.Clash.ASK -> null
            ExplorerSettings.Clash.KEEP_BOTH -> TransferClash.KEEP_BOTH
            ExplorerSettings.Clash.REPLACE -> TransferClash.REPLACE
            ExplorerSettings.Clash.SKIP -> TransferClash.SKIP
        }
        if (fixed != null) return go(fixed)
        Thread {
            val taken = runCatching { Transfers.taken(to, folder, held.items) }
            ui.post {
                val count = taken.getOrNull()
                if (activity.isFinishing || activity.isDestroyed) return@post close()
                if (count == null) {
                    close()
                    notice(activity, taken.exceptionOrNull()?.message.orEmpty())
                } else if (count == 0) {
                    go(TransferClash.KEEP_BOTH)
                } else {
                    val message = held.items.singleOrNull()?.let { activity.getString(R.string.exp_clash_one, it.name) }
                        ?: activity.getString(R.string.exp_clash_many, count, held.items.size)
                    AppTheme.dialogBuilder(activity)
                        .setTitle(activity.getString(R.string.exp_clash_title))
                        .setMessage(activity.ui(message))
                        .setPositiveButton(activity.getString(R.string.exp_clash_keep_both)) { _, _ -> go(TransferClash.KEEP_BOTH) }
                        .setNeutralButton(activity.getString(R.string.exp_clash_replace)) { _, _ -> go(TransferClash.REPLACE) }
                        .setNegativeButton(activity.getString(R.string.exp_clash_skip)) { _, _ -> go(TransferClash.SKIP) }
                        .setOnCancelListener { close() }
                        .show().also { AppTheme.styleDialog(it, activity) }
                }
            }
        }.start()
    }

    private fun store(activity: Activity, place: Place): TransferStore = when (place.kind) {
        PlaceKind.PHONE -> PhoneStore()
        PlaceKind.TERMUX -> TermuxStore { TerminalHub.currentEndpoint() }
        PlaceKind.SERVER -> {
            val connection = remoteStore(activity).connections().firstOrNull { it.id == place.id }
                ?: throw IllegalStateException(activity.getString(R.string.transfer_connection_gone))
            ServerStore(remoteLink(activity).session(connection))
        }
    }

    private fun notice(activity: Activity, text: String) {
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.transfer_not_done))
            .setMessage(activity.ui(text))
            .setPositiveButton(activity.getString(R.string.termux_ok), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }
}
