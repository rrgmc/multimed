package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.ui.home.HomeViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Doses of an AfterDose medicine taken while the previous one was still in effect. */
class OverlappingDosesTest {
    private val rule = ScheduleRule.afterDose(1, 480)
    private val first = taken(null, at(3, 10, 8), nextDueAt = at(3, 10, 16))
    private val second = taken(null, at(3, 10, 13), nextDueAt = at(3, 10, 21))

    private fun doses(vararg events: DoseEvent, now: Long, rule: ScheduleRule = this.rule) =
        ScheduleLogic.overlappingDoses(input(medicine(), rule, events = events.toList()), now)

    @Test
    fun oneDoseDoesNotOverlap() {
        assertTrue(doses(first, now = at(3, 10, 12)).isEmpty())
        assertTrue(doses(now = at(3, 10, 12)).isEmpty())
    }

    @Test
    fun everyActiveDoseIsListedOldestFirst() {
        val both = listOf(ActiveDose(at(3, 10, 8), at(3, 10, 16)), ActiveDose(at(3, 10, 13), at(3, 10, 21)))
        assertEquals(both, doses(second, first, now = at(3, 10, 14)))
    }

    @Test
    fun theListGoesAwayWhenTheOlderDoseEnds() {
        assertEquals(2, doses(first, second, now = at(3, 10, 16) - 1).size)
        assertTrue(doses(first, second, now = at(3, 10, 16)).isEmpty())
    }

    @Test
    fun anOlderDoseOutlivingTheLatestIsStillListed() {
        val short = taken(null, at(3, 10, 13), nextDueAt = at(3, 10, 15))
        assertEquals(listOf(ActiveDose(at(3, 10, 8), at(3, 10, 16))), doses(first, short, now = at(3, 10, 15, 30)))
    }

    @Test
    fun aDoseTakenAfterTheLastMinuteTickIsListed() {
        // Home's clock moves once a minute: a dose just logged can be later than it.
        assertEquals(2, doses(first, second, now = at(3, 10, 13) - 30_000).size)
    }

    @Test
    fun fixedSchedulesNeverOverlap() {
        assertTrue(doses(first, second, now = at(3, 10, 14), rule = threeTimesADay()).isEmpty())
    }

    @Test
    fun remindersFollowOnlyTheLatestDose() {
        val input = input(medicine(), rule, events = listOf(first, second))
        // Nothing is due when the first dose ends; the next dose counts from the second.
        val status = ScheduleLogic.evaluate(input, at(3, 10, 17), NY)
        assertEquals(null, status.pendingDueAt)
        assertEquals(at(3, 10, 21), status.nextDueAt)
        assertTrue(status.missedDueTimes.isEmpty())
    }

    @Test
    fun homeListsThemAlsoWhileStopped() {
        val medicines = listOf(MedicineWithRules(medicine(), listOf(rule)))
        fun home(states: Map<Long, MedicineAlertState>) =
            HomeViewModel.buildState(medicines, listOf(first, second), GlobalSettings(), states, emptyMap(), at(3, 10, 14), NY)
        val running = home(emptyMap())
        assertEquals(2, running.overlapping.getValue(1).size)
        assertEquals(listOf(at(3, 10, 21)), running.upcoming.filter { it.isNext }.map { it.dueAt })
        val stopped = home(mapOf(1L to MedicineAlertState(stoppedAt = at(3, 10, 13, 30))))
        assertEquals(1, stopped.stopped.size)
        assertEquals(2, stopped.overlapping.getValue(1).size)
    }
}
