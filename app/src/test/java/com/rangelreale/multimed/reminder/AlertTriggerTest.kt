package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.AlertSettings
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.ScheduleRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Alarm trigger (snooze, repeat while ignored, grouping) and heads-up trigger. */
class AlertTriggerTest {
    private val group = 5

    /** A medicine taking one dose a day at [time], with yesterday's dose answered. */
    private fun daily(
        id: Long,
        hour: Int,
        minute: Int = 0,
        state: MedicineAlertState = MedicineAlertState(),
        alert: AlertSettings = AlertSettings(),
    ) = input(
        medicine(id),
        ScheduleRule.timesOfDay(id, listOf(t(hour, minute))),
        events = listOf(taken(at(3, 9, hour, minute), at(3, 9, hour, minute), medicineId = id)),
        state = state,
        alert = alert,
    )

    private fun alarm(vararg inputs: MedicineInput, now: Long, window: Int = group) =
        ScheduleLogic.nextAlarm(inputs.toList(), now, NY, window)

    private fun headsUp(vararg inputs: MedicineInput, now: Long, window: Int = group) =
        ScheduleLogic.nextHeadsUp(inputs.toList(), now, NY, window)

    // --- Basic trigger and repeat (tdtt rules) ----------------------------------------------

    @Test
    fun triggerIsTheDueTimeUntilItRang() {
        assertEquals(1000L, ScheduleLogic.computeTrigger(1000, null, 5))
        // A ring from before this due time does not count.
        assertEquals(1000L, ScheduleLogic.computeTrigger(1000, 500, 5))
    }

    @Test
    fun ignoredAlertRepeatsEveryRepeatMinutesAfterTheLastRing() {
        assertEquals(1000 + 5 * MIN, ScheduleLogic.computeTrigger(1000, 1000, 5))
        assertEquals(2000 + 15 * MIN, ScheduleLogic.computeTrigger(1000, 2000, 15))
    }

    @Test
    fun alarmRingsAtTheDueTime() {
        assertEquals(AlarmPlan(at(3, 10, 8), listOf(DueDose(1, at(3, 10, 8)))), alarm(daily(1, 8), now = at(3, 10, 7)))
    }

    @Test
    fun overdueDoseThatNeverRangTriggersRightAway() {
        // The due time is in the past: the controller fires immediately.
        assertEquals(at(3, 10, 8), alarm(daily(1, 8), now = at(3, 10, 8, 30))!!.triggerAt)
    }

    @Test
    fun overdueDoseRepeatsWhileIgnoredUsingThePerMedicineRepeat() {
        val rang = MedicineAlertState(lastAlertAt = at(3, 10, 8, 10))
        assertEquals(at(3, 10, 8, 15), alarm(daily(1, 8, state = rang), now = at(3, 10, 8, 11))!!.triggerAt)
        val slow = daily(1, 8, state = rang, alert = AlertSettings(repeatMinutes = 30))
        assertEquals(at(3, 10, 8, 40), alarm(slow, now = at(3, 10, 8, 11))!!.triggerAt)
    }

    @Test
    fun nextOccurrenceComingDueRingsEvenBeforeTheNextRepeat() {
        val med = input(
            medicine(1),
            threeTimesADay(),
            events = listOf(taken(at(3, 10, 8), at(3, 10, 8))),
            state = MedicineAlertState(lastAlertAt = at(3, 10, 14)),
            alert = AlertSettings(repeatMinutes = 600),
        )
        val plan = alarm(med, now = at(3, 10, 14, 30))!!
        assertEquals(at(3, 10, 20), plan.triggerAt)
        assertEquals(listOf(DueDose(1, at(3, 10, 20))), plan.doses)
    }

    @Test
    fun noAlarmWithoutAnyActiveScheduledMedicine() {
        assertNull(alarm(now = at(3, 10, 8)))
        assertNull(alarm(input(medicine(1, active = false), threeTimesADay()), now = at(3, 10, 8)))
        assertNull(alarm(input(medicine(1), ScheduleRule.afterDose(1, 210)), now = at(3, 10, 8)))
    }

