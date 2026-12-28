package com.whatcode.files

/** The order of tabs when some are pinned, and which ones a bulk close may take. No Android here (unit tested). */
object PinnedTabs {

    /** Pinned tabs first. Each group keeps its own order, so a newly pinned tab goes to the end of the pinned ones. */
    fun <T> ordered(tabs: List<T>, pinned: (T) -> Boolean): List<T> = tabs.sortedByDescending(pinned)

    /** The tabs that "Close others" and "Close all" close: never a pinned one, and never [keep]. */
    fun <T> closable(tabs: List<T>, pinned: (T) -> Boolean, keep: T? = null): List<T> =
        tabs.filter { !pinned(it) && it !== keep }
}
