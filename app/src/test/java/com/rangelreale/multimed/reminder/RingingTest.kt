package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.AlertSettings
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.data.resolveAlertSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which doses ring together (the alarm's group), snoozing a dose rung early, combined settings. */
class RingingTest {
    private val group = 5

    private fun daily(id: Long, hour: Int, minute: Int = 0, state: MedicineAlertState = MedicineAlertState()) = input(
        medicine(id),
        ScheduleRule.timesOfDay(id, listOf(t(hour, minute))),
        events = listOf(taken(at(3, 9, hour, minute), at(3, 9, hour, minute), medicineId = id)),
        state = state,
    )

    private fun ringing(vararg inputs: MedicineInput, now: Long, window: Int = group) =
        ScheduleLogic.ringing(inputs.toList(), now, NY, window)

    @Test
    fun nothingRingsBeforeTheDueTime() {
        assertEquals(emptyList<DueDose>(), ringing(daily(1, 8), daily(2, 8, 3), now = at(3, 10, 7, 59)))
    }

    @Test
    fun everyOverdueDoseRings() {
        val doses = ringing(daily(2, 8, 3), daily(1, 8), now = at(3, 10, 8, 4))
        assertEquals(listOf(DueDose(1, at(3, 10, 8)), DueDose(2, at(3, 10, 8, 3))), doses)
    }

    @Test
    fun doseRungEarlyWithItsGroupRingsBeforeItsTime() {
        val rang = MedicineAlertState(lastAlertAt = at(3, 10, 8))
        val doses = ringing(daily(1, 8, state = rang), daily(2, 8, 3, state = rang), now = at(3, 10, 8))
        assertEquals(listOf(DueDose(1, at(3, 10, 8)), DueDose(2, at(3, 10, 8, 3))), doses)
        // Not rung yet: it waits for its own time.
        assertEquals(listOf(DueDose(1, at(3, 10, 8))), ringing(daily(1, 8, state = rang), daily(2, 8, 3), now = at(3, 10, 8)))
    }

    @Test
    fun aRingLongBeforeTheDueTimeDoesNotPullItIn() {
        val rangEarlier = MedicineAlertState(lastAlertAt = at(3, 10, 7, 50))
        assertEquals(emptyList<DueDose>(), ringing(daily(2, 8, 3, state = rangEarlier), now = at(3, 10, 8)))
    }

    @Test
    fun snoozedDoseStopsRingingUntilTheSnoozeEnds() {
        val snoozed = MedicineAlertState(snoozedDueAt = at(3, 10, 8), snoozedUntil = at(3, 10, 8, 15), lastAlertAt = at(3, 10, 8))
        val meds = arrayOf(daily(1, 8, state = snoozed), daily(2, 8))
        assertEquals(listOf(DueDose(2, at(3, 10, 8))), ringing(*meds, now = at(3, 10, 8, 1)))
        assertEquals(listOf(DueDose(1, at(3, 10, 8)), DueDose(2, at(3, 10, 8))), ringing(*meds, now = at(3, 10, 8, 15)))
    }

    @Test
    fun inactiveMedicineNeverRings() {
        val off = input(medicine(1, active = false), ScheduleRule.timesOfDay(1, listOf(t(8))))
        assertEquals(emptyList<DueDose>(), ringing(off, now = at(3, 10, 9)))
    }

    @Test
    fun snoozingADoseRungEarlyHoldsItUntilTheSnoozeEnds() {
        // Rang at 08:00 with a dose due at 08:03, then snoozed for 15 minutes.
        val state = MedicineAlertState(snoozedDueAt = at(3, 10, 8, 3), snoozedUntil = at(3, 10, 8, 15), lastAlertAt = at(3, 10, 8))
        val med = daily(2, 8, 3, state = state)
        assertEquals(emptyList<DueDose>(), ringing(med, now = at(3, 10, 8, 1)))
        assertEquals(emptyList<DueDose>(), ringing(med, now = at(3, 10, 8, 5)))
        val plan = ScheduleLogic.nextAlarm(listOf(med), at(3, 10, 8, 1), NY, group)!!
        assertEquals(at(3, 10, 8, 15), plan.triggerAt)
        assertEquals(listOf(DueDose(2, at(3, 10, 8, 3))), ringing(med, now = at(3, 10, 8, 15)))
    }

    @Test
    fun ringingDosesRepeatWhileIgnored() {
        val rang = MedicineAlertState(lastAlertAt = at(3, 10, 8))
        val plan = ScheduleLogic.nextAlarm(listOf(daily(1, 8, state = rang), daily(2, 8, 3, state = rang)), at(3, 10, 8), NY, group)!!
        assertEquals(at(3, 10, 8, 5), plan.triggerAt)
        assertEquals(listOf(1L, 2L), plan.doses.map { it.medicineId })
    }

    @Test
    fun groupKeepsRingingIfAnyDoesAndUsesTheFirstSound() {
        val gentle = AlertSettings(keepRinging = false, alarmSound = "a")
        val strong = AlertSettings(keepRinging = true, alarmSound = "b")
        assertEquals(AlertSettings(keepRinging = true, alarmSound = "a"), ScheduleLogic.combineAlerts(listOf(gentle, strong)))
        assertEquals(gentle, ScheduleLogic.combineAlerts(listOf(gentle)))
        assertNull(ScheduleLogic.combineAlerts(emptyList()))
    }

    @Test
    fun groupTakesRepeatVibrateAndVolumeBoostFromTheGlobalSettings() {
        val global = GlobalSettings(repeatMinutes = 9, vibrate = false, raiseVolume = false, keepRinging = false)
        val alerts = listOf(
            resolveAlertSettings(global, Medicine(name = "A", activeSince = 0, alarmSound = "a")),
            resolveAlertSettings(global, Medicine(name = "B", activeSince = 0, keepRinging = true, alarmSound = "b")),
        )
        assertEquals(
            AlertSettings(repeatMinutes = 9, keepRinging = true, alarmSound = "a", vibrate = false, raiseVolume = false),
            ScheduleLogic.combineAlerts(alerts),
        )
    }
}
