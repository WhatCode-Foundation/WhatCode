package com.whatcode.assistant

/**
 * How much an action can do, decided by the app and never by the model. Both lists name what is known to be harmless;
 * anything else is treated as able to destroy something. No Android here (unit tested).
 */
object Risk {

    private val LOOKERS = setOf(
        "ls", "pwd", "cat", "head", "tail", "wc", "grep", "find", "echo", "stat", "du", "df", "whoami", "uname", "which",
        "cut", "basename", "dirname", "realpath",
    )
    /** Letters, digits and a few marks the shell never rewrites: no quotes, escapes, globs or second commands. */
    private val PLAIN = Regex("[A-Za-z0-9_./=,:@%+ \t-]+")
    private val FIND_ACTIONS = listOf("-delete", "-exec", "-ok", "-fprint", "-fls")

    /** A single known program that only reads, with plain words that stay inside the folder it starts in. */
    fun command(line: String): ActionKind {
        val text = line.trim()
        if (!PLAIN.matches(text)) return ActionKind.COMMAND
        val words = text.split(Regex("[ \t]+"))
        val program = words.first()
        if (program !in LOOKERS) return ActionKind.COMMAND
        val rest = words.drop(1)
        val acts = program == "find" && rest.any { w -> FIND_ACTIONS.any { w.startsWith(it) } }
        val outside = rest.any {
            it.startsWith("/") || ".." in it || "=/" in it || (it.startsWith("-") && "/" in it) || "files0-from" in it
        }
        // These options follow links, which can lead out of the folder.
        val follows = rest.any { w ->
            w == "-follow" || w == "--dereference" || w == "--dereference-recursive" || w == "--follow" ||
                (w.startsWith("-") && !w.startsWith("--") && program != "find" && w.any { it == 'L' || it == 'R' }) ||
                (program == "find" && w == "-L")
        }
        return if (acts || outside || follows) ActionKind.COMMAND else ActionKind.READ_COMMAND
    }

    private val MOVES = setOf(
        "app.sidebar", "app.terminalpanel", "app.remote", "app.trash", "app.pulls",
        "menu.files", "menu.quickjump", "menu.findfile", "menu.recent", "menu.settings", "task.problems",
    )
    private val HARMLESS = setOf("app.bookmarkfolder", "app.newterminal", "menu.readonly", "menu.split", "menu.preview", "menu.new")

    /** The kind of the palette command [id]. */
    fun appCommand(id: String): ActionKind = when {
        id in MOVES || id.startsWith("panel.") || id.startsWith("settings") -> ActionKind.NAVIGATE
        id in HARMLESS -> ActionKind.APP_ACTION
        else -> ActionKind.SENSITIVE
    }
}
