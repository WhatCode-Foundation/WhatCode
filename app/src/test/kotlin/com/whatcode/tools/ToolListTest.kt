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
    fun oneScreenStays() {
        var choices = ToolChoices()
        for (tool in Tool.values()) choices = choices.set(tool, false)
        assertEquals(listOf(Tool.CI), Tool.values().filter { choices.on(it) })
        assertTrue(choices.single())
        assertTrue(ToolChoices.read(null, "editor,explorer,terminal,termux,agent,assistant,plugins,api,sql", null, null).on(Tool.EXPLORER))
    }

    @Test
    fun theStartScreenFallsBackToTheFirstOne() {
        assertEquals(Tool.EXPLORER, ToolChoices().startScreen(Tool.AGENT))
        assertEquals(Tool.AGENT, ToolChoices(start = null).startScreen(Tool.AGENT))
        assertEquals(Tool.EDITOR, ToolChoices().set(Tool.EXPLORER, false).startScreen(null))
        assertEquals(null, ToolChoices.read(null, null, null, null, ToolChoices.LAST).start)
    }

    @Test
    fun backGoesToTheScreenBeforeAndLeavesFromTheStart() {
        val history = ScreenHistory()
        listOf(Tool.EXPLORER.key, Tool.EDITOR.key, Tool.TERMINAL.key).forEach(history::show)
        assertEquals(Tool.EDITOR.key, history.back(Tool.EXPLORER.key) { true })
        assertEquals(Tool.EXPLORER.key, history.back(Tool.EXPLORER.key) { true })
        assertEquals(null, history.back(Tool.EXPLORER.key) { true })
    }

    @Test
    fun backSkipsRemovedScreens() {
        val history = ScreenHistory()
        listOf(Tool.AGENT.key, Tool.TERMINAL.key, Tool.EDITOR.key).forEach(history::show)
        assertEquals(Tool.AGENT.key, history.back(Tool.EXPLORER.key) { it != Tool.TERMINAL.key })
    }

    @Test
    fun aFileFromOutsideGoesBackToTheStartScreen() {
        val history = ScreenHistory()
        history.show(Tool.EDITOR.key)
        assertEquals(Tool.EXPLORER.key, history.back(Tool.EXPLORER.key) { true })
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

    @Test
    fun aToolWithItsOwnScreenCanBeTheStartScreen() {
        val choices = ToolChoices(start = Tool.API)
        assertEquals(Tool.API, choices.startScreen(null))
        assertEquals(Tool.EDITOR, choices.set(Tool.API, false).startScreen(null))
    }

    @Test
    fun aClosedScreenLeavesTheHistory() {
        val history = ScreenHistory()
        history.show(Tool.EXPLORER.key)
        history.show(Tool.SQL.key)
        history.remove(Tool.SQL.key)
        assertEquals(listOf(Tool.EXPLORER.key), history.all())
    }

    @Test
    fun aPluginScreenComesLastUntilItIsMovedAndToolsKeepTheirOrder() {
        val choices = ToolChoices()
        val keys = choices.screens(listOf("a.b"))
        assertEquals("plugin:a.b", keys.last())
        val moved = choices.moveScreen("plugin:a.b", -keys.size, listOf("a.b"))
        assertEquals("plugin:a.b", moved.screens(listOf("a.b")).first())
        assertEquals(choices.order, moved.order)
        val reordered = moved.move(Tool.EDITOR, 1)
        assertEquals(reordered.order.map { it.key }, reordered.screens(listOf("a.b")).drop(1))
    }

    @Test
    fun aRemovedPluginScreenLeavesTheListAndCountsForNothing() {
        val only = Tool.values().toSet() - Tool.EDITOR
        val choices = ToolChoices(off = only - Tool.PLUGINS)
        assertFalse(choices.single(listOf("a.b")))
        val removed = choices.setScreen("a.b", false)
        assertFalse("plugin:a.b" in removed.shownScreens(listOf("a.b")))
        assertFalse(removed.onKey("plugin:a.b"))
        assertTrue(ToolChoices(off = only).single(listOf("a.b")))
    }

    @Test
    fun aPluginScreenCanBeTheStartScreenWhileItIsThere() {
        val choices = ToolChoices().withStart("plugin:a.b")
        assertEquals("plugin:a.b", choices.opening(null, listOf("a.b")))
        assertEquals(Tool.EDITOR.key, choices.opening(null, emptyList()))
        assertEquals(choices, ToolChoices.read(null, null, null, null, choices.startKey))
    }
}
