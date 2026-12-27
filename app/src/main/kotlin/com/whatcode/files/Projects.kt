package com.whatcode.files

import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Metadata about one project folder under [Projects.HOME]. */
data class ProjectInfo(
    val name: String,
    val folder: File,
    val fileCount: Int,
    val sizeBytes: Long,
    val lastModified: Long,
    val hasGit: Boolean,
)

/** Making, listing, and exporting projects in the folder that holds them. No Android here (unit tested). */
object Projects {

    /** The name of the folder on the phone's storage that new projects go in. */
    const val HOME = "WhatCodeProjects"

    private val SKIP_IN_ZIP = setOf("node_modules", ".gradle")

    fun create(home: File, name: String): File {
        if (!home.isDirectory && !home.mkdirs()) throw FileOpException("Couldn't create ${home.name}")
        val project = FileOps.createFolder(home, name.trim())
        FileOps.createFile(project, "README.md").writeText("# ${project.name}\n")
        return project
    }

    /** Lists all project folders under [home], most recently modified first. */
    fun list(home: File): List<ProjectInfo> {
        if (!home.isDirectory) return emptyList()
        return home.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }
            .orEmpty()
            .map { dir ->
                var files = 0
                var bytes = 0L
                var newest = dir.lastModified()
                dir.walkTopDown()
                    .onEnter { it == dir || (it.name != ".git" && it.name !in SKIP_IN_ZIP) }
                    .forEach { entry ->
                        if (entry.isFile) {
                            files++
                            bytes += entry.length()
                        }
                        if (entry.lastModified() > newest) newest = entry.lastModified()
                    }
                ProjectInfo(
                    name = dir.name,
                    folder = dir,
                    fileCount = files,
                    sizeBytes = bytes,
                    lastModified = newest,
                    hasGit = File(dir, ".git").exists(),
                )
            }
            .sortedByDescending { it.lastModified }
    }

    /** Writes [project] as a ZIP archive into [out], skipping heavy dependency caches. */
    fun zipToStream(project: File, out: OutputStream) {
        ZipOutputStream(out.buffered()).use { zip ->
            val root = project.canonicalFile
            project.walkTopDown()
                .onEnter { it == project || it.name !in SKIP_IN_ZIP }
                .filter { it.isFile }
                .forEach { file ->
                    val canonical = file.canonicalFile
                    if (!canonical.startsWith(root)) return@forEach
                    val rel = "${project.name}/${canonical.relativeTo(root).path.replace(File.separatorChar, '/')}"
                    val entry = ZipEntry(rel).apply { time = file.lastModified() }
                    zip.putNextEntry(entry)
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
        }
    }

    /** Exports [project] to [targetZip]. */
    fun zip(project: File, targetZip: File): File {
        targetZip.parentFile?.mkdirs()
        targetZip.outputStream().use { zipToStream(project, it) }
        return targetZip
    }

    fun formatSize(bytes: Long): String = when {
        bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576f)
        bytes >= 1_024L -> "%.1f KB".format(bytes / 1_024f)
        else -> "$bytes B"
    }
}
