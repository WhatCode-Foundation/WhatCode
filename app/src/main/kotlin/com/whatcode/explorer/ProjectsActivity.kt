package com.whatcode.explorer

import android.app.Activity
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
            Icons.button(this, Icon.BACK, "Back", palette.text) { finish() },
            LinearLayout.LayoutParams(dp(40), dp(40)),
        )
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), 0, dp(8), 0)
        }
        heading.addView(words("Projects", 17f, palette.text).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) })
        locationText = words(friendlyPath(projectsHome()), 11.5f, palette.muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        heading.addView(locationText)
        heading.setOnClickListener { copy("Projects folder", projectsHome().absolutePath) }
        bar.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))

        val addBtn = TextView(this).apply {
            text = "+ New"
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
        this.text = text
        textSize = size
        setTextColor(color)
    }

    private fun pill(label: String, fill: Int, ink: Int) = TextView(this).apply {
        text = label
        textSize = 10f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(ink)
        background = rounded(fill, 999f)
        setPadding(dp(8), dp(2), dp(8), dp(2))
    }

    private fun copy(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, "Copied path", Toast.LENGTH_SHORT).show()
    }

    private fun friendlyPath(file: File): String {
        val ext = Environment.getExternalStorageDirectory().absolutePath
        return if (file.absolutePath.startsWith(ext)) {
            "Internal storage" + file.absolutePath.removePrefix(ext)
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
            box.addView(words("Storage access needed", 16f, palette.text).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) })
            box.addView(words("Turn on access to all files to view, create, and export projects in ${Projects.HOME}.", 13f, palette.muted), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            box.addView(GitUi.smallButton(this, palette, "Grant access", true) {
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
            box.addView(words("No projects yet", 16f, palette.text).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) })
            box.addView(words("New projects are saved to:\n${friendlyPath(home)}", 13f, palette.muted), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            box.addView(GitUi.smallButton(this, palette, "Create your first project", true) {
                createProject()
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) })
            list.addView(box)
            return
        }

        // Info strip
        list.addView(
            words("${projects.size} project${if (projects.size == 1) "" else "s"} in ${friendlyPath(home)}", 12f, palette.muted)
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
            titleRow.addView(pill("Git", palette.accentSoft, palette.accent), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        }
        info.addView(titleRow)
        info.addView(
            words(
                "${project.fileCount} file${if (project.fileCount == 1) "" else "s"} · ${Projects.formatSize(project.sizeBytes)} · ${dateFormat.format(Date(project.lastModified))}",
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
        actions.addView(GitUi.smallButton(this, palette, "Open", true) { openProject(project) })
        actions.addView(GitUi.smallButton(this, palette, "Export ZIP") { startExport(project) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        actions.addView(GitUi.smallButton(this, palette, "Share") { shareZip(project) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        actions.addView(Icons.button(this, Icon.MORE_VERT, "More actions", palette.muted) { moreMenu(project) }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(4) })
        card.addView(actions)
        return card
    }

    private fun openProject(project: ProjectInfo) {
        val app = Assistant.app()
        if (app != null) {
            app.assistantOpenFolder(project.folder.absolutePath)
            finish()
        } else {
            copy("Project path", project.folder.absolutePath)
        }
    }

    private fun createProject() {
        if (!StorageAccess.granted(this)) {
            Toast.makeText(this, "Turn on access to all files first.", Toast.LENGTH_LONG).show()
            StorageAccess.openSettings(this)
            return
        }
        askName(this, Typeface.DEFAULT, "New project", "", "Create") { name ->
            try {
                Projects.create(projectsHome(), name)
                refresh()
            } catch (e: Exception) {
                Toast.makeText(this, e.message ?: "Couldn't create the project.", Toast.LENGTH_LONG).show()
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
                } ?: throw IllegalStateException("Could not open destination file.")
            }
            runOnUiThread {
                if (done.isSuccess) Toast.makeText(this, "Exported ${project.name}.zip", Toast.LENGTH_LONG).show()
                else Toast.makeText(this, "Export failed: ${done.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun shareZip(project: ProjectInfo) {
        Toast.makeText(this, "Preparing ${project.name}.zip…", Toast.LENGTH_SHORT).show()
        Thread {
            val dir = File(cacheDir, "exports").apply { mkdirs() }
            val out = File(dir, "${project.name}.zip")
            val done = runCatching { Projects.zip(project.folder, out) }
            runOnUiThread {
                if (done.isSuccess) {
                    if (!SharedFiles.share(this, listOf(out))) {
                        Toast.makeText(this, "No app available to share this ZIP.", Toast.LENGTH_LONG).show()
                    }
                } else {
                    Toast.makeText(this, "Could not zip project: ${done.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun moreMenu(project: ProjectInfo) {
        GitUi.choose(this, project.name, listOf("Copy path", "Rename", "Delete project")) { i ->
            when (i) {
                0 -> copy("Project path", project.folder.absolutePath)
                1 -> askName(this, Typeface.DEFAULT, "Rename project", project.name, "Rename") { newName ->
                    val target = File(project.folder.parentFile, newName.trim())
                    if (target.exists()) {
                        Toast.makeText(this, "A project named $newName already exists.", Toast.LENGTH_LONG).show()
                    } else if (project.folder.renameTo(target)) {
                        refresh()
                    } else {
                        Toast.makeText(this, "Could not rename project.", Toast.LENGTH_LONG).show()
                    }
                }
                2 -> {
                    val d = AppTheme.dialogBuilder(this)
                        .setTitle("Delete ${project.name}?")
                        .setMessage("This permanently removes the folder and all ${project.fileCount} files inside it.")
                        .setPositiveButton("Delete") { _, _ ->
                            Thread {
                                val ok = runCatching { FileOps.delete(project.folder) }.isSuccess
                                runOnUiThread {
                                    if (ok) refresh()
                                    else Toast.makeText(this, "Could not delete project.", Toast.LENGTH_LONG).show()
                                }
                            }.start()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                    AppTheme.styleDialog(d, this)
                }
            }
        }
    }

    companion object {
        private const val REQ_EXPORT = 7041
    }
}
