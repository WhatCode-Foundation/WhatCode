package com.whatcode.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconPackTest {

    @Test
    fun relativeAndShortCommandsBecomeAbsolute() {
        val steps = PathData.parse("m2 3h4v5l-1-1z")!!
        assertEquals("MLLLZ", steps.joinToString("") { it.type.toString() })
        assertEquals(listOf(6f, 8f), steps[2].at)
        assertEquals(listOf(5f, 7f), steps[3].at)
    }

    @Test
    fun anArcEndsWhereItSaysEvenWithPackedFlags() {
        val end = PathData.parse("M4 12a8 8 0 0116 0")!!.last().at.takeLast(2)
        assertEquals(20f, end[0], 0.01f)
        assertEquals(12f, end[1], 0.01f)
    }

    @Test
    fun whatIsNotPathDataIsRefused() {
        for (bad in listOf("", "L1 1", "M1", "M1 1", "M1 1 x", "M0 0 L9999 0")) assertNull(bad, PathData.parse(bad))
    }

    @Test
    fun onlyKnownNamesAreIcons() {
        assertTrue(IconPack.isName("save") && IconPack.isName("folder_dcim") && IconPack.isName("file_kt"))
        assertTrue(!IconPack.isName("launcher"))
    }
}
