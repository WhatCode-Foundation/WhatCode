package com.whatcode.assistant

/** One thing that waits, with the time after which it is no longer wanted. A newer one replaces it. No Android here (unit tested). */
class Waiting<T : Any> {
    private var item: T? = null
    private var until = 0L

    @Synchronized
    fun put(value: T, now: Long, millis: Long) {
        item = value
        until = now + millis
    }

    /** Takes the thing out: null when there is none or it waited too long. */
    @Synchronized
    fun take(now: Long): T? {
        val value = item.takeIf { now < until }
        item = null
        return value
    }

    @Synchronized
    fun clear() {
        item = null
    }
}
