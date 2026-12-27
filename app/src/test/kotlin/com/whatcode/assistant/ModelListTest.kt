package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class ModelListTest {
    @Test fun readsTheUsualShapes() {
        assertEquals(listOf("a", "b"), ModelList.read("""{"object":"list","data":[{"id":"b"},{"id":"a"},{"id":"a"}]}"""))
        assertEquals(listOf("m"), ModelList.read("""{"models":[{"name":"m"},{"name":"has space"}]}"""))
        assertEquals(listOf("m"), ModelList.read("""["m"]"""))
    }

    @Test fun anythingElseIsAnError() {
        assertThrows(IOException::class.java) { ModelList.read("<html>") }
    }
}
