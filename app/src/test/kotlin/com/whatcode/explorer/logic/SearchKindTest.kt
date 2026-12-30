package com.whatcode.explorer.logic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchKindTest {
    @Test
    fun aKindTakesItsOwnFilesOnly() {
        assertTrue(SearchKind.FOLDER.matches("src", true))
        assertFalse(SearchKind.FOLDER.matches("a.zip", false))
        assertTrue(SearchKind.ARCHIVE.matches("A.ZIP", false))
        assertFalse(SearchKind.ARCHIVE.matches("folder.zip", true))
        assertFalse(SearchKind.AUDIO.matches("mp3", false))
    }
}
