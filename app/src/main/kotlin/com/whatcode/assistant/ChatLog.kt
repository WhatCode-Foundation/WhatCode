package com.whatcode.assistant

/** The rules of the Assistant's chats. No Android here (unit tested). */
object ChatLog {

    /** One thing said: by the person when [mine], else by the Assistant. */
    class Turn(val mine: Boolean, val text: String, val at: Long)

    private const val MAX_TITLE = 60
    private const val MAX_TURN = 1_000

    fun title(text: String): String = text.trim().lineSequence().firstOrNull().orEmpty().take(MAX_TITLE)

    /** The newest turns that fit in [max] characters, oldest first, to send with the next request. */
    fun history(turns: List<Turn>, max: Int): String {
        val lines = ArrayList<String>()
        var left = max
        for (turn in turns.asReversed()) {
            val line = (if (turn.mine) "Person: " else "Assistant: ") + turn.text.take(MAX_TURN)
            if (line.length > left) break
            left -= line.length + 1
            lines.add(line)
        }
        return lines.asReversed().joinToString("\n")
    }

    /** A chat last used before this time is deleted. */
    fun cutoff(now: Long, days: Int): Long = now - days * 86_400_000L
}
