package com.whatcode.assistant

import com.whatcode.assistant.SmartLinks.Site
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmartLinksTest {

    @Test
    fun shopSearchFollowsTheCountry() {
        assertEquals("https://www.amazon.in/s?k=usb+cable", SmartLinks.search(Site.AMAZON, "usb cable", "IN"))
        assertEquals("https://www.amazon.com/s?k=mug", SmartLinks.search(Site.AMAZON, "mug", ""))
    }

    @Test
    fun channelComesFromTheResults() {
        val found = listOf("https://example.com/x", "https://www.youtube.com/@Someone/about")
        assertEquals("https://www.youtube.com/@Someone", SmartLinks.channel(Site.YOUTUBE, found))
        assertNull(SmartLinks.channel(Site.INSTAGRAM, listOf("https://www.instagram.com/explore/")))
    }

    @Test
    fun firstVideoReadsPlainAndEscapedPages() {
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", SmartLinks.firstVideo("{\"videoId\":\"abcdefghijk\"}"))
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", SmartLinks.firstVideo("\\x22contentId\\x22:\\x22abcdefghijk\\x22"))
        assertNull(SmartLinks.firstVideo("nothing"))
    }

    @Test
    fun videoMustNameTheChannel() {
        val other = Web.Result("Another person", "https://www.youtube.com/watch?v=1", "")
        val right = Web.Result("Some One eats", "https://www.youtube.com/watch?v=2", "")
        assertEquals(right.url, SmartLinks.video(Site.YOUTUBE, "someone", listOf(other, right)))
    }
}