    @Test
    fun stoppedMedicineDoesNotRingUntilItResumes() {
        val stopped = daily(1, 8, state = MedicineAlertState(stoppedAt = at(3, 10, 7)))
        assertEquals(at(3, 11, 8), alarm(stopped, now = at(3, 10, 7, 30))!!.triggerAt)
    }

    // --- Snooze -----------------------------------------------------------------------------

    @Test
    fun snoozeReplacesTheDueTimeForAlerting() {
        val snoozed = MedicineAlertState(
            snoozedDueAt = at(3, 10, 8),
            snoozedUntil = at(3, 10, 8, 15),
            lastAlertAt = at(3, 10, 8),
        )
        val plan = alarm(daily(1, 8, state = snoozed), now = at(3, 10, 8, 1))!!
        assertEquals(at(3, 10, 8, 15), plan.triggerAt)
        assertEquals(listOf(DueDose(1, at(3, 10, 8))), plan.doses)
    }

    @Test
    fun snoozeRightAfterTheRingIsNotMistakenForAGroupedRing() {
        val snoozed = MedicineAlertState(
            snoozedDueAt = at(3, 10, 8),
            snoozedUntil = at(3, 10, 8, 5),
            lastAlertAt = at(3, 10, 8),
        )
        assertEquals(at(3, 10, 8, 5), alarm(daily(1, 8, state = snoozed), now = at(3, 10, 8), window = 15)!!.triggerAt)
    }

    @Test
    fun snoozedAlertRepeatsAfterRingingAgain() {
        val rangAgain = MedicineAlertState(
            snoozedDueAt = at(3, 10, 8),
            snoozedUntil = at(3, 10, 8, 15),
            lastAlertAt = at(3, 10, 8, 15),
        )
        assertEquals(at(3, 10, 8, 20), alarm(daily(1, 8, state = rangAgain), now = at(3, 10, 8, 16))!!.triggerAt)
    }

    @Test
    fun snoozeEndsWhenTheNextOccurrenceComesDue() {
        val state = MedicineAlertState(snoozedDueAt = at(3, 10, 8), snoozedUntil = at(3, 10, 14, 30))
        val med = input(medicine(1), threeTimesADay(), events = listOf(taken(at(3, 9, 20), at(3, 9, 20))), state = state)
        assertEquals(at(3, 10, 14), alarm(med, now = at(3, 10, 13))!!.triggerAt)
        val status = ScheduleLogic.evaluate(med, at(3, 10, 14, 5), NY)
        assertEquals(at(3, 10, 14), status.pendingDueAt)
        assertNull(status.snoozedUntil)
    }

    // --- Grouping ---------------------------------------------------------------------------

    @Test
    fun dosesWithinTheGroupWindowRingTogetherAtTheEarliest() {
        val plan = alarm(daily(1, 8), daily(2, 8, 5), daily(3, 8, 2), now = at(3, 10, 7))!!
        assertEquals(at(3, 10, 8), plan.triggerAt)
        assertEquals(
            listOf(DueDose(1, at(3, 10, 8)), DueDose(3, at(3, 10, 8, 2)), DueDose(2, at(3, 10, 8, 5))),
            plan.doses,
        )
    }

    @Test
    fun doseJustOutsideTheGroupWindowRingsSeparately() {
        val plan = alarm(daily(1, 8), daily(2, 8, 6), now = at(3, 10, 7))!!
        assertEquals(listOf(DueDose(1, at(3, 10, 8))), plan.doses)
        assertEquals(at(3, 10, 8, 6), alarm(daily(2, 8, 6), now = at(3, 10, 7))!!.triggerAt)
    }

    @Test
    fun groupWindowIsMeasuredFromTheEarliestNotChained() {
        val plan = alarm(daily(1, 8), daily(2, 8, 4), daily(3, 8, 8), now = at(3, 10, 7))!!
        assertEquals(listOf(1L, 2L), plan.doses.map { it.medicineId })
    }

    @Test
    fun zeroGroupWindowOnlyGroupsEqualTimes() {
        val plan = alarm(daily(1, 8), daily(2, 8), daily(3, 8, 1), now = at(3, 10, 7), window = 0)!!
        assertEquals(listOf(1L, 2L), plan.doses.map { it.medicineId })
    }

