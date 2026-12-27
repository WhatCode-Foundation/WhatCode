package com.whatcode.git

import org.junit.Assert.assertEquals
import org.junit.Test

class RebasePlanTest {

    private fun commit(hash: String, vararg parents: String) = GitCommit(hash, parents.toList(), "a", "a@b", 0L, emptyList(), hash)

    private fun editable(vararg log: GitCommit) = RebasePlan.editable(log.toList()).map { it.hash }

    @Test
    fun theFirstCommitIsNotOffered() {
        assertEquals(listOf("c", "b"), editable(commit("c", "b"), commit("b", "a"), commit("a")))
    }

    @Test
    fun theLineStopsAtAMerge() {
        assertEquals(listOf("d"), editable(commit("d", "m"), commit("m", "b", "x"), commit("x", "a"), commit("b", "a")))
    }

    @Test
    fun nothingWhenHeadIsAMergeOrThereIsNoCommit() {
        assertEquals(emptyList<String>(), editable(commit("m", "a", "b")))
        assertEquals(emptyList<String>(), editable())
    }
}
