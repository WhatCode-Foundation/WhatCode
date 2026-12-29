package com.whatcode.tools

/** The keys of the screens that were visited, the showing one last, for Back. No Android here (unit tested). */
class ScreenHistory {

    private val screens = ArrayList<String>()

    fun show(screen: String) {
        screens.remove(screen)
        screens.add(screen)
    }

    fun remove(screen: String) {
        screens.remove(screen)
    }

    fun all(): List<String> = screens.toList()

    fun restore(saved: List<String>) {
        screens.clear()
        screens.addAll(saved)
    }

    fun clear() = screens.clear()

    /**
     * The screen Back goes to, or null to leave the app: from [start], the screen the app opened on, and from the
     * first screen visited. A file opened from outside goes back to [start] when that is the editor or the explorer.
     */
    fun back(start: String, available: (String) -> Boolean): String? {
        val current = screens.lastOrNull() ?: return null
        if (current == start) return null
        screens.removeAt(screens.lastIndex)
        screens.removeAll { !available(it) }
        screens.lastOrNull()?.let { return it }
        if ((start == Tool.EDITOR.key || start == Tool.EXPLORER.key) && available(start)) return start
        screens.add(current)
        return null
    }
}