    @Test
    fun doseRungEarlyWithItsGroupDoesNotRingAgainAtItsOwnDueTime() {
        // Both rang together at 08:00; medicine 2 is due at 08:04.
        val rang = MedicineAlertState(lastAlertAt = at(3, 10, 8))
        val plan = alarm(daily(1, 8, state = rang), daily(2, 8, 4, state = rang), now = at(3, 10, 8, 1))!!
        // Next ring is the repeat for both, not a separate ring at 08:04.
        assertEquals(at(3, 10, 8, 5), plan.triggerAt)
        assertEquals(listOf(1L, 2L), plan.doses.map { it.medicineId })
    }

    @Test
    fun repeatOfOneMedicineGroupsWithAnotherComingDue() {
        val rang = MedicineAlertState(lastAlertAt = at(3, 10, 8))
        val plan = alarm(daily(1, 8, state = rang), daily(2, 8, 9), now = at(3, 10, 8, 1))!!
        assertEquals(at(3, 10, 8, 5), plan.triggerAt)
        assertEquals(listOf(DueDose(1, at(3, 10, 8)), DueDose(2, at(3, 10, 8, 9))), plan.doses)
    }

    // --- Heads-up ---------------------------------------------------------------------------

    @Test
    fun headsUpShowsPreAlertMinutesBeforeTheDose() {
        assertEquals(
            HeadsUpPlan(at(3, 10, 7, 50), listOf(DueDose(1, at(3, 10, 8)))),
            headsUp(daily(1, 8), now = at(3, 10, 6)),
        )
    }

    @Test
    fun headsUpUsesThePerMedicineOverride() {
        val early = daily(1, 8, alert = AlertSettings(preAlertMinutes = 30))
        assertEquals(at(3, 10, 7, 30), headsUp(early, now = at(3, 10, 6))!!.showAt)
    }

    @Test
    fun headsUpWhoseTimePassedShowsRightAway() {
        assertEquals(at(3, 10, 7, 55), headsUp(daily(1, 8), now = at(3, 10, 7, 55))!!.showAt)
    }

    @Test
    fun headsUpShowsOncePerDueTime() {
        val shown = MedicineAlertState(preAlertShownFor = at(3, 10, 8))
        assertNull(headsUp(daily(1, 8, state = shown), now = at(3, 10, 7, 55)))
        val med = input(
            medicine(1),
            threeTimesADay(),
            events = listOf(taken(at(3, 9, 20), at(3, 9, 20))),
            state = shown,
        )
        // The banner for 08:00 was shown; the next one is for 14:00 once 08:00 is answered.
        val answered = med.copy(events = med.events + taken(at(3, 10, 8), at(3, 10, 8)))
        assertEquals(at(3, 10, 13, 50), headsUp(answered, now = at(3, 10, 8, 1))!!.showAt)
    }

    @Test
    fun headsUpOffWhenZeroMinutes() {
        assertNull(headsUp(daily(1, 8, alert = AlertSettings(preAlertMinutes = 0)), now = at(3, 10, 6)))
    }

    @Test
    fun noHeadsUpOnceTheDoseIsDue() {
        assertNull(ScheduleLogic.computePreAlert(at(3, 10, 8), 10, null, at(3, 10, 8)))
    }

    @Test
    fun noHeadsUpForADoseSatisfiedEarly() {
        val early = daily(1, 8).let { it.copy(events = it.events + taken(at(3, 10, 8), at(3, 10, 7))) }
        assertEquals(at(3, 11, 7, 50), headsUp(early, now = at(3, 10, 7, 1))!!.showAt)
    }

    @Test
    fun headsUpsWithinTheGroupWindowShowTogether() {
        val plan = headsUp(daily(1, 8), daily(2, 8, 5), daily(3, 9), now = at(3, 10, 6))!!
        assertEquals(at(3, 10, 7, 50), plan.showAt)
        assertEquals(listOf(1L, 2L), plan.doses.map { it.medicineId })
    }

    @Test
    fun stoppedMedicineHasNoHeadsUpUntilItResumes() {
        val stopped = daily(1, 8, state = MedicineAlertState(stoppedAt = at(3, 10, 7)))
        assertEquals(at(3, 11, 7, 50), headsUp(stopped, now = at(3, 10, 7, 1))!!.showAt)
    }
}
