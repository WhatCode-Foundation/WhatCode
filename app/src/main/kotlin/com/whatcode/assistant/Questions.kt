package com.whatcode.assistant

import java.util.concurrent.CountDownLatch

/** A question the assistant puts to the person: a few answers to tap, beside a box for their own. */
data class UserQuestion(val text: String, val options: List<String>)

/** The limits of one `ask_user` call. No Android here (unit tested). */
object Questions {
    const val TOOL = "ask_user"
    const val MAX = 5
    const val MAX_OPTIONS = 4

    /** The questions in the tool's `questions` argument; entries without words are left out. */
    fun parse(value: Any?): List<UserQuestion> = (value as? List<*>).orEmpty().mapNotNull { entry ->
        val map = entry as? Map<*, *> ?: return@mapNotNull null
        val text = (map["question"] as? String)?.trim().orEmpty()
        if (text.isEmpty()) return@mapNotNull null
        val options = (map["options"] as? List<*>).orEmpty()
            .mapNotNull { (it as? String)?.trim()?.ifEmpty { null } }.distinct().take(MAX_OPTIONS)
        UserQuestion(text, options)
    }

    fun check(questions: List<UserQuestion>) {
        if (questions.isEmpty()) throw ToolError("Give at least one question.")
        if (questions.size > MAX) throw ToolError("Ask at most $MAX questions in one call.")
    }
}

/** The questions of one call while the person goes through them, one at a time. Kept while screens come and go. */
class Asking(val questions: List<UserQuestion>) {
    private val given = arrayOfNulls<String>(questions.size)

    var index = 0
        private set

    /** What is typed for the question on screen and not sent yet. */
    var draft = ""

    /** True when the person has been through every question; false when the task was stopped first. */
    var finished = false
        private set
    val done = CountDownLatch(1)

    val current: UserQuestion get() = questions[index]

    /** Takes [words] for the question on screen, or skips it when they are blank, and goes to the next one. */
    fun answer(words: String) {
        if (done.count == 0L) return
        given[index] = words.trim().ifEmpty { null }
        if (index == questions.lastIndex) {
            finished = true
            done.countDown()
        } else {
            index++
            draft = own()
        }
    }

    fun back() {
        if (done.count == 0L || index == 0) return
        index--
        draft = own()
    }

    /** An earlier answer that was typed rather than tapped, to edit again. */
    private fun own(): String = given[index]?.takeUnless { it in current.options }.orEmpty()

    fun cancel() = done.countDown()

    /** One answer per question; empty for a skipped one. */
    fun answers(): List<String> = given.map { it.orEmpty() }
}
