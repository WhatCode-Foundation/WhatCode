package com.whatcode.explorer

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import com.whatcode.R
import com.whatcode.explorer.logic.ExplorerFormat
import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.explorer.logic.FileFacts
import com.whatcode.files.FileOps
import com.whatcode.ui.AppTheme
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Properties of a file or folder: its path, type, size, dates and permissions, and for a link where it points. A
 * folder's size is added up in the background while the dialog shows, and that stops when the dialog closes.
 */
internal object PropertiesDialog {

    fun show(activity: Activity, file: File, decimalSizes: Boolean, copyPath: (String) -> Unit) {
        val ui = Handler(Looper.getMainLooper())
        val stopped = AtomicBoolean(false)
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle(file.name.ifEmpty { file.path })
            .setMessage(activity.getString(R.string.exp_prop_reading))
            .setPositiveButton(activity.getString(R.string.common_close), null)
            .setNeutralButton(activity.getString(R.string.exp_copy_path)) { _, _ -> copyPath(file.absolutePath) }
            .create()
        dialog.setOnDismissListener { stopped.set(true) }
        dialog.show()
        AppTheme.styleDialog(dialog, activity)

        val hour24 = DateFormat.is24HourFormat(activity)
        Thread {
            val facts = FileFacts.read(file)
            var size: FileOps.Size? = null
            fun post() {
                val text = describe(activity, facts, size, measuring = facts.isDir && !stopped.get(), decimalSizes, hour24)
                ui.post { if (dialog.isShowing) dialog.setMessage(text) }
            }
            post()
            if (facts.isDir) {
                size = FileOps.measure(file, cancelled = { stopped.get() }) { soFar ->
                    size = soFar
                    post()
                }
                if (size != null) {
                    val done = describe(activity, facts, size, measuring = false, decimalSizes, hour24)
                    ui.post { if (dialog.isShowing) dialog.setMessage(done) }
                }
            }
        }.start()
    }

    private fun describe(activity: Activity, facts: FileFacts, size: FileOps.Size?, measuring: Boolean, decimal: Boolean, hour24: Boolean): String {
        val lines = ArrayList<Pair<String, String>>()
        lines.add(activity.getString(R.string.exp_prop_path) to facts.path)
        lines.add(
            activity.getString(R.string.exp_prop_type) to when {
                facts.isLink -> activity.getString(R.string.exp_prop_link)
                facts.isDir -> activity.getString(R.string.exp_prop_folder)
                else -> ExplorerSort.extension(File(facts.path).name).let {
                    if (it.isEmpty()) activity.getString(R.string.exp_prop_file) else activity.getString(R.string.exp_prop_ext_file, it)
                }
            }
        )
        if (facts.isLink) lines.add(activity.getString(R.string.exp_prop_points_to) to (facts.linkTarget ?: activity.getString(R.string.exp_prop_unreadable)))
        when {
            facts.isLink -> Unit
            facts.isDir && size == null -> lines.add(activity.getString(R.string.exp_prop_size) to activity.getString(R.string.exp_prop_adding_up))
            facts.isDir -> {
                val more = if (measuring) activity.getString(R.string.exp_prop_so_far) else ""
                lines.add(
                    activity.getString(R.string.exp_prop_size) to activity.getString(
                        R.string.exp_prop_size_bytes,
                        ExplorerSort.sizeLabel(size!!.bytes, decimal),
                        "%,d".format(size.bytes),
                        more,
                    )
                )
                lines.add(
                    activity.getString(R.string.exp_prop_contains) to activity.getString(
                        R.string.exp_prop_contains_value,
                        activity.resources.getQuantityString(R.plurals.exp_prop_file_count, size.files, size.files),
                        activity.resources.getQuantityString(R.plurals.exp_prop_folder_count, size.folders, size.folders),
                        more,
                    )
                )
            }
            else -> lines.add(
                activity.getString(R.string.exp_prop_size) to activity.getString(
                    R.string.exp_prop_size_bytes,
                    ExplorerSort.sizeLabel(facts.size, decimal),
                    "%,d".format(facts.size),
                    "",
                )
            )
        }
        val now = System.currentTimeMillis()
        fun date(at: Long) = ExplorerFormat.date(at, now, ExplorerFormat.DateStyle.ABSOLUTE, hour24)
        lines.add(activity.getString(R.string.exp_prop_modified) to date(facts.modified))
        facts.created?.let { lines.add(activity.getString(R.string.exp_prop_created) to date(it)) }
        facts.accessed?.let { if (it != facts.modified) lines.add(activity.getString(R.string.exp_prop_opened) to date(it)) }
        facts.permissions?.let { lines.add(activity.getString(R.string.exp_prop_permissions) to it) }
        val access = when {
            facts.canRead && facts.canWrite -> activity.getString(R.string.exp_prop_read_and_write)
            facts.canRead -> activity.getString(R.string.exp_prop_read)
            facts.canWrite -> activity.getString(R.string.exp_prop_write)
            else -> activity.getString(R.string.exp_prop_neither)
        }
        lines.add(activity.getString(R.string.exp_prop_app_can) to access)
        return lines.joinToString("\n\n") { (k, v) -> "$k\n$v" }
    }
}
