package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalTest {
    @Test
    fun anEntryCanHaveSeveralTriggers() {
        assertEquals(listOf("YouTube", "yt"), Personal.triggers("YouTube, yt, "))
        assertEquals("Camera", Personal.target(" Camera "))
        assertEquals("https://youtube.com", Personal.target("youtube.com"))
    }

    @Test
    fun aPasswordSealsAndOpens() {
        val sealed = PersonalBackup.seal("data".toByteArray(), "secret")
        assertEquals("data", String(PersonalBackup.open(sealed, "secret")))
    }

    @Test
    fun repeatsMoveOn() {
        assertNull(Personal.next(0L, "", 10L))
        assertEquals("daily", Personal.repeat(" Daily "))
        val day = 24 * 60 * 60 * 1000L
        val next = Personal.next(10 * day, "daily", 10 * day)!!
        assertEquals(true, next > 10 * day && next <= 12 * day)
    }

    @Test
    fun ownRequestsAreRead() {
        assertEquals(Personal.Ask.Todos, Personal.read("show my to-do list"))
        assertEquals(Personal.Ask.Add("buy milk"), Personal.read("add buy milk to my todo list"))
        assertNull(Personal.read("add a button to the page"))
    }

    @Test
    fun timesAndAddresses() {
        assertNull(Personal.due("25:00", 0L))
        assertNull(Personal.due("soon", 0L))
        assertEquals("https://example.com", Personal.site("example.com"))
        assertNull(Personal.site("not a site"))
    }

    @Test
    fun theSameTaskIsSeenPastCaseAndPunctuation() {
        assertTrue(Personal.sameTask("Prepare breakfast", " prepare  breakfast. "))
        assertFalse(Personal.sameTask("Prepare breakfast", "Prepare breakfast and go to office"))
    }
}
