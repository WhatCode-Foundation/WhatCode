package com.whatcode.assistant

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** The wording of the bubble's own requests and times. No Android here (unit tested). */
object Personal {

    sealed class Ask {
        object Todos : Ask()
        object Summary : Ask()
        data class Add(val text: String) : Ask()
    }

    private val TODOS = Regex("^\\s*(?:(?:show|open|list)\\s+)?(?:me\\s+)?(?:my\\s+)?(?:to[- ]?dos?|tasks?)(?:\\s+list)?\\s*[.!?]*\\s*$", RegexOption.IGNORE_CASE)
    private val SUMMARY = Regex("^\\s*(?:(?:my\\s+)?daily summary|what(?:'s| is) (?:on )?(?:my )?(?:plan )?(?:for )?today)\\s*[.!?]*\\s*$", RegexOption.IGNORE_CASE)
    private val ADD = Regex("^\\s*add\\s+(.+?)\\s+to\\s+(?:my\\s+)?(?:to[- ]?do|task)s?(?:\\s+list)?\\s*[.!?]*\\s*$", RegexOption.IGNORE_CASE)

    /** A request that needs no model, or null. */
    fun read(request: String): Ask? = when {
        TODOS.matches(request) -> Ask.Todos
        SUMMARY.matches(request) -> Ask.Summary
        else -> ADD.find(request)?.let { Ask.Add(it.groupValues[1].trim()) }
    }

    /** Whether two to-dos are worded alike, leaving aside case, spacing and punctuation. */
    fun sameTask(a: String, b: String): Boolean {
        fun words(text: String) = text.lowercase().split(Regex("[\\s\\p{P}]+")).filter { it.isNotEmpty() }
        return words(a) == words(b)
    }

    /** "daily", "weekly" or "" for anything else. */
    fun repeat(text: String): String = text.trim().lowercase().takeIf { it == "daily" || it == "weekly" }.orEmpty()

    /** The first time after [now] that a reminder at [due] comes round again; null when it does not repeat. */
    fun next(due: Long, repeat: String, now: Long): Long? {
        val days = when (repeat) {
            "daily" -> 1
            "weekly" -> 7
            else -> return null
        }
        val at = Calendar.getInstance().apply { timeInMillis = due }
        var steps = 0
        while (at.timeInMillis <= now) {
            // Counted from the first time, so that a change of the clocks does not move the hour.
            steps++
            at.timeInMillis = due
            at.add(Calendar.DAY_OF_MONTH, steps * days)
        }
        return at.timeInMillis
    }

    fun format(at: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(at)

    /** "yyyy-MM-dd HH:mm", or "HH:mm" for the next time the clock shows it; null when it is neither. */
    fun due(text: String, now: Long): Long? {
        val words = text.trim()
        val clock = Regex("(\\d{1,2}):(\\d{2})").matchEntire(words)
        if (clock != null) {
            val hour = clock.groupValues[1].toInt()
            val minute = clock.groupValues[2].toInt()
            if (hour > 23 || minute > 59) return null
            val at = Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (at.timeInMillis <= now) at.add(Calendar.DAY_OF_MONTH, 1)
            return at.timeInMillis
        }
        return runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }.parse(words)?.time }.getOrNull()
    }

    /** The names an entry answers to, written with commas between them: "YouTube, yt". */
    fun triggers(names: String): List<String> = names.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** What a saved entry opens: a web address, else the name of an app as written. */
    fun target(value: String): String = site(value) ?: value.trim()

    /** The address with https added when it has no scheme; null for anything that is not a web address. */
    fun site(address: String): String? {
        val words = address.trim()
        val full = if ("://" in words) words else "https://$words"
        return full.takeIf { Regex("https?://[^\\s/]+\\.[^\\s]+", RegexOption.IGNORE_CASE).matches(it) }
    }
}
