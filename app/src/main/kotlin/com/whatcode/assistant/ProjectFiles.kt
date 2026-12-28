package com.whatcode.assistant

import java.io.File

/** The files of the open folder, and nothing outside it: links and `..` are followed before the check. */
class ProjectFiles(folder: File) {

    private val root = folder.canonicalFile

    fun resolve(path: String): File {
        val asked = File(path.ifEmpty { "." })
        val file = (if (asked.isAbsolute) asked else File(root, asked.path)).canonicalFile
        if (file != root && !file.path.startsWith(root.path + File.separator)) throw ToolError("That is outside the project folder.")
        return file
    }

    fun list(path: String): String {
        val dir = resolve(path)
        val all = dir.listFiles() ?: throw ToolError("That is not a folder.")
        val shown = all.sortedBy { it.name }.take(MAX_ENTRIES).joinToString("\n") { if (it.isDirectory) it.name + "/" else it.name }
        return if (all.size > MAX_ENTRIES) "$shown\n(${all.size - MAX_ENTRIES} more)" else shown.ifEmpty { "(empty)" }
    }

    fun read(path: String, most: Long = MAX_BYTES): String {
        val file = resolve(path)
        if (!file.isFile) throw ToolError("There is no such file.")
        if (file.length() > most) throw ToolError("That file is too large. Give offset and limit to read a part of it.")
        return file.readText()
    }

    /** The step that writes [content]. Overwriting is a different kind from creating, and each checks again when it runs. */
    fun write(path: String, content: String): Step {
        val file = resolve(path)
        if (file.isDirectory) throw ToolError("That is a folder.")
        val exists = file.exists()
        val runsLater = file.path.removePrefix(root.path).split(File.separatorChar).any { it.startsWith(".") } || file.name == "whatcode.tasks.json"
        return Step(
            if (exists || runsLater) ActionKind.CHANGE_FILE else ActionKind.CREATE_FILE,
            (if (exists) "Overwrite " else "Create ") + file.name,
            "${file.path}\n\n$content",
        ) {
            if (resolve(path) != file || file.exists() != exists) throw ToolError("The file changed while waiting. Ask again.")
            file.parentFile?.mkdirs()
            file.writeText(content)
            "Saved ${content.length} characters."
        }
    }

    fun createFolder(path: String): Step {
        val file = resolve(path)
        if (file.exists()) throw ToolError("That already exists.")
        return Step(ActionKind.CREATE_FILE, "Create folder ${file.name}", file.path) {
            if (resolve(path) != file || !file.mkdirs()) throw ToolError("The folder could not be created.")
            "Created."
        }
    }

    fun delete(path: String): Step {
        val file = resolve(path)
        if (!file.isFile) throw ToolError("Only a single file can be deleted.")
        return Step(ActionKind.CHANGE_FILE, "Delete ${file.name}", "${file.path}\n\nThis cannot be undone.") {
            if (resolve(path) != file || !file.delete()) throw ToolError("The file could not be deleted.")
            "Deleted."
        }
    }

    companion object {
        private const val MAX_ENTRIES = 300
        const val MAX_BYTES = 200_000L

        /** The largest file a part of which can be read. */
        const val MAX_PART = 4_000_000L
    }
}
