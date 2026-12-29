package com.whatcode.tools

/** The tools a person can keep or remove, in the order they are offered at first. No Android here (unit tested). */
enum class Tool(val key: String) {
    EDITOR("editor"), EXPLORER("explorer"), TERMINAL("terminal"), TERMUX("termux"), AGENT("agent"),
    ASSISTANT("assistant"), PLUGINS("plugins"), API("api"), SQL("sql"), DATABASE("database"), REMOTE("remote"),
    GIT("git"), CI("ci");

    /** A screen of the main window: the app can start on it, and at least one of these stays on. */
    val screen: Boolean get() = this in setOf(EDITOR, EXPLORER, TERMINAL, TERMUX, AGENT, ASSISTANT)

    /** It has its own entry in the side bar's tool list. */
    val listed: Boolean get() = this !in setOf(TERMUX, DATABASE, REMOTE, GIT, CI)
}

/** The buttons of the code editor's side bar, and the tool each one belongs to, when it is not the editor's own. */
enum class RailButton(val key: String, val tool: Tool? = null) {
    FILES("files"), SEARCH("search"), RUN("run", Tool.TERMINAL), GIT("git", Tool.GIT), PLUGINS("plugins", Tool.PLUGINS),
    AGENT("agent", Tool.AGENT), ASSISTANT("assistant", Tool.ASSISTANT),
}

/** Which tools are on, their order, and the same for the side bar's buttons. */
data class ToolChoices(
    val order: List<Tool> = Tool.values().toList(),
    val off: Set<Tool> = emptySet(),
    val railOrder: List<RailButton> = RailButton.values().toList(),
    val railHidden: Set<RailButton> = emptySet(),
    /** The screen the app opens on; null for the one used last. */
    val start: Tool? = Tool.EXPLORER,
) {
    fun on(tool: Tool): Boolean = tool !in off

    /** False for the last screen that is on. */
    fun removable(tool: Tool): Boolean = !tool.screen || Tool.values().any { it != tool && it.screen && on(it) }

    /** Where the app opens: the chosen screen, or else the first one in the person's order. */
    fun startScreen(last: Tool?): Tool =
        (start ?: last)?.takeIf { it.screen && on(it) } ?: order.firstOrNull { it.screen && on(it) } ?: Tool.EXPLORER

    /** Whether there is nothing to switch between. */
    fun single(): Boolean = order.count { it.listed && on(it) } <= 1

    fun set(tool: Tool, on: Boolean): ToolChoices = when {
        on -> copy(off = off - tool)
        !removable(tool) -> this
        else -> copy(off = off + tool)
    }

    fun move(tool: Tool, by: Int): ToolChoices = copy(order = moved(order, tool, by))

    fun move(button: RailButton, by: Int): ToolChoices = copy(railOrder = moved(railOrder, button, by))

    /** The side bar's buttons that show, in order. */
    fun rail(): List<RailButton> = railOrder.filter { it !in railHidden && it.tool?.let(::on) != false }
        // Removing tools can take the last button that was left, and the files then come back.
        .ifEmpty { listOf(RailButton.FILES) }

    /** The last button that shows cannot be hidden. */
    fun setRail(button: RailButton, shown: Boolean): ToolChoices = when {
        shown -> copy(railHidden = railHidden - button)
        rail() == listOf(button) -> this
        else -> copy(railHidden = railHidden + button)
    }

    private fun <T> moved(list: List<T>, item: T, by: Int): List<T> {
        val from = list.indexOf(item)
        val to = (from + by).coerceIn(0, list.lastIndex)
        return list.toMutableList().apply { add(to, removeAt(from)) }
    }

    companion object {
        const val LAST = "last"

        /** From the saved comma lists. Unknown names are skipped and missing ones join at the end. */
        fun read(order: String?, off: String?, railOrder: String?, railHidden: String?, start: String? = null): ToolChoices {
            fun <T> named(text: String?, all: List<T>, key: (T) -> String) =
                text.orEmpty().split(',').mapNotNull { name -> all.firstOrNull { key(it) == name } }.distinct()
            val tools = Tool.values().toList()
            val buttons = RailButton.values().toList()
            val savedTools = named(order, tools) { it.key }
            val savedButtons = named(railOrder, buttons) { it.key }
            var removed = named(off, tools) { it.key }.toSet()
            if (tools.none { it.screen && it !in removed }) removed = removed - Tool.EXPLORER
            return ToolChoices(
                savedTools + (tools - savedTools.toSet()),
                removed,
                savedButtons + (buttons - savedButtons.toSet()),
                named(railHidden, buttons) { it.key }.toSet(),
                if (start == LAST) null else tools.firstOrNull { it.key == start } ?: Tool.EXPLORER,
            )
        }
    }
}
