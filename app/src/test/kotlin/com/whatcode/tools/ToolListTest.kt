package com.whatcode.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolListTest {

    @Test
    fun everythingIsOnAtFirst() {
        val choices = ToolChoices.read(null, null, null, null)
        assertTrue(Tool.values().all(choices::on))
        assertEquals(RailButton.values().toList(), choices.rail())
    }

    @Test
    fun removingAToolHidesWhatNeedsItAndItsButton() {
        val choices = ToolChoices().set(Tool.TERMINAL, false).set(Tool.GIT, false)
        assertTrue(choices.on(Tool.TERMUX))
        assertFalse(RailButton.GIT in choices.rail())
        assertFalse(RailButton.RUN in choices.rail())
        assertTrue(RailButton.GIT in choices.set(Tool.GIT, true).rail())
    }

    @Test
    fun theEditorAndExplorerStay() {
        assertTrue(ToolChoices().set(Tool.EDITOR, false).on(Tool.EDITOR))
        assertTrue(ToolChoices.read(null, "editor,explorer", null, null).on(Tool.EXPLORER))
    }

    @Test
    fun theLastSideBarButtonStays() {
        var choices = ToolChoices()
        for (button in RailButton.values()) choices = choices.setRail(button, false)
        assertEquals(1, choices.rail().size)
    }

    @Test
    fun theSideBarIsNeverEmpty() {
        var choices = ToolChoices()
        for (button in RailButton.values()) if (button != RailButton.RUN) choices = choices.setRail(button, false)
        assertEquals(listOf(RailButton.FILES), choices.set(Tool.TERMINAL, false).rail())
    }

    @Test
    fun savedOrderIsKeptAndNewToolsJoinAtTheEnd() {
        val choices = ToolChoices.read("git,nothing,editor", null, "search", null)
        assertEquals(listOf(Tool.GIT, Tool.EDITOR, Tool.EXPLORER), choices.order.take(3))
        assertEquals(Tool.values().size, choices.order.size)
        assertEquals(RailButton.SEARCH, choices.rail().first())
        assertEquals(Tool.EDITOR, choices.move(Tool.EDITOR, -5).order.first())
    }
}
