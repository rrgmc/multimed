package com.rangelreale.multimed.ui

import com.rangelreale.multimed.data.RecentIntervals
import com.rangelreale.multimed.reminder.NY
import com.rangelreale.multimed.reminder.NextDose
import com.rangelreale.multimed.reminder.at
import com.rangelreale.multimed.reminder.t
import org.junit.Assert.assertEquals
import org.junit.Test

/** The next-dose picker's pure rules (tdtt parity). */
class NextReminderMathTest {
    @Test
    fun stepsOf15MinutesStayWithin15MinutesAnd24Hours() {
        assertEquals(225, NextReminderMath.step(210, 1))
        assertEquals(195, NextReminderMath.step(210, -1))
        assertEquals(15, NextReminderMath.step(20, -1))
        assertEquals(15, NextReminderMath.step(15, -1))
        assertEquals(24 * 60, NextReminderMath.step(24 * 60, 1))
    }

    @Test
    fun roundsDownAndUpToTheNearestHalfHour() {
        val due = at(3, 10, 11, 47)
        assertEquals(at(3, 10, 11, 30), NextReminderMath.roundToHalfHour(due, up = false, NY))
        assertEquals(at(3, 10, 12), NextReminderMath.roundToHalfHour(due, up = true, NY))
        // Already on :00 / :30: no rounding offered.
        assertEquals(emptyList<Long>(), NextReminderMath.roundChoices(at(3, 10, 12), at(3, 10, 9), NY))
        // Up past midnight.
        assertEquals(at(3, 11, 0), NextReminderMath.roundToHalfHour(at(3, 10, 23, 40), up = true, NY))
    }

    @Test
    fun roundingToATimeAlreadyPastIsNotOffered() {
        val due = at(3, 10, 9, 10)
        assertEquals(listOf(at(3, 10, 9), at(3, 10, 9, 30)), NextReminderMath.roundChoices(due, at(3, 10, 8), NY))
        assertEquals(listOf(at(3, 10, 9, 30)), NextReminderMath.roundChoices(due, at(3, 10, 9, 5), NY))
    }

    @Test
    fun durationCountsFromTheTakenTime() {
        assertEquals(at(3, 10, 11, 30), NextReminderMath.resolve(at(3, 10, 8), NextDose.After(210), at(3, 10, 9), NY))
        // Across midnight.
        assertEquals(at(3, 11, 1, 30), NextReminderMath.resolve(at(3, 10, 22), NextDose.After(210), at(3, 10, 22), NY))
    }

    @Test
    fun clockTimeIsItsNextOccurrenceCrossingMidnight() {
        // Later today.
        assertEquals(at(3, 10, 18), NextReminderMath.resolve(at(3, 10, 8), NextDose.At(t(18)), at(3, 10, 9), NY))
        // Earlier than now: tomorrow.
        assertEquals(at(3, 11, 0, 30), NextReminderMath.resolve(at(3, 10, 22), NextDose.At(t(0, 30)), at(3, 10, 23), NY))
        assertEquals(at(3, 11, 7), NextReminderMath.resolve(at(3, 10, 8), NextDose.At(t(7)), at(3, 10, 9), NY))
    }

    @Test
    fun takenAtClockTimeAheadOfNowMeansYesterday() {
        assertEquals(at(3, 10, 7, 45), NextReminderMath.takenAtFromClock(t(7, 45), at(3, 10, 8), NY))
        assertEquals(at(3, 9, 23, 50), NextReminderMath.takenAtFromClock(t(23, 50), at(3, 10, 0, 10), NY))
    }

    @Test
    fun recentDurationsAreMostRecentFirstWithoutDuplicatesAtMostFour() {
        var recent = emptyList<Int>()
        for (m in listOf(180, 240, 180, 120, 90, 60)) recent = RecentIntervals.remember(recent, m)
        assertEquals(listOf(60, 90, 120, 180), recent)
    }

    @Test
    fun quickChoicesPutTheRuleDefaultFirst() {
        assertEquals(listOf(210, 180, 240, 120), RecentIntervals.quickChoices(210, listOf(180, 210, 240, 120, 90)))
        assertEquals(listOf(210), RecentIntervals.quickChoices(210, emptyList()))
    }

    @Test
    fun recentDurationsRoundTripAndDropMalformedEntries() {
        val all = mapOf(2L to listOf(180, 240), 1L to listOf(60))
        assertEquals(all, RecentIntervals.decode(RecentIntervals.encode(all)))
        assertEquals("1:60;2:180,240", RecentIntervals.encode(all))
        assertEquals(mapOf(3L to listOf(45)), RecentIntervals.decode("x:1;3:45,abc,-5;4:;garbage"))
        assertEquals(emptyMap<Long, List<Int>>(), RecentIntervals.decode(null))
    }
}
