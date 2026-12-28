package com.whatcode.assistant

import com.whatcode.settings.ValueStore

/**
 * The types of thing the assistant can do. A type that is not [automatable] is asked about every time, because it can
 * destroy something or its effect cannot be known.
 */
enum class ActionKind(val key: String, val label: String, val about: String, val automatable: Boolean = true) {
    SEND("send", "Send to the service", "Your request and the screen text it needs"),
    SEND_CONTEXT("send_context", "Send code context", "Problems, symbols and hierarchy names of the file on screen, with your request"),
    NAVIGATE("navigate", "Move around the app", "Open screens, panels, settings pages and files"),
    APP_ACTION("app_action", "Harmless app actions", "Such as read-only, split view or a new terminal tab"),
    EDIT_TEXT("edit_text", "Type into the editor or a field", "Changes you can undo"),
    MEMORY("memory", "Remember notes about a project", "Lines the agent adds to the project memory, which you can edit"),
    READ_SCREEN("read_screen", "Read the screen", "The text and controls that are showing"),
    READ_FILES("read_files", "Read project files", "List and read files of the open folder"),
    PROPOSE("propose", "Propose file changes", "Shown for review; nothing changes until you accept it"),
    CREATE_FILE("create_file", "Create new files", "Only files that do not exist yet"),
    READ_COMMAND("read_command", "Look-only commands", "Commands such as ls, cat and grep"),
    RUN_CODE("run_code", "Run code in the sandbox", "JavaScript with no files and no network"),
    SUBAGENT("subagent", "Start a helper agent", "It sends its own requests to the service and asks before changing files like the agent"),
    WEB("web", "Search and read the web", "The words searched for and the addresses opened are sent to those sites"),
    TEST_LOCAL("test_local", "Test local pages", "Open, click and type in pages of the project or served by this phone"),
    TEST_WEB("test_web", "Test other websites", "Clicks and typing on a site can send or change things there", false),
    PLAN("plan", "Approve the agent's plan", "The files and commands one task may use without asking again", false),
    REVIEW("review", "Review the agent's file changes", "Each file the agent writes or deletes is shown first", false),
    CONTROL("control", "Tap a control", "Its effect cannot be known in advance", false),
    SENSITIVE("sensitive", "Other app actions", "Saving, closing, running, Git and plugins", false),
    PERSONAL("personal", "Save or delete in your lists", "To-dos, notes, websites, routines and facts about you", false),
    COMMAND("command", "Run commands", "Any terminal command without asking, even one that deletes files or uses the network"),
    CHANGE_FILE("change_file", "Overwrite or delete files", "May not be reversible", false),
}

enum class Decision { ACCEPT, DENY, ALWAYS }

/**
 * What the person chose to automate. Kept in a file of its own that is in no backup, settings export or sync, so that
 * an imported file can never grant the assistant anything. No Android here (unit tested).
 */
class Permissions(private val store: ValueStore) {

    fun automatic(kind: ActionKind): Boolean = kind.automatable && (
        store.get(kind.key) == true ||
            // Whoever lets every command run has let the look-only ones run too.
            kind == ActionKind.READ_COMMAND && store.get(ActionKind.COMMAND.key) == true
        )

    fun set(kind: ActionKind, always: Boolean) = store.put(kind.key, if (always && kind.automatable) true else null)

    fun revokeAll() = ActionKind.values().forEach { store.put(it.key, null) }

    companion object {
        /** The Agent's, under the name used before it and the Assistant were split. */
        const val FILE = "assistant_permissions"

        /** The Assistant's. It starts empty, so nothing runs unasked there until the person says so. */
        const val BUBBLE_FILE = "bubble_permissions"
    }
}
