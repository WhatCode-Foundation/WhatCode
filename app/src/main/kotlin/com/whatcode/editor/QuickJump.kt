package com.whatcode.editor

/** The rows of the quick jump list: the open tabs, then the symbols of the file on screen. */
object QuickJump {
    const val MAX_SYMBOLS = 100

    sealed class Row(val title: String) {
        class Header(title: String) : Row(title)
        class Tab(title: String, val index: Int, val active: Boolean) : Row(title)
        class Symbol(title: String, val offset: Int) : Row(title)
        /** Opens the full list with its filter box. */
        class More(title: String) : Row(title)
    }

    fun rows(tabs: List<String>, active: Int, symbols: List<Outline.Symbol>): List<Row> {
        val out = ArrayList<Row>()
        if (tabs.isNotEmpty()) {
            out.add(Row.Header("Open tabs"))
            tabs.forEachIndexed { i, name -> out.add(Row.Tab(name, i, i == active)) }
        }
        if (symbols.isNotEmpty()) {
            out.add(Row.Header("Symbols"))
            symbols.take(MAX_SYMBOLS).forEach {
                out.add(Row.Symbol("\u2007".repeat((it.indent / 2).coerceAtMost(6)) + it.name, it.offset))
            }
            if (symbols.size > MAX_SYMBOLS) out.add(Row.More("All ${symbols.size} symbols\u2026"))
        }
        return out
    }
}
