package com.whatcode.git

import org.junit.Assert.assertEquals
import org.junit.Test

class GitSyncTest {
    @Test
    fun theButtonDoesWhatTheBranchNeeds() {
        assertEquals(GitSync.Kind.PUBLISH, GitSync.of(null, 3, 0).kind)
        assertEquals(GitSync.Kind.FETCH, GitSync.of("origin/main", 0, 0).kind)
        assertEquals(GitSync.Kind.PULL, GitSync.of("origin/main", 0, 2).kind)
        assertEquals(GitSync.Kind.PUSH, GitSync.of("origin/main", 2, 0).kind)
        assertEquals(GitSync.Kind.BOTH, GitSync.of("origin/main", 1, 1).kind)
    }
}
