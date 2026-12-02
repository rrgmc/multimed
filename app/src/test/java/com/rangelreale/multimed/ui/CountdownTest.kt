package com.rangelreale.multimed.ui

import com.rangelreale.multimed.reminder.HOUR
import com.rangelreale.multimed.reminder.MIN
import com.rangelreale.multimed.reminder.NY
import com.rangelreale.multimed.reminder.at
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CountdownTest {
    @Test
    fun formatsMinutesHoursAndDays() {
        assertEquals("0m", Countdown.formatDuration(0))
        assertEquals("45m", Countdown.formatDuration(45 * MIN))
        assertEquals("2h", Countdown.formatDuration(2 * HOUR))
        assertEquals("1h 23m", Countdown.formatDuration(HOUR + 23 * MIN))
        assertEquals("1d", Countdown.formatDuration(24 * HOUR))
        assertEquals("2d 3h", Countdown.formatDuration(51 * HOUR + 59 * MIN))
        assertEquals("0m", Countdown.formatDuration(-5 * MIN))
        assertEquals("3h 30m", Countdown.formatMinutes(210))
    }

    @Test
    fun remainingRoundsUpToTheMinute() {
        assertEquals("1m", Countdown.formatRemaining(1))
        assertEquals("1h 23m", Countdown.formatRemaining(HOUR + 22 * MIN + 1))
        assertEquals("1h 23m", Countdown.formatRemaining(HOUR + 23 * MIN))
    }

    @Test
    fun urgentWithinTheHeadsUpTimePlusFiveMinutes() {
        assertTrue(Countdown.isUrgent(15 * MIN, preAlertMinutes = 10))
        assertFalse(Countdown.isUrgent(15 * MIN + 1, preAlertMinutes = 10))
        assertTrue(Countdown.isUrgent(-HOUR, preAlertMinutes = 10))
        assertTrue(Countdown.isUrgent(5 * MIN, preAlertMinutes = 0))
    }

    @Test
    fun daysFromTodayUsesLocalDates() {
        val now = at(3, 10, 23, 30)
        assertEquals(0L, Countdown.daysFromToday(at(3, 10, 0, 1), now, NY))
        assertEquals(1L, Countdown.daysFromToday(at(3, 11, 0, 1), now, NY))
        assertEquals(-1L, Countdown.daysFromToday(at(3, 9, 23, 59), now, NY))
        assertEquals(3L, Countdown.daysFromToday(at(3, 13, 8), now, NY))
    }

    @Test
    fun nextMinuteDelay() {
        assertEquals(MIN, Countdown.untilNextMinute(10 * MIN))
        assertEquals(1L, Countdown.untilNextMinute(10 * MIN - 1))
    }
}
