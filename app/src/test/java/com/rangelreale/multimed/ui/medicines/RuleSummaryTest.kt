package com.rangelreale.multimed.ui.medicines

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.data.DayFilter
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.reminder.t
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalTime

/** The one-line rule summaries of the Medicines list, with the real English strings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS")
class RuleSummaryTest {
    private val res = ApplicationProvider.getApplicationContext<Context>().resources
    private val clock: (LocalTime) -> String = { it.toString() }

    private fun describe(rule: ScheduleRule) = RuleSummary.describe(rule, res, clock)

    @Test
    fun timesOfDay() {
        assertEquals("08:00, 14:00, 20:00 · every day", describe(ScheduleRule.timesOfDay(1, listOf(t(20), t(8), t(14)))))
        assertEquals(
            "09:00 · Mon, Fri",
            describe(ScheduleRule.timesOfDay(1, listOf(t(9)), DayFilter.weekdays(DayOfWeek.FRIDAY, DayOfWeek.MONDAY))),
        )
        assertEquals("09:00 · every 3 days", describe(ScheduleRule.timesOfDay(1, listOf(t(9)), DayFilter.everyNDays(3))))
    }

    @Test
    fun interval() {
        assertEquals("Every 4h from 08:00 · every day", describe(ScheduleRule.interval(1, 240, t(8))))
        assertEquals(
            "Every 4h 30m from 07:00, 07:00–23:00 · every 2 days",
            describe(ScheduleRule.interval(1, 270, t(7), t(7), t(23), DayFilter.everyNDays(2))),
        )
    }

    @Test
    fun afterDose() {
        assertEquals("3h 30m after each dose", describe(ScheduleRule.afterDose(1, 210)))
    }

    @Test
    fun allRules() {
        assertEquals("No schedule", RuleSummary.describeAll(emptyList(), res, clock))
        assertEquals(
            "08:00 · every day; 2h after each dose",
            RuleSummary.describeAll(listOf(ScheduleRule.timesOfDay(1, listOf(t(8))), ScheduleRule.afterDose(1, 120)), res, clock),
        )
    }

    @Test
    fun followingTheTimeTaken() {
        assertEquals(
            "08:00 · every day; follows the time taken",
            RuleSummary.describeAll(listOf(ScheduleRule.timesOfDay(1, listOf(t(8)))), res, clock, followsDose = true),
        )
        assertEquals(
            "2h after each dose",
            RuleSummary.describeAll(listOf(ScheduleRule.afterDose(1, 120)), res, clock, followsDose = true),
        )
    }
}
