package com.whatcode.git

import com.whatcode.settings.SettingsBackup
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.RebaseCommand
import org.eclipse.jgit.api.RebaseResult
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.RebaseTodoLine
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.lib.RepositoryState
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.storage.file.FileRepositoryBuilder
import java.io.File

/** Editing the commits of the current branch with JGit, for folders the app can open itself. Blocks: not for the main thread. */
object NativeRebase {

    private const val MOST = 100

    /** The new messages still to be used, kept beside git's own rebase files so that Continue has them. */
    private const val MESSAGES = "whatcode-messages"

    private fun open(cwd: String): Repository = FileRepositoryBuilder().findGitDir(File(cwd)).setMustExist(true).build()

    /** The commits after [base] up to HEAD, oldest first. Throws with words for the person when they cannot be edited. */
    fun commits(cwd: String, base: String): List<RebaseStep> = open(cwd).use { repo ->
        check(repo.repositoryState == RepositoryState.SAFE) { "Finish what is in progress first." }
        check(!Git(repo).status().call().hasUncommittedChanges()) { "Commit or stash your changes first." }
        val stop = repo.resolve("$base^{commit}") ?: error("That commit is not there.")
        RevWalk(repo).use { walk ->
            var at = walk.parseCommit(repo.resolve(Constants.HEAD) ?: error("There is no commit yet."))
            val out = ArrayList<RebaseStep>()
            while (at.id != stop) {
                check(at.parentCount == 1) { "Only a straight line of commits can be edited, without merges." }
                check(out.size < MOST) { "At most $MOST commits can be edited at once." }
                out.add(RebaseStep(at.name, at.fullMessage))
                at = walk.parseCommit(at.getParent(0))
            }
            check(out.isNotEmpty()) { "There is no commit after that one." }
            out.reversed()
        }
    }

    /** Runs the edited list on [base]. Null when it worked, else what to tell the person. */
    fun run(cwd: String, base: String, steps: List<RebaseStep>): String? {
        RebasePlan.problem(steps)?.let { return it }
        return open(cwd).use { repo ->
            val messages = ArrayList(steps.filter { it.action == RebaseAction.REWORD }.map { it.message to it.newMessage })
            val handler = handler(repo, messages) { todo ->
                val byHash = ArrayList(todo)
                todo.clear()
                for (step in steps) {
                    if (step.action == RebaseAction.DROP) continue
                    val id = repo.resolve(step.hash) ?: error("A commit is missing.")
                    val line = byHash.firstOrNull { it.commit.prefixCompare(id) == 0 } ?: error("The branch changed; open the list again.")
                    line.action = when (step.action) {
                        RebaseAction.REWORD -> RebaseTodoLine.Action.REWORD
                        RebaseAction.SQUASH -> RebaseTodoLine.Action.SQUASH
                        RebaseAction.FIXUP -> RebaseTodoLine.Action.FIXUP
                        else -> RebaseTodoLine.Action.PICK
                    }
                    todo.add(line)
                }
            }
            words(Git(repo).rebase().setUpstream(base).runInteractively(handler).call(), repo, messages)
        }
    }

    /** Continue or skip, when the rebase that stopped was one of these; null when it is not, so that the usual way is taken. */
    fun resume(repo: Repository, operation: RebaseCommand.Operation): RebaseResult? {
        val file = File(repo.directory, "rebase-merge/$MESSAGES")
        if (!file.isFile) return null
        val messages = ArrayList(
            (SettingsBackup.Json.parse(file.readText()) as List<*>).map { (it as List<*>)[0] as String to it[1] as String },
        )
        val result = Git(repo).rebase().runInteractively(handler(repo, messages) {}).setOperation(operation).call()
        keep(repo, messages)
        return result
    }

    private fun words(result: RebaseResult, repo: Repository, messages: List<Pair<String, String>>): String? {
        keep(repo, messages)
        return when {
            result.status.isSuccessful -> null
            result.status == RebaseResult.Status.STOPPED -> "Rebase stopped at a conflict. Settle it, stage the files and continue."
            else -> "Rebase ${result.status}"
        }
    }

    /** Only while git's rebase folder is there: it goes away when the rebase ends or is aborted. */
    private fun keep(repo: Repository, messages: List<Pair<String, String>>) {
        val folder = File(repo.directory, "rebase-merge")
        if (folder.isDirectory) File(folder, MESSAGES).writeText(SettingsBackup.Json.write(messages.map { listOf(it.first, it.second) }))
    }

    private fun handler(
        repo: Repository,
        messages: MutableList<Pair<String, String>>,
        prepare: (MutableList<RebaseTodoLine>) -> Unit,
    ) = object : RebaseCommand.InteractiveHandler {
        override fun prepareSteps(steps: MutableList<RebaseTodoLine>) = prepare(steps)

        override fun modifyCommitMessage(commit: String): String {
            // A reword is asked about with the commit's own message; anything else is the joined text of a squash.
            val at = messages.indexOfFirst { it.first.trim() == commit.trim() }
            if (at < 0) return commit.lines().filterNot { it.startsWith("#") }.joinToString("\n").trim() + "\n"
            val new = messages.removeAt(at).second
            keep(repo, messages)
            return new
        }
    }
}
