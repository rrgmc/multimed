package com.rangelreale.multimed.ui.home

import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.reminder.NY
import com.rangelreale.multimed.reminder.at
import com.rangelreale.multimed.reminder.threeTimesADay
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the take sheet offers *Stop for today without a dose*. */
class TakeChoiceTest {
    private val now = at(3, 10, 14, 5)
    private val medicine = Medicine(id = 1, name = "A", activeSince = at(3, 10, 0))
    private val dose = DoseEvent(id = 1, medicineId = 1, status = DoseStatus.TAKEN, takenAt = at(3, 10, 9), nextDueAt = at(3, 10, 13), intervalMinutes = 240)

    private fun canStop(rule: ScheduleRule, events: List<DoseEvent> = emptyList(), stoppedAt: Long? = null): Boolean =
        HomeViewModel.buildState(
            listOf(MedicineWithRules(medicine, listOf(rule))),
            events,
            GlobalSettings(),
            mapOf(1L to MedicineAlertState(stoppedAt = stoppedAt)),
            emptyMap(),
            now,
            NY,
        ).choices.single().canStop

    @Test
    fun aMedicineWithADoseScheduledCanBeStopped() {
        assertTrue(canStop(threeTimesADay(1)))
        assertTrue(canStop(ScheduleRule.afterDose(1, 240), listOf(dose)))
    }

    @Test
    fun oneNotStartedOrAlreadyStoppedCannot() {
        assertFalse(canStop(ScheduleRule.afterDose(1, 240)))
        assertFalse(canStop(ScheduleRule.afterDose(1, 240), listOf(dose), stoppedAt = now - 60_000))
        assertFalse(canStop(threeTimesADay(1), stoppedAt = now - 60_000))
    }
}
