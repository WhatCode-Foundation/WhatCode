package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersonalTest {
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
}
