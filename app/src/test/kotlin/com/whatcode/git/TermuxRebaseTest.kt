package com.whatcode.git

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxRebaseTest {

    private fun entry(hash: String, parents: String, message: String) = "$hash\u0000$parents\u0000$message\u0001\n"

    @Test
    fun theLogIsReadOldestFirst() {
        val steps = TermuxRebase.steps(entry("b", "a", "two\n\nmore\n") + entry("a", "z", "one\n"))
        assertEquals(listOf("a", "b"), steps.map { it.hash })
        assertEquals("two\n\nmore\n", steps[1].message)
    }

    @Test(expected = IllegalStateException::class)
    fun aMergeIsRefused() {
        TermuxRebase.steps(entry("m", "a b", "merge\n"))
    }

    @Test
    fun aDroppedCommitIsLeftOutAndARewordAddsALine() {
        val steps = listOf(
            RebaseStep("a", "one\n", RebaseAction.REWORD, "new\n"),
            RebaseStep("b", "two\n", RebaseAction.DROP),
            RebaseStep("c", "three\n", RebaseAction.FIXUP),
        )
        val lines = TermuxRebase.todo(steps).trim().lines()
        assertEquals(3, lines.size)
        assertEquals("pick a", lines[0])
        assertTrue(lines[1].startsWith("exec echo bmV3Cg== | base64 -d"))
        assertEquals("fixup c", lines[2])
    }
}
