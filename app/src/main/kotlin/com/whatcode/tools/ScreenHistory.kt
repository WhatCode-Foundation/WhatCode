package com.whatcode.tools

/** The screens that were visited, the showing one last, for Back. No Android here (unit tested). */
class ScreenHistory {

    private val screens = ArrayList<Tool>()

    fun show(screen: Tool) {
        screens.remove(screen)
        screens.add(screen)
    }

    fun remove(screen: Tool) {
        screens.remove(screen)
    }

    fun all(): List<Tool> = screens.toList()

    fun restore(saved: List<Tool>) {
        screens.clear()
        screens.addAll(saved)
    }

    fun clear() = screens.clear()

    /**
     * The screen Back goes to, or null to leave the app: from [start], the screen the app opened on, and from the
     * first screen visited. A file opened from outside goes back to [start] when that is the editor or the explorer.
     */
    fun back(start: Tool, available: (Tool) -> Boolean): Tool? {
        val current = screens.lastOrNull() ?: return null
        if (current == start) return null
        screens.removeAt(screens.lastIndex)
        screens.removeAll { !available(it) }
        screens.lastOrNull()?.let { return it }
        if ((start == Tool.EDITOR || start == Tool.EXPLORER) && available(start)) return start
        screens.add(current)
        return null
    }
}
