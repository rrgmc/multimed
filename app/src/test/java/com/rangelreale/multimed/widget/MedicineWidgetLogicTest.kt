package com.rangelreale.multimed.widget

import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.reminder.HOUR
import com.rangelreale.multimed.reminder.MIN
import com.rangelreale.multimed.reminder.NY
import com.rangelreale.multimed.reminder.at
import com.rangelreale.multimed.reminder.medicine
import com.rangelreale.multimed.reminder.t
import com.rangelreale.multimed.reminder.taken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MedicineWidgetLogicTest {
    private val now = at(3, 10, 12)

    /** An AfterDose medicine (4 hours by default), started an hour before [now]'s day. */
    private fun afterDose(id: Long = 1, active: Boolean = true, totalDoses: Int? = null) = MedicineWithRules(
        medicine(id, activeSince = at(3, 10, 0), active = active).copy(totalDoses = totalDoses),
        listOf(ScheduleRule.afterDose(id, 240)),
    )

    /** Due daily at 14:00. */
    private fun daily(id: Long = 2) =
        MedicineWithRules(medicine(id, activeSince = now - HOUR), listOf(ScheduleRule.timesOfDay(id, listOf(t(14)))))

    private fun build(
        medicines: List<MedicineWithRules>,
        events: List<DoseEvent> = emptyList(),
        states: Map<Long, MedicineAlertState> = emptyMap(),
        id: Long = 1,
        at: Long = now,
    ) = MedicineWidgetLogic.build(id, medicines, events, GlobalSettings(), states, at, NY)

    @Test
    fun afterDoseWaitsToBeStarted() {
        val state = build(listOf(afterDose()))
        assertEquals(MedicineWidgetStatus.NotStarted, state.status)
        assertTrue(state.afterDose)
        assertNull(state.lastTakenAt)
        assertNull(state.progress)
        assertTrue(state.takeOnTap)
    }

    @Test
    fun startedAfterDoseCountsDownWithProgress() {
        // Taken at 11:00, next dose planned 4 hours later: a quarter of the way at noon.
        val events = listOf(taken(null, at(3, 10, 11), nextDueAt = at(3, 10, 15)).copy(intervalMinutes = 240))
        val state = build(listOf(afterDose()), events)
        assertEquals(MedicineWidgetStatus.Next(at(3, 10, 15), DoseLabel.In("3h", urgent = false)), state.status)
        assertEquals(at(3, 10, 11), state.lastTakenAt)
        assertEquals(0.25f, state.progress!!, 0.001f)
        assertFalse(state.takeOnTap)
    }

    @Test
    fun overdueAfterDoseIsDue() {
        val events = listOf(taken(null, at(3, 10, 7), nextDueAt = at(3, 10, 11, 50)))
        val state = build(listOf(afterDose()), events)
        assertEquals(MedicineWidgetStatus.Due(at(3, 10, 11, 50), DoseLabel.Late("10m")), state.status)
        assertNull(state.progress)
        assertTrue(state.takeOnTap)
    }

    @Test
    fun stoppedAfterDoseShowsWhenTheEffectEnds() {
        val events = listOf(taken(null, at(3, 10, 11), nextDueAt = at(3, 10, 15)))
        val state = build(listOf(afterDose()), events, mapOf(1L to MedicineAlertState(stoppedAt = now - MIN)))
        assertEquals(MedicineWidgetStatus.Stopped(effectEndsAt = at(3, 10, 15), resumesAt = null), state.status)
        assertEquals(0.25f, state.progress!!, 0.001f)
    }

    @Test
    fun fixedScheduleShowsItsNextDoseWithoutProgress() {
        val state = build(listOf(daily()), listOf(taken(at(3, 9, 14), at(3, 9, 14, 5), medicineId = 2)), id = 2)
        assertEquals(MedicineWidgetStatus.Next(at(3, 10, 14), DoseLabel.In("2h", urgent = false)), state.status)
        assertFalse(state.afterDose)
        assertEquals(at(3, 9, 14, 5), state.lastTakenAt)
        assertNull(state.progress)
    }

    @Test
    fun stoppedFixedScheduleResumesTomorrow() {
        val state = build(listOf(daily()), states = mapOf(2L to MedicineAlertState(stoppedAt = now - MIN)), id = 2)
        assertEquals(MedicineWidgetStatus.Stopped(effectEndsAt = null, resumesAt = at(3, 11, 14)), state.status)
    }

    @Test
    fun courseCountsTakenDoses() {
        val events = listOf(
            taken(null, at(3, 10, 3), nextDueAt = at(3, 10, 7)),
            taken(null, at(3, 10, 11), nextDueAt = at(3, 10, 15)),
        )
        val state = build(listOf(afterDose(totalDoses = 10)), events)
        assertEquals(2, state.takenCount)
        assertEquals(10, state.medicine?.totalDoses)
    }

    @Test
    fun inactiveAndRemovedMedicines() {
        assertEquals(MedicineWidgetStatus.Inactive, build(listOf(afterDose(active = false))).status)
        val removed = build(listOf(afterDose()), id = 9)
        assertEquals(MedicineWidgetStatus.Removed, removed.status)
        assertNull(removed.medicine)
        assertNull(MedicineWidgetLogic.nextRefresh(removed))
    }

    @Test
    fun layoutGrowsWithTheSize() {
        assertEquals(MedicineLayout.TINY, MedicineWidgetLogic.layout(60f, 40f))
        assertEquals(MedicineLayout.TINY, MedicineWidgetLogic.layout(60f, 200f))
        assertEquals(MedicineLayout.COMPACT, MedicineWidgetLogic.layout(110f, 40f))
        assertEquals(MedicineLayout.MEDIUM, MedicineWidgetLogic.layout(110f, 110f))
        assertEquals(MedicineLayout.LARGE, MedicineWidgetLogic.layout(250f, 180f))
    }

    @Test
    fun refreshesWhenTheCountdownOrTheTimeSinceChanges() {
        // Next dose 15:00:30: its countdown changes at 12:00:30, before the next whole minute.
        val events = listOf(taken(null, at(3, 10, 11) + 45_000, nextDueAt = at(3, 10, 15) + 30_000))
        val state = build(listOf(afterDose()), events)
        assertEquals(now + 30_000, MedicineWidgetLogic.nextRefresh(state))
        // At 12:00:40, "taken 1h ago" turns to "1h 1m" at 12:00:45, before the countdown and the minute.
        assertEquals(now + 45_000, MedicineWidgetLogic.nextRefresh(build(listOf(afterDose()), events, at = now + 40_000)))
    }

    @Test
    fun progressIsClamped() {
        assertEquals(0f, MedicineWidgetLogic.progress(100, 200, 50)!!, 0f)
        assertEquals(1f, MedicineWidgetLogic.progress(100, 200, 250)!!, 0f)
        assertNull(MedicineWidgetLogic.progress(200, 200, 250))
        assertNull(MedicineWidgetLogic.progress(null, 200, 250))
    }
}
