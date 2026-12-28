package com.whatcode.files

import org.junit.Assert.assertEquals
import org.junit.Test

class PinnedTabsTest {

    private val pinned = { name: String -> name.startsWith("*") }

    @Test
    fun pinnedTabsComeFirstAndKeepTheirOrder() {
        assertEquals(listOf("*b", "*d", "a", "c"), PinnedTabs.ordered(listOf("a", "*b", "c", "*d"), pinned))
    }

    @Test
    fun bulkCloseLeavesPinnedTabsAndTheKeptOne() {
        val tabs = listOf("*a", "b", "c")
        assertEquals(listOf("b", "c"), PinnedTabs.closable(tabs, pinned))
        assertEquals(listOf("c"), PinnedTabs.closable(tabs, pinned, keep = tabs[1]))
    }
}
