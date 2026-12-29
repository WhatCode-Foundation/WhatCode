package com.whatcode.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.whatcode.terminal.TerminalFolders
import java.io.File

/** The folders Git and the Agent work in: each keeps its own, apart from the code editor's. */
object ToolFolders {
    const val GIT = "git_folder"
    const val AGENT = "agent_folder"

    private fun prefs(context: Context) = context.getSharedPreferences("tools", Context.MODE_PRIVATE)

    /** The folder kept under [key], or null when none was opened or it is gone. */
    fun get(context: Context, key: String): String? = prefs(context).getString(key, null)?.takeIf { File(it).isDirectory }

    fun keep(context: Context, key: String, path: String) = prefs(context).edit().putString(key, path).apply()

    /** The system's folder chooser. */
    fun chooser(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)

    /** The path of the folder chosen in [chooser], or null when it has none on this phone. */
    fun path(uri: Uri): String? =
        runCatching { TerminalFolders.fromDocumentId(DocumentsContract.getTreeDocumentId(uri)) }.getOrNull()
}
