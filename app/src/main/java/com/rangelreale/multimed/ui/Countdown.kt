package com.rangelreale.multimed.ui

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Pure duration formatting for countdowns ("1h 23m") and the urgency rule, as in tdtt. */
object Countdown {
    const val MINUTE_MS = 60_000L
    private const val MINUTES_PER_DAY = 24 * 60L
    private const val URGENT_MARGIN_MINUTES = 5

    /**
     * Formats a duration as e.g. "45m", "2h", "3h 30m"; a day or more as "1d 4h" or "2d"
     * (minutes dropped). Negative durations format as "0m".
     */
    fun formatDuration(millis: Long): String {
        val totalMinutes = (millis / MINUTE_MS).coerceAtLeast(0)
        val days = totalMinutes / MINUTES_PER_DAY
        val h = totalMinutes % MINUTES_PER_DAY / 60
        val m = totalMinutes % 60
        return when {
            days > 0 && h == 0L -> "${days}d"
            days > 0 -> "${days}d ${h}h"
            h == 0L -> "${m}m"
            m == 0L -> "${h}h"
            else -> "${h}h ${m}m"
        }
    }

    /** Remaining time rounded up to the minute, so it never shows "0m" before the due time. */
    fun formatRemaining(millis: Long): String = formatDuration(millis + MINUTE_MS - 1)

    fun formatMinutes(minutes: Int): String = formatDuration(minutes * MINUTE_MS)

    /**
     * Whether a countdown is highlighted as close to its dose: at most the heads-up time plus
     * 5 minutes left (always once due).
     */
    fun isUrgent(remainingMillis: Long, preAlertMinutes: Int): Boolean =
        remainingMillis <= (preAlertMinutes.coerceAtLeast(0) + URGENT_MARGIN_MINUTES) * MINUTE_MS

    /** Local calendar days from [now] to [at]: 0 today, 1 tomorrow, -1 yesterday. */
    fun daysFromToday(at: Long, now: Long, zone: ZoneId): Long = ChronoUnit.DAYS.between(
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate(),
        Instant.ofEpochMilli(at).atZone(zone).toLocalDate(),
    )

    /** Delay until the next whole minute after [now]. */
    fun untilNextMinute(now: Long): Long = MINUTE_MS - Math.floorMod(now, MINUTE_MS)
}
