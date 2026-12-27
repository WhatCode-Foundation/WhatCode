package com.whatcode.git

import java.util.Base64

/**
 * Editing commits with the git in Termux, for folders the app cannot open itself. This builds the requests and reads
 * the answers; the terminal server runs them. No Android here (unit tested).
 */
object TermuxRebase {

    private const val MOST = 100
    private const val END = '\u0001'

    fun log(base: String): List<String> = listOf("log", "--topo-order", "--format=%H%x00%P%x00%B%x01", "-n", "${MOST + 1}", "$base..HEAD")

    fun rebase(base: String): List<String> = listOf("rebase", "-i", "--no-autosquash", base)

    /** The commits of what [log] printed, oldest first. Throws with words for the person when they cannot be edited. */
    fun steps(out: String): List<RebaseStep> {
        val found = out.split(END).map { it.trimStart('\n') }.filter { it.isNotEmpty() }.map { it.split('\u0000', limit = 3) }
        check(found.isNotEmpty()) { "There is no commit after that one." }
        check(found.size <= MOST) { "At most $MOST commits can be edited at once." }
        check(found.all { it.size == 3 && ' ' !in it[1] && it[1].isNotEmpty() }) { "Only a straight line of commits can be edited, without merges." }
        return found.reversed().map { RebaseStep(it[0], it[2]) }
    }

    /**
     * git's list of things to do for [steps]. A reword is a pick followed by a line that rewrites the message, so that
     * it is still there when the rebase stops at a conflict and is continued.
     */
    fun todo(steps: List<RebaseStep>): String = buildString {
        for (step in steps) {
            val word = when (step.action) {
                RebaseAction.DROP -> continue
                RebaseAction.SQUASH -> "squash"
                RebaseAction.FIXUP -> "fixup"
                RebaseAction.PICK, RebaseAction.REWORD -> "pick"
            }
            append(word).append(' ').append(step.hash).append('\n')
            if (step.action == RebaseAction.REWORD) {
                val message = Base64.getEncoder().encodeToString(step.newMessage.toByteArray(Charsets.UTF_8))
                append("exec echo ").append(message).append(" | base64 -d | git commit --amend --allow-empty --cleanup=verbatim -F -\n")
            }
        }
    }
}
