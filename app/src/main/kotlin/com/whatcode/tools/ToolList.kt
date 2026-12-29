package com.whatcode.tools

/** The tools a person can keep or remove, in the order they are offered at first. No Android here (unit tested). */
enum class Tool(val key: String) {
    EDITOR("editor"), EXPLORER("explorer"), TERMINAL("terminal"), TERMUX("termux"), AGENT("agent"),
    ASSISTANT("assistant"), PLUGINS("plugins"), API("api"), SQL("sql"), DATABASE("database"), REMOTE("remote"),
    GIT("git"), CI("ci");

    /** It has its own entry in the side bar's tool list. */
    val listed: Boolean get() = this != TERMUX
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
    /** The order of the list of screens once plugins' screens are placed among the tools. */
    val mix: List<String> = emptyList(),
    /** The plugins whose screens are removed from the list. */
    val screenOff: Set<String> = emptySet(),
    /** The plugin whose screen the app opens on, in place of [start]. */
    val startPlugin: String? = null,
) {
    /** The chosen start screen; null for the one used last. */
    val startKey: String? get() = startPlugin?.let { PLUGIN + it } ?: start?.key

    fun withStart(key: String?): ToolChoices =
        if (key != null && key.startsWith(PLUGIN)) copy(start = null, startPlugin = key.removePrefix(PLUGIN))
        else copy(start = Tool.values().firstOrNull { it.key == key }, startPlugin = null)

    /** The key of the screen the app opens on; [plugins] are those that have a screen. */
    fun opening(last: String?, plugins: List<String>): String =
        (startKey ?: last)?.takeIf { onKey(it) && (!it.startsWith(PLUGIN) || it.removePrefix(PLUGIN) in plugins) }
            ?: startScreen(null).key

    fun on(tool: Tool): Boolean = tool !in off

    /** False for the last tool that is on. */
    fun removable(tool: Tool): Boolean = Tool.values().any { it != tool && on(it) }

    /** Where the app opens: the chosen screen, or else the first one in the person's order. */
    fun startScreen(last: Tool?): Tool =
        (start ?: last)?.takeIf { on(it) } ?: order.firstOrNull { on(it) } ?: Tool.EXPLORER

    /** Whether there is nothing to switch between; [plugins] are those that have a screen. */
    fun single(plugins: List<String> = emptyList()): Boolean = shownScreens(plugins).size <= 1

    /**
     * Every tool and plugin screen in the person's order, as keys. The tools keep the order of [order], and a plugin
     * screen that was never moved comes last.
     */
    fun screens(plugins: List<String>): List<String> {
        val known = order.map { it.key } + plugins.map { PLUGIN + it }
        val saved = mix.filter { it in known }
        val tools = order.iterator()
        return (saved + (known - saved.toSet())).map { if (it.startsWith(PLUGIN)) it else tools.next().key }
    }

    /** Whether the tool or plugin screen of [key] is on. */
    fun onKey(key: String): Boolean =
        if (key.startsWith(PLUGIN)) on(Tool.PLUGINS) && key.removePrefix(PLUGIN) !in screenOff
        else Tool.values().any { it.key == key && on(it) }

    /** What the list of screens in the side bar shows. */
    fun shownScreens(plugins: List<String>): List<String> =
        screens(plugins).filter { key -> onKey(key) && Tool.values().none { it.key == key && !it.listed } }

    fun setScreen(plugin: String, on: Boolean): ToolChoices = copy(screenOff = if (on) screenOff - plugin else screenOff + plugin)

    fun moveScreen(key: String, by: Int, plugins: List<String>): ToolChoices {
        val list = moved(screens(plugins), key, by)
        return copy(
            order = list.mapNotNull { name -> Tool.values().firstOrNull { it.key == name } },
            // The places of plugins that are not there just now are kept.
            mix = list + mix.filter { it !in list },
        )
    }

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
        const val PLUGIN = "plugin:"

        /** From the saved comma lists. Unknown names are skipped and missing ones join at the end. */
        fun read(
            order: String?, off: String?, railOrder: String?, railHidden: String?, start: String? = null,
            mix: String? = null, screenOff: String? = null,
        ): ToolChoices {
            fun words(text: String?) = text.orEmpty().split(',').filter { it.isNotEmpty() }.distinct()
            fun <T> named(text: String?, all: List<T>, key: (T) -> String) =
                text.orEmpty().split(',').mapNotNull { name -> all.firstOrNull { key(it) == name } }.distinct()
            val tools = Tool.values().toList()
            val buttons = RailButton.values().toList()
            val savedTools = named(order, tools) { it.key }
            val savedButtons = named(railOrder, buttons) { it.key }
            var removed = named(off, tools) { it.key }.toSet()
            if (tools.none { it !in removed }) removed = removed - Tool.EXPLORER
            return ToolChoices(
                savedTools + (tools - savedTools.toSet()),
                removed,
                savedButtons + (buttons - savedButtons.toSet()),
                named(railHidden, buttons) { it.key }.toSet(),
                if (start == LAST || start?.startsWith(PLUGIN) == true) null else tools.firstOrNull { it.key == start } ?: Tool.EXPLORER,
                words(mix),
                words(screenOff).toSet(),
                start?.takeIf { it.startsWith(PLUGIN) }?.removePrefix(PLUGIN),
            )
        }
    }
}
