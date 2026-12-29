package com.whatcode.actions

import java.util.Calendar

/** Which triggers an event sets off, and when a time trigger comes next. No Android here (unit tested). */
object ActionTriggers {

    private val DAYS = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")

    /** The next moment after [now] that is at "HH:mm" in [at], on one of [days] ("mon,fri"; empty is every day). */
    fun nextTime(at: String, days: String, now: Long): Long? {
        val parts = at.trim().split(':')
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: return null
        if (parts.size != 2 || hour !in 0..23 || minute !in 0..59) return null
        val wanted = days.lowercase().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        for (ahead in 0..7) {
            val day = Calendar.getInstance().apply {
                timeInMillis = now
                add(Calendar.DAY_OF_YEAR, ahead)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (day.timeInMillis > now && (wanted.isEmpty() || DAYS[day.get(Calendar.DAY_OF_WEEK) - 1] in wanted)) return day.timeInMillis
        }
        return null
    }

    /** The moment of an "at" trigger, "yyyy-MM-dd HH:mm" on the clock of the phone. */
    fun moment(at: String): Long? = runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).apply { isLenient = false }.parse(at.trim())?.time
    }.getOrNull()

    /**
     * Whether the phone is at a place now. [was] is what was known before. Leaving takes a margin, so that a shaky
     * position does not go in and out again and again.
     */
    fun inside(was: Boolean?, distance: Float, radius: Float, accuracy: Float): Boolean =
        distance <= radius || was == true && distance <= radius + minOf(accuracy, radius)

    private fun plain(words: String) = words.trim().trimEnd('.', '!', '?').lowercase()

    /** Whether [said] calls [action]: one of its phrases, or "run" and its name. */
    fun said(action: Action, said: String): Boolean {
        val words = plain(said)
        if (words == plain("run " + action.name)) return true
        return action.triggers.any { it.type == "phrase" && plain(it.args["say"].orEmpty()) == words }
    }

    /**
     * Whether [event] of [type] sets off [trigger]. Battery events hold "level" and "before"; the others hold what
     * their trigger names.
     */
    fun matches(trigger: Trigger, type: String, event: Map<String, String>): Boolean {
        if (trigger.type != type) return false
        fun want(key: String) = trigger.args[key].orEmpty().trim()
        fun holds(key: String, inside: String) = want(key).isEmpty() || inside.contains(want(key), ignoreCase = true)
        return when (type) {
            "battery" -> {
                val level = event["level"]?.toIntOrNull() ?: return false
                val before = event["before"]?.toIntOrNull() ?: return false
                val below = want("below").toIntOrNull()
                val above = want("above").toIntOrNull()
                below != null && before >= below && level < below || above != null && before <= above && level > above
            }
            "charging", "wifi", "headphones" -> want("state") == event["state"]
            "unlock", "boot" -> true
            "call" -> holds("from", event["from"].orEmpty())
            "sms" -> holds("from", event["from"].orEmpty()) && holds("contains", event["text"].orEmpty())
            "bluetooth" -> want("state") == event["state"] && holds("name", event["name"].orEmpty())
            // One with neither would run for every notification of the phone.
            "notification" -> (want("app") + want("contains")).isNotEmpty() && holds("app", event["app"].orEmpty()) &&
                holds("contains", event["title"].orEmpty() + " " + event["text"].orEmpty())
            "app" -> want("name").isNotEmpty() && holds("name", event["name"].orEmpty())
            else -> false
        }
    }
}
