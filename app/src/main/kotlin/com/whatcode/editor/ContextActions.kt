package com.whatcode.editor

/** Which entries the editor's right-click menu has; what cannot be done is left out. */
object ContextActions {
    enum class Action(val title: String) {
        CUT("Cut"),
        COPY("Copy"),
        PASTE("Paste"),
        DEFINITION("Go to definition"),
        RENAME("Rename symbol"),
        FORMAT("Format document"),
        FORMAT_SELECTION("Format selection"),
    }

    class State(
        val readOnly: Boolean = false,
        val empty: Boolean = false,
        val selection: Boolean = false,
        /** Cut and copy with nothing selected take the whole line. */
        val wholeLine: Boolean = false,
        val clipboard: Boolean = false,
        val onName: Boolean = false,
        val definition: Boolean = false,
        val rename: Boolean = false,
        val format: Boolean = false,
        val formatSelection: Boolean = false,
    )

    fun of(s: State): List<Action> {
        val copies = !s.empty && (s.selection || s.wholeLine)
        val writes = !s.readOnly
        return Action.values().filter {
            when (it) {
                Action.CUT -> copies && writes
                Action.COPY -> copies
                Action.PASTE -> writes && s.clipboard
                Action.DEFINITION -> s.definition && s.onName
                Action.RENAME -> s.rename && s.onName && writes
                Action.FORMAT -> s.format && writes && !s.empty
                Action.FORMAT_SELECTION -> s.formatSelection && s.selection && writes
            }
        }
    }
}
