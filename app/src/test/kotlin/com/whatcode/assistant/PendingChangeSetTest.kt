package com.whatcode.assistant

import com.whatcode.plugins.api.TextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingChangeSetTest {

    private fun String.edit(span: TextSpan?): String = substring(0, span!!.start) + span.text + substring(span.end)

    @Test
    fun hunksAreAcceptedOneAtATimeInAnyOrder() {
        val old = "a\nb\nc\nd\ne\n"
        val file = PendingFile("f", old, "a\nB\nc\nd\nE\nmore\n")
        assertEquals(2, file.hunks.size)
        val second = old.edit(file.accept(file.hunks[1], old))
        assertEquals("a\nb\nc\nd\nE\nmore\n", second)
        assertEquals("a\nB\nc\nd\nE\nmore\n", second.edit(file.accept(file.hunks[0], second)))
        assertFalse(file.pending)
    }

    @Test
    fun lineEndingsStayAsTheyWere() {
        val old = "a\r\nb\r\nc\nd\r\n"
        val file = PendingFile("f", old, "a\nB\nnew\nc\nd\n")
        assertEquals("a\r\nB\r\nnew\r\nc\nd\r\n", old.edit(file.acceptAll(old)))
    }

    @Test
    fun aChangeOfOnlyLineEndingsIsNoChange() {
        assertFalse(PendingChangeSet().propose("f", "a\r\nb\r\n", "a\nb\n"))
        assertFalse(PendingChangeSet().propose("f", "a\nb\n", "a\nb"))
    }

    @Test
    fun aLineAddedAfterALastLineWithoutABreak() {
        val file = PendingFile("f", "a", "a\nb")
        assertEquals("a\nb", "a".edit(file.acceptAll("a")))
    }

    @Test
    fun aChangedFileIsRefused() {
        val file = PendingFile("f", "a\nb\n", "a\nc\n")
        assertNull(file.accept(file.hunks[0], "a\nb\ntyped\n"))
        assertNull(file.acceptAll("x"))
        assertTrue(file.pending)
    }

    @Test
    fun revertGivesBackTheOriginal() {
        val old = "one\r\ntwo\r\nthree"
        val file = PendingFile("f", old, "one\nthree\nfour")
        assertNull(file.revert(old))
        val new = old.edit(file.acceptAll(old))
        assertNull(file.revert(new + "!"))
        assertEquals(old, new.edit(file.revert(new)))
        assertTrue(file.pending)
    }

    @Test
    fun aRejectedHunkIsLeftOut() {
        val old = "a\nb\nc\n"
        val file = PendingFile("f", old, "A\nb\nC\n")
        file.reject(file.hunks[0])
        assertEquals("a\nb\nC\n", old.edit(file.acceptAll(old)))
    }

    @Test
    fun theRangeOfAHunkFollowsTheAcceptedOnes() {
        val old = "a\nb\nc\nd\n"
        val file = PendingFile("f", old, "a\nlonger\nc\nD\n")
        assertEquals(6 until 8, file.range(file.hunks[1]))
        file.accept(file.hunks[0], old)
        assertEquals(11 until 13, file.range(file.hunks[1]))
    }

    @Test
    fun aNewFileIsOneHunk() {
        val file = PendingFile("f", null, "x\ny\n")
        assertEquals(1, file.hunks.size)
        assertEquals("x\ny\n", "".edit(file.acceptAll("")))
    }
}
