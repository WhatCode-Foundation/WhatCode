package com.whatcode.git

/** What happens to one commit when the history is edited. */
enum class RebaseAction(val label: String) { PICK("Pick"), REWORD("Reword"), SQUASH("Squash"), FIXUP("Fixup"), DROP("Drop") }

/** One commit of the list being edited. [message] is its whole message, [newMessage] what a reword changes it to. */
class RebaseStep(val hash: String, val message: String, var action: RebaseAction = RebaseAction.PICK, var newMessage: String = message) {
    val subject: String get() = newMessage.substringBefore('\n')
}

/** The rules of an edited history, oldest commit first. No Android here (unit tested). */
object RebasePlan {

    fun move(steps: MutableList<RebaseStep>, from: Int, to: Int) {
        if (from !in steps.indices || to !in steps.indices || from == to) return
        steps.add(to, steps.removeAt(from))
    }

    /** Why [steps] cannot be run, or null when they can. */
    fun problem(steps: List<RebaseStep>): String? {
        val kept = steps.filter { it.action != RebaseAction.DROP }
        if (kept.isEmpty()) return "Keep at least one commit. To drop them all, reset the branch instead."
        val first = kept.first().action
        if (first == RebaseAction.SQUASH || first == RebaseAction.FIXUP) {
            return "The oldest commit that is kept has nothing to be joined with."
        }
        if (kept.any { it.action == RebaseAction.REWORD && it.newMessage.isBlank() }) return "A commit message is empty."
        return null
    }
}
