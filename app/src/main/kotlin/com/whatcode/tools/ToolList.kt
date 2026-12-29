package com.whatcode.tools

/** The tools a person can keep or remove, in the order they are offered at first. No Android here (unit tested). */
enum class Tool(val key: String) {
    EDITOR("editor"), EXPLORER("explorer"), TERMINAL("terminal"), TERMUX("termux"), AGENT("agent"),
    ASSISTANT("assistant"), PLUGINS("plugins"), API("api"), SQL("sql"), DATABASE("database"), REMOTE("remote"),
    GIT("git"), CI("ci");

    /** Kept on until the app can start on another tool's screen. */
    val locked: Boolean get() = this == EDITOR || this == EXPLORER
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
) {
    fun on(tool: Tool): Boolean = tool.locked || tool !in off

    /** A locked tool stays on. */
    fun set(tool: Tool, on: Boolean): ToolChoices = when {
        on -> copy(off = off - tool)
        tool.locked -> this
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
        /** From the saved comma lists. Unknown names are skipped and missing ones join at the end. */
        fun read(order: String?, off: String?, railOrder: String?, railHidden: String?): ToolChoices {
            fun <T> named(text: String?, all: List<T>, key: (T) -> String) =
                text.orEmpty().split(',').mapNotNull { name -> all.firstOrNull { key(it) == name } }.distinct()
            val tools = Tool.values().toList()
            val buttons = RailButton.values().toList()
            val savedTools = named(order, tools) { it.key }
            val savedButtons = named(railOrder, buttons) { it.key }
            return ToolChoices(
                savedTools + (tools - savedTools.toSet()),
                named(off, tools) { it.key }.filterNot { it.locked }.toSet(),
                savedButtons + (buttons - savedButtons.toSet()),
                named(railHidden, buttons) { it.key }.toSet(),
            )
        }
    }
}
