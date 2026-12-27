package com.whatcode.editor

import com.whatcode.editor.TwoFingerSwipe.State
import org.junit.Assert.assertEquals
import org.junit.Test

class TwoFingerSwipeTest {
    private fun swipe() = TwoFingerSwipe(takeOver = 24f, enough = 56f, spanSlack = 40f).also { it.start(100f, 100f, 100f, 200f) }

    @Test
    fun bothFingersRightOrLeft() {
        val right = swipe()
        assertEquals(State.SWIPING, right.move(140f, 102f, 140f, 201f))
        right.move(180f, 102f, 180f, 201f)
        assertEquals(1, right.finish())
        val left = swipe()
        left.move(30f, 100f, 30f, 200f)
        assertEquals(-1, left.finish())
    }

    @Test
    fun aShortSwipeDoesNothing() {
        val s = swipe()
        s.move(130f, 100f, 130f, 200f)
        assertEquals(0, s.finish())
    }

    @Test
    fun aPinchAndAScrollAreLeftAlone() {
        assertEquals(State.OFF, swipe().move(100f, 40f, 100f, 260f))
        assertEquals(State.OFF, swipe().move(105f, 160f, 105f, 260f))
    }

    @Test
    fun oneFingerAloneIsNotASwipe() {
        assertEquals(State.WATCHING, swipe().move(150f, 100f, 100f, 200f))
    }
}
