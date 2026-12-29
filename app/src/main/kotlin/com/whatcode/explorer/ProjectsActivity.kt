package com.whatcode.explorer

import com.whatcode.ui.ui
import android.app.Activity
import com.whatcode.tools.ToolFolders
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Environment
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.assistant.Assistant
import com.whatcode.files.FileOps
import com.whatcode.files.ProjectInfo
import com.whatcode.files.Projects
import com.whatcode.files.SharedFiles
import com.whatcode.files.StorageAccess
import com.whatcode.git.GitUi
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.ui.VectorIcon
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Lists every project created in WhatCodeProjects, with Open, Export ZIP, Share, Rename, Copy path and Delete. */
class ProjectsActivity : Activity() {

    private lateinit var palette: AppTheme.Palette
    private lateinit var list: LinearLayout
    private lateinit var locationText: TextView
    private var pendingExport: ProjectInfo? = null
    private val dateFormat = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }

        // Top bar
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(6), dp(8), dp(10), dp(8))
        }
        bar.addView(
            Icons.button(this, Icon.BACK, getString(R.string.common_back), palette.text) { finish() },
            LinearLayout.LayoutParams(dp(40), dp(40)),
        )
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), 0, dp(8), 0)
        }
        heading.addView(words(getString(R.string.projects_title), 17f, palette.text).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) })
        locationText = words(friendlyPath(projectsHome()), 11.5f, palette.muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        heading.addView(locationText)
        heading.setOnClickListener { copy(getString(R.string.projects_copy_path), projectsHome().absolutePath) }
        bar.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))

        val addBtn = TextView(this).apply {
            text = getString(R.string.projects_new_button)
            textSize = 12.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(palette.onAccent)
            background = rounded(palette.accent, 10f)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setOnClickListener { createProject() }
        }
        bar.addView(addBtn)
        root.addView(bar)
        root.addView(View(this).apply { setBackgroundColor(palette.outline) }, LinearLayout.LayoutParams(-1, 1))

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(24))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(list)
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        AppTheme.fitSystemBars(root)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun dp(v: Int) = GitUi.dp(this, v)

    private fun rounded(fill: Int, radiusDp: Float, stroke: Int = 0) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radiusDp * resources.displayMetrics.density
        if (stroke != 0) setStroke(dp(1).coerceAtLeast(1), stroke)
    }

    private fun words(text: CharSequence, size: Float = 14f, color: Int = palette.text) = TextView(this).apply {
        this.text = context.ui(text)
        textSize = size
        setTextColor(color)
    }

    private fun pill(label: String, fill: Int, ink: Int) = TextView(this).apply {
        text = context.ui(label)
        textSize = 10f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(ink)
        background = rounded(fill, 999f)
        setPadding(dp(8), dp(2), dp(8), dp(2))
    }

    private fun copy(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, getString(R.string.common_copied_path), Toast.LENGTH_SHORT).show()
    }

    private fun friendlyPath(file: File): String {
        val ext = Environment.getExternalStorageDirectory().absolutePath
        return if (file.absolutePath.startsWith(ext)) {
            getString(R.string.projects_internal_storage) + file.absolutePath.removePrefix(ext)
        } else {
            file.absolutePath
        }
    }

    private fun refresh() {
        list.removeAllViews()
        if (!StorageAccess.granted(this)) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(palette.surface, 16f, palette.outline)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }
            box.addView(words(getString(R.string.projects_access_needed), 16f, palette.text).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) })
            box.addView(words(getString(R.string.projects_access_body, Projects.HOME), 13f, palette.muted), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            box.addView(GitUi.smallButton(this, palette, getString(R.string.projects_grant_access), true) {
                StorageAccess.openSettings(this)
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })
            list.addView(box)
            return
        }

        val home = projectsHome()
        locationText.text = friendlyPath(home)
        val projects = Projects.list(home)
        if (projects.isEmpty()) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(palette.surface, 16f, palette.outline)
                setPadding(dp(18), dp(20), dp(18), dp(20))
            }
            box.addView(words(getString(R.string.projects_empty_title), 16f, palette.text).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) })
            box.addView(words(getString(R.string.projects_empty_body, friendlyPath(home)), 13f, palette.muted), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            box.addView(GitUi.smallButton(this, palette, getString(R.string.projects_create_first), true) {
                createProject()
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) })
            list.addView(box)
            return
        }

        // Info strip
        list.addView(
            words(resources.getQuantityString(R.plurals.projects_count_in, projects.size, projects.size, friendlyPath(home)), 12f, palette.muted)
                .apply { setPadding(dp(4), 0, dp(4), dp(8)) },
        )

        for (project in projects) {
            list.addView(projectCard(project), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
    }

    private fun projectCard(project: ProjectInfo): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.surface, 14f, palette.outline)
            setPadding(dp(12), dp(12), dp(12), dp(10))
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { openProject(project) }
        }
        head.addView(
            ImageView(this).apply {
                setImageDrawable(VectorIcon(Icon.FOLDER, dp(22)))
                setColorFilter(palette.accent)
            },
            LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) },
        )
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(words(project.name, 15f, palette.text).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (project.hasGit) {
            titleRow.addView(pill(getString(R.string.projects_git_badge), palette.accentSoft, palette.accent), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        }
        info.addView(titleRow)
        val fileLabel = resources.getQuantityString(R.plurals.projects_file_count, project.fileCount, project.fileCount)
        info.addView(
            words(
                "$fileLabel · ${Projects.formatSize(project.sizeBytes)} · ${dateFormat.format(Date(project.lastModified))}",
                11.5f,
                palette.muted,
            ),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) },
        )
        info.addView(
            words(friendlyPath(project.folder), 11f, palette.muted).apply {
                typeface = Typeface.MONOSPACE
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.START
            },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) },
        )
        head.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(head)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }
        actions.addView(GitUi.smallButton(this, palette, getString(R.string.common_open), true) { openProject(project) })
        actions.addView(GitUi.smallButton(this, palette, getString(R.string.projects_export_zip)) { startExport(project) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        actions.addView(GitUi.smallButton(this, palette, getString(R.string.common_share)) { shareZip(project) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        actions.addView(Icons.button(this, Icon.MORE_VERT, getString(R.string.common_more_actions), palette.muted) { moreMenu(project) }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(4) })
        card.addView(actions)
        return card
    }

    private fun openProject(project: ProjectInfo) {
        val app = Assistant.app()
        if (intent.getBooleanExtra(EXTRA_FOR_AGENT, false)) {
            ToolFolders.keep(this, ToolFolders.AGENT, project.folder.absolutePath)
            finish()
        } else if (app != null) {
            app.assistantOpenFolder(project.folder.absolutePath)
            finish()
        } else {
            copy(getString(com.whatcode.R.string.sc_clip_project), project.folder.absolutePath)
        }
    }

    private fun createProject() {
        if (!StorageAccess.granted(this)) {
            Toast.makeText(this, getString(R.string.projects_access_first), Toast.LENGTH_LONG).show()
            StorageAccess.openSettings(this)
            return
        }
        askName(this, Typeface.DEFAULT, getString(R.string.projects_new_dialog_title), "", getString(R.string.common_create)) { name ->
            try {
                Projects.create(projectsHome(), name)
                refresh()
            } catch (e: Exception) {
                Toast.makeText(this, e.message ?: getString(R.string.projects_create_failed), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startExport(project: ProjectInfo) {
        pendingExport = project
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "${project.name}.zip")
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_EXPORT)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val project = pendingExport ?: return
        pendingExport = null
        if (requestCode != REQ_EXPORT || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        Thread {
            val done = runCatching {
                contentResolver.openOutputStream(uri)?.use { out ->
                    Projects.zipToStream(project.folder, out)
                } ?: throw IllegalStateException(getString(com.whatcode.R.string.sc_no_destination))
            }
            runOnUiThread {
                if (done.isSuccess) Toast.makeText(this, getString(R.string.projects_exported, project.name), Toast.LENGTH_LONG).show()
                else Toast.makeText(this, getString(R.string.projects_export_failed, done.exceptionOrNull()?.message.orEmpty()), Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun shareZip(project: ProjectInfo) {
        Toast.makeText(this, getString(R.string.projects_preparing_zip, project.name), Toast.LENGTH_SHORT).show()
        Thread {
            val dir = File(cacheDir, "exports").apply { mkdirs() }
            val out = File(dir, "${project.name}.zip")
            val done = runCatching { Projects.zip(project.folder, out) }
            runOnUiThread {
                if (done.isSuccess) {
                    if (!SharedFiles.share(this, listOf(out))) {
                        Toast.makeText(this, getString(R.string.projects_no_share_app), Toast.LENGTH_LONG).show()
                    }
                } else {
                    Toast.makeText(this, getString(R.string.projects_zip_failed, done.exceptionOrNull()?.message.orEmpty()), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun moreMenu(project: ProjectInfo) {
        GitUi.choose(this, project.name, listOf(getString(R.string.projects_copy_path), getString(R.string.common_rename), getString(R.string.projects_delete_menu))) { i ->
            when (i) {
                0 -> copy(getString(R.string.projects_copy_path), project.folder.absolutePath)
                1 -> askName(this, Typeface.DEFAULT, getString(R.string.projects_rename_dialog_title), project.name, getString(R.string.common_rename)) { newName ->
                    val target = File(project.folder.parentFile, newName.trim())
                    if (target.exists()) {
                        Toast.makeText(this, getString(R.string.projects_rename_exists, newName), Toast.LENGTH_LONG).show()
                    } else if (project.folder.renameTo(target)) {
                        refresh()
                    } else {
                        Toast.makeText(this, getString(R.string.projects_rename_failed), Toast.LENGTH_LONG).show()
                    }
                }
                2 -> {
                    val d = AppTheme.dialogBuilder(this)
                        .setTitle(getString(R.string.projects_delete_title, project.name))
                        .setMessage(getString(R.string.projects_delete_message, project.name, project.fileCount))
                        .setPositiveButton(getString(R.string.common_delete)) { _, _ ->
                            Thread {
                                val ok = runCatching { FileOps.delete(project.folder) }.isSuccess
                                runOnUiThread {
                                    if (ok) refresh()
                                    else Toast.makeText(this, getString(R.string.projects_delete_failed), Toast.LENGTH_LONG).show()
                                }
                            }.start()
                        }
                        .setNegativeButton(getString(R.string.common_cancel), null)
                        .show()
                    AppTheme.styleDialog(d, this)
                }
            }
        }
    }

    companion object {
        const val EXTRA_FOR_AGENT = "for_agent"
        private const val REQ_EXPORT = 7041
    }
}
