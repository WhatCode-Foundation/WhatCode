package com.whatcode.git

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NativePushTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var remote: File
    private lateinit var mine: File
    private lateinit var theirs: File

    private fun git(dir: File, args: List<String>, stdin: String = ""): GitOutput =
        (NativeGitBackend.run(dir.absolutePath, args, GitRunOptions(stdin = stdin)) as GitResult.Ok).value

    private fun commit(dir: File, file: String) {
        File(dir, file).writeText(file)
        git(dir, GitCommands.stage(listOf(file)))
        assertEquals(0, git(dir, GitCommands.commit(), file).exit)
    }

    @Before
    fun setUp() {
        remote = tmp.newFolder("remote.git")
        org.eclipse.jgit.api.Git.init().setDirectory(remote).setBare(true).setInitialBranch("main").call().close()
        mine = tmp.newFolder("mine")
        git(mine, listOf("init", "-b", "main"))
        commit(mine, "a")
        git(mine, GitCommands.addRemote("origin", remote.absolutePath))
        assertEquals(0, git(mine, GitCommands.push("origin", "main", setUpstream = true)).exit)
        theirs = tmp.newFolder("theirs")
        org.eclipse.jgit.api.Git.cloneRepository().setURI(remote.absolutePath).setDirectory(theirs).call().close()
        commit(theirs, "b")
        assertEquals(0, git(theirs, GitCommands.push()).exit)
        commit(mine, "c")
    }

    @Test
    fun aRefusedPushCanBePulledAndPushed() {
        val refused = git(mine, GitCommands.push())
        assertFalse(refused.ok)
        assertTrue(refused.message(), GitSync.pushRejected(refused.message()))
        assertEquals(0, git(mine, GitCommands.pull("rebase")).exit)
        assertEquals(0, git(mine, GitCommands.push()).exit)
    }

    @Test
    fun forcePushRefusesCommitsNotSeen() {
        assertFalse(git(mine, GitCommands.push(force = true)).ok)
        git(mine, listOf("fetch", "origin"))
        assertTrue(git(mine, GitCommands.push(force = true)).ok)
    }
}
