package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneActionsTest {

    private fun app(json: String) = PhoneActions.appToOpen(Protocol.parse(json))

    @Test
    fun onlyOpeningAnAppIsAnAction() {
        assertEquals("Maps", app("""{"say":"","actions":[{"tool":"open_app","args":{"name":"Maps"}}]}"""))
        assertNull(app("""{"say":"","actions":[{"tool":"tap","args":{"id":3}}]}"""))
        assertNull(app("""{"say":"Done","actions":[]}"""))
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
