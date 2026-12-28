package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneActionsTest {

    private fun step(json: String) = PhoneActions.step(Protocol.parse(json))

    @Test
    fun actionsAreRead() {
        assertEquals(PhoneStep.Tap(3), step("""{"say":"","actions":[{"tool":"tap","args":{"id":3}}]}"""))
        assertEquals(PhoneStep.Type(2, "hi"), step("""{"say":"","actions":[{"tool":"type","args":{"id":"2","text":"hi"}}]}"""))
        assertEquals(PhoneStep.Scroll(1, false), step("""{"say":"","actions":[{"tool":"scroll","args":{"id":1,"direction":"up"}}]}"""))
        assertEquals(PhoneStep.Back, step("""{"say":"","actions":[{"tool":"back","args":{}}]}"""))
    }

    @Test
    fun noActionOrABrokenOneDoesNothing() {
        assertNull(step("""{"say":"Done","actions":[]}"""))
        assertNull(step("""{"say":"","actions":[{"tool":"tap","args":{}}]}"""))
        assertNull(step("""{"say":"","actions":[{"tool":"format_phone","args":{}}]}"""))
    }

    @Test
    fun riskyStepsAlwaysAsk() {
        assertTrue(PhoneActions.alwaysAsks(PhoneStep.Tap(1), "Button", "Send"))
        assertTrue(PhoneActions.alwaysAsks(PhoneStep.Tap(1), "Button", ""))
        assertTrue(PhoneActions.alwaysAsks(PhoneStep.Tap(1), "Switch", "Wi-Fi"))
        assertTrue(PhoneActions.alwaysAsks(PhoneStep.Type(1, "hi"), "EditText", "Search"))
        assertFalse(PhoneActions.alwaysAsks(PhoneStep.Tap(1), "TextView", "Display"))
        assertFalse(PhoneActions.alwaysAsks(PhoneStep.Back, "", ""))
    }

    @Test
    fun openRequestsAreRead() {
        assertEquals("YouTube", PhoneActions.openRequest("Open YouTube"))
        assertEquals("maps", PhoneActions.openRequest("hey, please launch the maps app."))
        assertNull(PhoneActions.openRequest("turn on wifi"))
    }

    @Test
    fun appNamesAreMatchedLoosely() {
        val apps = listOf("YouTube", "YouTube Music", "Google Maps", "Instagram", "Instamart")
        assertEquals(listOf(0), PhoneActions.matchApps("you tube", apps))
        assertEquals(listOf(2), PhoneActions.matchApps("maps", apps))
        assertEquals(listOf(3, 4), PhoneActions.matchApps("insta", apps))
        assertEquals(emptyList<Int>(), PhoneActions.matchApps("youtube and play music", apps))
    }

    @Test
    fun theScreenIsCut() {
        val nodes = listOf(PhoneNode(1, "button", "Send"), PhoneNode(2, "text", "A long line"))
        assertEquals("[1] button \"Send\"\n", PhoneActions.describe(nodes, 25))
    }
}
