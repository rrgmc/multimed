package com.rangelreale.multimed.ui

import com.rangelreale.multimed.reminder.NextDose
import com.rangelreale.multimed.reminder.ScheduleLogic
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The pure rules of the next-reminder picker (tdtt's `NextReminderPicker`): ±15 minute steps,
 * rounding to :00 / :30, an explicit clock time, and the edited *taken at* time.
 */
object NextReminderMath {
    const val STEP_MINUTES = 15
    const val MAX_MINUTES = 24 * 60

    /** [minutes] moved by [steps] steps of 15 minutes, kept within 15 minutes to 24 hours. */
    fun step(minutes: Int, steps: Int): Int = (minutes + steps * STEP_MINUTES).coerceIn(STEP_MINUTES, MAX_MINUTES)

    /** When the next dose is due for [next], with the dose taken at [takenAt]. */
    fun resolve(takenAt: Long, next: NextDose, now: Long, zone: ZoneId): Long =
        ScheduleLogic.resolveNextDue(takenAt, next, now, zone)

    /** [millis] rounded down or up to the nearest :00 / :30 of the local clock. */
    fun roundToHalfHour(millis: Long, up: Boolean, zone: ZoneId): Long {
        val time = Instant.ofEpochMilli(millis).atZone(zone)
        val floor = time.withMinute(time.minute / 30 * 30).withSecond(0).withNano(0)
        val result = if (up && floor.isBefore(time)) floor.plusMinutes(30) else floor
        return result.toInstant().toEpochMilli()
    }

    /**
     * The rounding choices offered for a next dose due at [dueAt]: down and up to :00 / :30,
     * each only if still in the future (a past time would roll over to tomorrow). Empty when
     * [dueAt] is already on :00 / :30.
     */
    fun roundChoices(dueAt: Long, now: Long, zone: ZoneId): List<Long> {
        val down = roundToHalfHour(dueAt, up = false, zone)
        val up = roundToHalfHour(dueAt, up = true, zone)
        if (down == up) return emptyList()
        return listOf(down, up).filter { it > now }
    }

    /**
     * A *taken at* clock time picked at [now]: today, or yesterday if that time is still ahead
     * (a dose cannot be taken in the future).
     */
    fun takenAtFromClock(time: LocalTime, now: Long, zone: ZoneId): Long {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val candidate = today.atTime(time).atZone(zone).toInstant().toEpochMilli()
        return if (candidate > now) yesterday(today).atTime(time).atZone(zone).toInstant().toEpochMilli() else candidate
    }

    private fun yesterday(today: LocalDate) = today.minusDays(1)
}
