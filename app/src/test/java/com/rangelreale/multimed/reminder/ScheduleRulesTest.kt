package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.DayFilter
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.ScheduleRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Occurrences of each rule kind, day filters, union, course dates, DST and midnight. */
class ScheduleRulesTest {
    private val med = medicine()

    private fun occurrences(
        vararg rules: ScheduleRule,
        from: Long,
        to: Long,
        medicine: Medicine = med,
        zone: ZoneId = NY,
    ) = ScheduleLogic.occurrences(medicine, rules.toList(), from, to, zone)

    // --- TimesOfDay -------------------------------------------------------------------------

    @Test
    fun timesOfDayGivesEachTimeEveryDay() {
        assertEquals(
            listOf(at(3, 10, 8), at(3, 10, 14), at(3, 10, 20), at(3, 11, 8)),
            occurrences(threeTimesADay(), from = at(3, 10, 0), to = at(3, 11, 8)),
        )
    }

    @Test
    fun rangeIsExclusiveAtStartAndInclusiveAtEnd() {
        assertEquals(
            listOf(at(3, 10, 14)),
            occurrences(threeTimesADay(), from = at(3, 10, 8), to = at(3, 10, 14)),
        )
    }

    @Test
    fun timesOfDayHonorsSelectedWeekdays() {
        val rule = ScheduleRule.timesOfDay(
            1,
            listOf(t(9)),
            DayFilter.weekdays(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
        )
        // 2026-03-09 is a Monday.
        assertEquals(
            listOf(at(3, 9, 9), at(3, 11, 9), at(3, 13, 9)),
            occurrences(rule, from = at(3, 9, 0), to = at(3, 16, 0)),
        )
    }

    @Test
    fun everyNDaysCountsFromTheStartDate() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(8)), DayFilter.everyNDays(3))
        val medicine = med.copy(startDate = LocalDate.of(2026, 3, 10))
        assertEquals(
            listOf(at(3, 10, 8), at(3, 13, 8), at(3, 16, 8)),
            occurrences(rule, from = at(3, 1, 0), to = at(3, 18, 0), medicine = medicine),
        )
    }

    @Test
    fun everyNDaysWithoutStartDateCountsFromActivationDay() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(8)), DayFilter.everyNDays(2))
        val medicine = med.copy(activeSince = at(3, 11, 15))
        assertEquals(
            listOf(at(3, 13, 8), at(3, 15, 8)),
            occurrences(rule, from = at(3, 11, 15), to = at(3, 16, 0), medicine = medicine),
        )
    }

    @Test
    fun everyNDaysFilterHandlesDaysBeforeTheAnchor() {
        val filter = DayFilter.everyNDays(3)
        val anchor = LocalDate.of(2026, 3, 10)
        assertTrue(filter.allows(LocalDate.of(2026, 3, 7), anchor))
        assertFalse(filter.allows(LocalDate.of(2026, 3, 8), anchor))
    }

    // --- Interval ---------------------------------------------------------------------------

    @Test
    fun intervalRunsFromAnchorAndRestartsAtTheAnchorEachDay() {
        val rule = ScheduleRule.interval(1, everyMinutes = 5 * 60, anchor = t(8))
        // 08, 13, 18, 23, 04 (next morning, same series), then the next series at 08.
        assertEquals(
            listOf(at(3, 10, 8), at(3, 10, 13), at(3, 10, 18), at(3, 10, 23), at(3, 11, 4), at(3, 11, 8)),
            occurrences(rule, from = at(3, 10, 7), to = at(3, 11, 9)),
        )
    }

    @Test
    fun intervalSupportsHoursAndMinutes() {
        val rule = ScheduleRule.interval(1, everyMinutes = 90, anchor = t(9), windowStart = t(9), windowEnd = t(12))
        assertEquals(
            listOf(at(3, 10, 9), at(3, 10, 10, 30), at(3, 10, 12)),
            occurrences(rule, from = at(3, 10, 0), to = at(3, 10, 23)),
        )
    }

    @Test
    fun intervalIsLimitedToTheDailyWindowWithInclusiveEnds() {
        val rule = ScheduleRule.interval(1, everyMinutes = 4 * 60, anchor = t(7), windowStart = t(7), windowEnd = t(19))
        assertEquals(
            listOf(at(3, 10, 7), at(3, 10, 11), at(3, 10, 15), at(3, 10, 19), at(3, 11, 7)),
            occurrences(rule, from = at(3, 10, 0), to = at(3, 11, 10)),
        )
    }

    @Test
    fun intervalWindowCanCrossMidnight() {
        val rule = ScheduleRule.interval(1, everyMinutes = 2 * 60, anchor = t(20), windowStart = t(22), windowEnd = t(2))
        assertEquals(
            listOf(at(3, 10, 22), at(3, 11, 0), at(3, 11, 2)),
            occurrences(rule, from = at(3, 10, 12), to = at(3, 11, 12)),
        )
    }

    @Test
    fun intervalDayFilterAppliesToTheDayTheSeriesStarts() {
        val rule = ScheduleRule.interval(1, everyMinutes = 8 * 60, anchor = t(8), days = DayFilter.weekdays(DayOfWeek.MONDAY))
        // Monday's series ends with Tuesday 00:00; Tuesday has no series of its own.
        assertEquals(
            listOf(at(3, 9, 8), at(3, 9, 16), at(3, 10, 0)),
            occurrences(rule, from = at(3, 9, 0), to = at(3, 11, 0)),
        )
    }

    @Test
    fun afterDoseRulesHaveNoFixedOccurrences() {
        assertEquals(emptyList<Long>(), occurrences(ScheduleRule.afterDose(1, 210), from = at(3, 10, 0), to = at(3, 12, 0)))
    }

    // --- Union ------------------------------------------------------------------------------

    @Test
    fun overlappingRulesMergeEqualTimes() {
        val times = ScheduleRule.timesOfDay(1, listOf(t(8), t(12), t(20)))
        val interval = ScheduleRule.interval(1, everyMinutes = 12 * 60, anchor = t(8))
        assertEquals(
            listOf(at(3, 10, 8), at(3, 10, 12), at(3, 10, 20)),
            occurrences(times, interval, from = at(3, 10, 0), to = at(3, 10, 23)),
        )
    }

    @Test
    fun rulesWithDifferentDayFiltersCombineAsUnion() {
        val weekdays = ScheduleRule.timesOfDay(
            1,
            listOf(t(7)),
            DayFilter.weekdays(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY),
        )
        val weekend = ScheduleRule.timesOfDay(1, listOf(t(10)), DayFilter.weekdays(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))
        // Friday 13 to Monday 16.
        assertEquals(
            listOf(at(3, 13, 7), at(3, 14, 10), at(3, 15, 10), at(3, 16, 7)),
            occurrences(weekdays, weekend, from = at(3, 13, 0), to = at(3, 16, 23)),
        )
    }

    // --- Course dates -----------------------------------------------------------------------

    @Test
    fun noOccurrencesBeforeTheStartDate() {
        val medicine = med.copy(startDate = LocalDate.of(2026, 3, 12))
        assertEquals(
            listOf(at(3, 12, 8)),
            occurrences(ScheduleRule.timesOfDay(1, listOf(t(8))), from = at(3, 10, 0), to = at(3, 12, 12), medicine = medicine),
        )
    }

    @Test
    fun endDateIsTheLastDayWithDoses() {
        val medicine = med.copy(endDate = LocalDate.of(2026, 3, 11))
        assertEquals(
            listOf(at(3, 10, 8), at(3, 10, 14), at(3, 10, 20), at(3, 11, 8), at(3, 11, 14), at(3, 11, 20)),
            occurrences(threeTimesADay(), from = at(3, 10, 0), to = at(3, 14, 0), medicine = medicine),
        )
        assertNull(ScheduleLogic.firstOccurrenceAfter(medicine, listOf(threeTimesADay()), at(3, 11, 21), NY))
    }

    @Test
    fun firstOccurrenceIsFoundFarAhead() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(8)), DayFilter.everyNDays(30))
        val medicine = med.copy(startDate = LocalDate.of(2026, 3, 1))
        assertEquals(at(3, 31, 8), ScheduleLogic.firstOccurrenceAfter(medicine, listOf(rule), at(3, 1, 9), NY))
    }

    // --- Midnight ---------------------------------------------------------------------------

    @Test
    fun midnightTimeBelongsToTheNewDay() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(0)), DayFilter.weekdays(DayOfWeek.WEDNESDAY))
        // Tuesday 10 23:30 -> Wednesday 11 00:00.
        assertEquals(at(3, 11, 0), ScheduleLogic.firstOccurrenceAfter(med, listOf(rule), at(3, 10, 23, 30), NY))
    }

    @Test
    fun lateTimeAndEarlyTimeOnBothSidesOfMidnight() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(23, 30), t(0, 30)))
        assertEquals(
            listOf(at(3, 10, 23, 30), at(3, 11, 0, 30)),
            occurrences(rule, from = at(3, 10, 23), to = at(3, 11, 1)),
        )
    }

    // --- DST --------------------------------------------------------------------------------

    @Test
    fun timeInTheSpringForwardGapMovesForwardByTheGap() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(2, 30)))
        // 02:30 does not exist on 2026-03-08 in New York: it rings at 03:30 EDT.
        val expected = LocalDateTime.of(2026, 3, 8, 3, 30).atOffset(ZoneOffset.ofHours(-4)).toInstant().toEpochMilli()
        assertEquals(listOf(expected), occurrences(rule, from = at(3, 8, 0), to = at(3, 8, 12)))
    }

    @Test
    fun timeRepeatedWhenFallingBackRingsOnceAtTheFirstInstance() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(1, 30)))
        val first = LocalDateTime.of(2026, 11, 1, 1, 30).atOffset(ZoneOffset.ofHours(-4)).toInstant().toEpochMilli()
        assertEquals(listOf(first), occurrences(rule, from = at(11, 1, 0), to = at(11, 1, 12)))
    }

    @Test
    fun timeRepeatedWhenFallingBackInBerlinRingsOnce() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(2, 30)))
        val first = LocalDateTime.of(2026, 10, 25, 2, 30).atOffset(ZoneOffset.ofHours(2)).toInstant().toEpochMilli()
        assertEquals(
            listOf(first),
            occurrences(rule, from = at(10, 25, 0, zone = BERLIN), to = at(10, 25, 12, zone = BERLIN), zone = BERLIN),
        )
    }

    @Test
    fun dailyTimeKeepsTheWallClockAcrossDstChanges() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(8)))
        val spring = occurrences(rule, from = at(3, 7, 0), to = at(3, 8, 12))
        assertEquals(23 * HOUR, spring[1] - spring[0])
        val autumn = occurrences(rule, from = at(10, 31, 0), to = at(11, 1, 12))
        assertEquals(25 * HOUR, autumn[1] - autumn[0])
    }

    @Test
    fun hourlyIntervalFollowsTheWallClockGridOnSpringForward() {
        val rule = ScheduleRule.interval(1, everyMinutes = 60, anchor = t(0))
        val day = occurrences(rule, from = at(3, 7, 23, 59), to = at(3, 8, 23, 59))
        // 24 wall-clock hours, but 02:00 does not exist and merges with 03:00.
        assertEquals(23, day.size)
        assertTrue(day.all { it % HOUR == 0L })
    }

    @Test
    fun hourlyIntervalRingsOnceForTheRepeatedHourOnFallBack() {
        val rule = ScheduleRule.interval(1, everyMinutes = 60, anchor = t(0))
        val day = occurrences(rule, from = at(10, 31, 23, 59), to = at(11, 1, 23, 59))
        assertEquals(24, day.size)
        // Between 01:00 EDT and 02:00 EST two real hours pass.
        val oneAm = LocalDateTime.of(2026, 11, 1, 1, 0).atOffset(ZoneOffset.ofHours(-4)).toInstant().toEpochMilli()
        assertEquals(oneAm + 2 * HOUR, day[day.indexOf(oneAm) + 1])
    }

    @Test
    fun weekdayFilterUsesTheLocalDateInTheZone() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(8)), DayFilter.weekdays(DayOfWeek.MONDAY))
        // Monday 08:00 Berlin is Monday 03:00 in New York: only the given zone's dates count.
        assertEquals(
            listOf(at(3, 9, 8, zone = BERLIN)),
            occurrences(rule, from = at(3, 8, 0, zone = BERLIN), to = at(3, 10, 0, zone = BERLIN), zone = BERLIN),
        )
    }
}
