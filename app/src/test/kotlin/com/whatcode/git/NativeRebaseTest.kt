package com.whatcode.git

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NativeRebaseTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var repo: File

    private fun git(args: List<String>, stdin: String = ""): GitOutput =
        (NativeGitBackend.run(repo.absolutePath, args, GitRunOptions(stdin = stdin)) as GitResult.Ok).value

    private fun commit(file: String, text: String, message: String) {
        File(repo, file).writeText(text)
        git(GitCommands.stage(listOf(file)))
        assertEquals(0, git(GitCommands.commit(), message).exit)
    }

    private fun subjects() = GitParse.log(git(GitCommands.log(20, all = false)).out, emptySet()).map { it.subject }

    private fun head() = GitParse.log(git(GitCommands.log(1, all = false)).out, emptySet())[0].hash

    @Before
    fun start() {
        repo = tmp.newFolder("repo")
        NativeGitBackend.globalConfigFile = tmp.newFile("gitconfig")
        git(GitCommands.init("main"))
        git(GitCommands.setConfig("user.name", "Ada", global = true))
        git(GitCommands.setConfig("user.email", "ada@example.com", global = true))
        commit("base.txt", "base\n", "base")
    }

    @Test
    fun reordersRewordsSquashesAndDrops() {
        val base = head()
        commit("a.txt", "a\n", "one")
        commit("b.txt", "b\n", "two")
        commit("c.txt", "c\n", "three")
        commit("d.txt", "d\n", "four")
        val steps = NativeRebase.commits(repo.path, base).toMutableList()
        assertEquals(listOf("one", "two", "three", "four"), steps.map { it.subject })
        RebasePlan.move(steps, 2, 0)
        steps[0].action = RebaseAction.REWORD
        steps[0].newMessage = "three, renamed"
        steps[2].action = RebaseAction.FIXUP
        steps[3].action = RebaseAction.DROP
        assertNull(NativeRebase.run(repo.path, base, steps))
        assertEquals(listOf("one", "three, renamed", "base"), subjects())
        assertEquals("b\n", File(repo, "b.txt").readText())
        assertEquals(false, File(repo, "d.txt").exists())
    }

    @Test
    fun aRewordSurvivesAConflictAndContinue() {
        val base = head()
        commit("f.txt", "1\n", "one")
        commit("f.txt", "2\n", "two")
        val steps = NativeRebase.commits(repo.path, base).toMutableList()
        RebasePlan.move(steps, 1, 0)
        steps[0].action = RebaseAction.REWORD
        steps[0].newMessage = "second first"
        steps[1].action = RebaseAction.REWORD
        steps[1].newMessage = "first second"
        assertNotNull(NativeRebase.run(repo.path, base, steps))
        var tries = 0
        while (NativeGitBackend.state(repo.path).rebasing && tries++ < 4) {
            File(repo, "f.txt").writeText("settled $tries\n")
            git(GitCommands.stage(listOf("f.txt")))
            git(GitCommands.operation("rebase", "continue"))
        }
        assertEquals(listOf("first second", "second first", "base"), subjects())
    }

    @Test
    fun aDetachedHeadIsNamedInTheHistory() {
        git(GitCommands.detach(head()))
        val refs = GitParse.log(git(GitCommands.log(1)).out, emptySet())[0].refs
        assertEquals(1, refs.count { it.kind == RefKind.HEAD })
    }

    @Test
    fun aBlockCanBeWrittenByHand() {
        val text = "a\n<<<<<<< ours\nb\n=======\nc\n>>>>>>> theirs\nd"
        assertEquals("a\nmine\nd", GitConflicts.replaceOne(text, 0, listOf("mine")))
    }

    @Test
    fun theFirstKeptCommitCannotBeSquashed() {
        val step = RebaseStep("a", "x", RebaseAction.SQUASH)
        assertNotNull(RebasePlan.problem(listOf(step)))
    }

    @Test
    fun aBranchThatIsNotCheckedOutCanBeMoved() {
        val base = head()
        commit("a.txt", "a\n", "one")
        git(GitCommands.createBranch("side", base, switchTo = false))
        assertEquals(0, git(GitCommands.moveBranch("side", head())).exit)
        val side = GitParse.branches(git(GitCommands.branches()).out).first { it.name == "side" }
        assertEquals(true, head().startsWith(side.sha))
    }
}
