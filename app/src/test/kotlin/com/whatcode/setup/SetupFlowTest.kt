package com.whatcode.setup

import com.whatcode.tools.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupFlowTest {

    @Test
    fun onlyTheChosenToolsAsk() {
        assertEquals(listOf(Need.ALL_FILES), SetupFlow.needs(Preset.CODE.tools, termux = true))
        assertTrue(SetupFlow.needs(setOf(Tool.API), termux = true).isEmpty())
        assertTrue(Need.TERMUX_COMMANDS in SetupFlow.needs(Preset.IDE.tools, termux = true))
        assertFalse(Need.TERMUX_COMMANDS in SetupFlow.needs(Preset.IDE.tools, termux = false))
    }

    @Test
    fun pagesThatDoNotApplyAreLeftOut() {
        val steps = SetupFlow.steps(Preset.CODE.tools, emptyList())
        assertFalse(Step.TOOL_SETUP in steps)
        assertFalse(Step.PERMISSIONS in steps)
        assertEquals(8, SetupFlow.steps(Preset.EVERYTHING.tools, Need.values().toList()).size)
    }

    @Test
    fun aPageThatWentAwayGivesWayToTheNext() {
        val steps = SetupFlow.steps(Preset.CODE.tools, emptyList())
        assertEquals(Step.START, SetupFlow.move(steps, Step.TOOL_SETUP, 0))
        assertEquals(Step.THEME, SetupFlow.move(steps, Step.START, -1))
    }
}
