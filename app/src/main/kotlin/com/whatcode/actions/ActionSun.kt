package com.whatcode.actions

import java.util.Calendar
import kotlin.math.*

/** When the sun rises and sets. No Android here (unit tested). */
object ActionSun {

    private const val DAY = 86_400_000.0
    private val DAYS = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")

    /** Sunrise or sunset of day [day] (days since 2000-01-01 noon UTC), or null where the sun does not cross then. */
    fun time(day: Long, latitude: Double, longitude: Double, rise: Boolean): Long? {
        fun sine(degrees: Double) = sin(Math.toRadians(degrees))
        fun cosine(degrees: Double) = cos(Math.toRadians(degrees))
        val mean = day - longitude / 360
        val anomaly = (357.5291 + 0.98560028 * mean) % 360
        val center = 1.9148 * sine(anomaly) + 0.02 * sine(2 * anomaly) + 0.0003 * sine(3 * anomaly)
        val ecliptic = (anomaly + center + 282.9372) % 360
        val transit = 2451545.0 + mean + 0.0053 * sine(anomaly) - 0.0069 * sine(2 * ecliptic)
        val declination = Math.toDegrees(asin(sine(ecliptic) * sine(23.4397)))
        val cosAngle = (sine(-0.833) - sine(latitude) * sine(declination)) / (cosine(latitude) * cosine(declination))
        if (cosAngle < -1 || cosAngle > 1) return null
        val angle = Math.toDegrees(acos(cosAngle)) / 360
        return ((transit + (if (rise) -angle else angle) - 2440587.5) * DAY).toLong()
    }

    /** The next time after [now] for a "sun" trigger with these args, or null when they are not filled in. */
    fun next(args: Map<String, String>, now: Long): Long? {
        val latitude = args["lat"]?.toDoubleOrNull() ?: return null
        val longitude = args["lon"]?.toDoubleOrNull() ?: return null
        val rise = args["event"] != "sunset"
        val offset = (args["offset"]?.toLongOrNull() ?: 0L) * 60_000
        val days = args["days"].orEmpty().lowercase().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val today = floor(now / DAY + 2440587.5 - 2451545.0).toLong()
        for (day in today - 2..today + 370) {
            val at = (time(day, latitude, longitude, rise) ?: continue) + offset
            val weekday = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.DAY_OF_WEEK)
            if (at > now && (days.isEmpty() || DAYS[weekday - 1] in days)) return at
        }
        return null
    }
}
