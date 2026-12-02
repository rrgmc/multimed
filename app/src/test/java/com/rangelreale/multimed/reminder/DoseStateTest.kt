package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.AlertSettings
import com.rangelreale.multimed.data.DayFilter
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.ScheduleRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** Pending and missed doses, early doses, AfterDose, stop for today, course end, Home list. */
class DoseStateTest {
    private val med = medicine()
    private val tid = threeTimesADay()

    private fun evaluate(input: MedicineInput, now: Long) = ScheduleLogic.evaluate(input, now, NY)

    // --- Pending and missed -----------------------------------------------------------------

    @Test
    fun overdueDoseStaysPendingUntilTheNextOccurrenceIsDue() {
        val status = evaluate(input(med, tid, events = listOf(taken(at(3, 10, 8), at(3, 10, 8)))), at(3, 10, 19, 59))
        assertEquals(at(3, 10, 14), status.pendingDueAt)
        assertEquals(emptyList<Long>(), status.missedDueTimes)
        assertEquals(at(3, 10, 20), status.nextDueAt)
    }

    @Test
    fun overdueDoseBecomesMissedWhenTheNextOccurrenceComesDue() {
        val status = evaluate(input(med, tid, events = listOf(taken(at(3, 10, 8), at(3, 10, 8)))), at(3, 10, 20))
        assertEquals(at(3, 10, 20), status.pendingDueAt)
        assertEquals(listOf(at(3, 10, 14)), status.missedDueTimes)
    }

    @Test
    fun onlyTheLatestUnansweredOccurrenceStaysPending() {
        val status = evaluate(input(med, tid, events = listOf(taken(at(3, 10, 8), at(3, 10, 8)))), at(3, 11, 15))
        assertEquals(at(3, 11, 14), status.pendingDueAt)
        assertEquals(listOf(at(3, 10, 14), at(3, 10, 20), at(3, 11, 8)), status.missedDueTimes)
    }

    @Test
    fun recordedMissedDosesAreNotReportedAgain() {
        val events = listOf(taken(at(3, 10, 8), at(3, 10, 8)), missed(at(3, 10, 14)))
        val status = evaluate(input(med, tid, events = events), at(3, 10, 20, 30))
        assertEquals(at(3, 10, 20), status.pendingDueAt)
        assertEquals(emptyList<Long>(), status.missedDueTimes)
    }

    @Test
    fun takenOrSkippedOccurrenceIsNotPending() {
        val takenStatus = evaluate(input(med, tid, events = listOf(taken(at(3, 10, 14), at(3, 10, 14, 20)))), at(3, 10, 15))
        assertNull(takenStatus.pendingDueAt)
        assertEquals(at(3, 10, 20), takenStatus.nextDueAt)
        val skippedStatus = evaluate(input(med, tid, events = listOf(skipped(at(3, 10, 14)))), at(3, 10, 15))
        assertNull(skippedStatus.pendingDueAt)
    }

    @Test
    fun occurrencesBeforeTheMedicineWasActiveAreIgnored() {
        val status = evaluate(input(medicine(activeSince = at(3, 10, 9)), tid), at(3, 10, 10))
        assertNull(status.pendingDueAt)
        assertEquals(emptyList<Long>(), status.missedDueTimes)
        assertEquals(at(3, 10, 14), status.nextDueAt)
    }

    @Test
    fun missedDosesOlderThanTheLookbackAreNotReported() {
        val status = evaluate(input(medicine(activeSince = at(1, 1, 0)), ScheduleRule.timesOfDay(1, listOf(t(8)))), at(3, 20, 9))
        assertEquals(at(3, 20, 8), status.pendingDueAt)
        assertEquals(6, status.missedDueTimes.size)
        assertEquals(at(3, 14, 8), status.missedDueTimes.first())
    }

    @Test
    fun overduePendingDoseCarriesOverMidnight() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(8), t(23)))
        val status = evaluate(input(med, rule, events = listOf(taken(at(3, 10, 8), at(3, 10, 8)))), at(3, 11, 0, 30))
        assertEquals(at(3, 10, 23), status.pendingDueAt)
        assertEquals(at(3, 11, 8), status.nextDueAt)
    }

    @Test
    fun inactiveMedicineHasNoOccurrences() {
        val status = evaluate(input(medicine(active = false), tid), at(3, 10, 15))
        assertNull(status.pendingDueAt)
        assertNull(status.nextDueAt)
        assertTrue(status.missedDueTimes.isEmpty())
    }

    // --- Matching a logged dose (early window) ----------------------------------------------

    private val afterMorning = listOf(taken(at(3, 10, 8), at(3, 10, 8)))

    @Test
    fun doseOfAnOverdueOccurrenceAnswersIt() {
        val match = ScheduleLogic.matchDose(input(med, tid, events = afterMorning), at(3, 10, 15), NY)
        assertEquals(DoseMatch(at(3, 10, 14), MatchKind.DUE), match)
    }

    @Test
    fun overdueOccurrenceWinsOverTheNextOneInsideTheEarlyWindow() {
        val match = ScheduleLogic.matchDose(input(med, tid, events = afterMorning), at(3, 10, 19), NY)
        assertEquals(at(3, 10, 14), match.dueAt)
        assertEquals(MatchKind.DUE, match.kind)
    }

    @Test
    fun matchingAnOverdueDoseReportsTheOnesItSupersedes() {
        val match = ScheduleLogic.matchDose(input(med, tid, events = afterMorning), at(3, 10, 20, 10), NY)
        assertEquals(DoseMatch(at(3, 10, 20), MatchKind.DUE, listOf(at(3, 10, 14))), match)
    }

    @Test
    fun doseAtTheStartOfTheEarlyWindowSatisfiesTheNextOccurrence() {
        val events = listOf(taken(at(3, 10, 8), at(3, 10, 8)), taken(at(3, 10, 14), at(3, 10, 14)))
        val match = ScheduleLogic.matchDose(input(med, tid, events = events), at(3, 10, 18), NY)
        assertEquals(DoseMatch(at(3, 10, 20), MatchKind.EARLY), match)
    }

    @Test
    fun doseJustBeforeTheEarlyWindowIsAnExtraDose() {
        val events = listOf(taken(at(3, 10, 8), at(3, 10, 8)), taken(at(3, 10, 14), at(3, 10, 14)))
        val match = ScheduleLogic.matchDose(input(med, tid, events = events), at(3, 10, 17, 59), NY)
        assertEquals(DoseMatch(null, MatchKind.EXTRA), match)
    }

    @Test
    fun earlyWindowCanBeOverriddenPerMedicine() {
        val events = listOf(taken(at(3, 10, 8), at(3, 10, 8)), taken(at(3, 10, 14), at(3, 10, 14)))
        val narrow = input(med, tid, events = events, alert = AlertSettings(earlyWindowMinutes = 30))
        assertEquals(MatchKind.EXTRA, ScheduleLogic.matchDose(narrow, at(3, 10, 19, 29), NY).kind)
        assertEquals(MatchKind.EARLY, ScheduleLogic.matchDose(narrow, at(3, 10, 19, 30), NY).kind)
    }

    @Test
    fun earlyDoseKeepsTheSatisfiedOccurrenceFromRingingWithoutMovingTheGrid() {
        val events = listOf(taken(at(3, 10, 14), at(3, 10, 14)), taken(at(3, 10, 20), at(3, 10, 18, 30)))
        val status = evaluate(input(med, tid, events = events), at(3, 10, 19))
        assertNull(status.pendingDueAt)
        assertEquals(at(3, 11, 8), status.nextDueAt)
        // Even once 20:00 has passed, it is not pending nor missed.
        val later = evaluate(input(med, tid, events = events), at(3, 11, 8, 1))
        assertEquals(at(3, 11, 8), later.pendingDueAt)
        assertEquals(emptyList<Long>(), later.missedDueTimes)
    }

    @Test
    fun extraDoseDoesNotChangeTheSchedule() {
        val events = listOf(taken(at(3, 10, 8), at(3, 10, 8)), taken(null, at(3, 10, 10)))
        val status = evaluate(input(med, tid, events = events), at(3, 10, 11))
        assertNull(status.pendingDueAt)
        assertEquals(at(3, 10, 14), status.nextDueAt)
    }

    @Test
    fun earlyWindowCrossesMidnight() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(0, 30)))
        val match = ScheduleLogic.matchDose(input(med, rule, events = listOf(taken(at(3, 10, 0, 30), at(3, 10, 0, 30)))), at(3, 10, 23), NY)
        assertEquals(DoseMatch(at(3, 11, 0, 30), MatchKind.EARLY), match)
    }

    // --- AfterDose --------------------------------------------------------------------------

    private val afterDose = ScheduleRule.afterDose(1, defaultMinutes = 210)

    @Test
    fun afterDoseWithoutAnyDoseHasNoOccurrence() {
        val status = evaluate(input(med, afterDose), at(3, 10, 9))
        assertNull(status.pendingDueAt)
        assertNull(status.nextDueAt)
    }

    @Test
    fun afterDoseNextDueIsTheLatestDosesChoice() {
        val events = listOf(
            taken(null, at(3, 10, 8), nextDueAt = at(3, 10, 11, 30)),
            taken(at(3, 10, 11, 30), at(3, 10, 11, 40), nextDueAt = at(3, 10, 15)),
        )
        assertEquals(at(3, 10, 15), evaluate(input(med, afterDose, events = events), at(3, 10, 12)).nextDueAt)
        val due = evaluate(input(med, afterDose, events = events), at(3, 10, 16))
        assertEquals(at(3, 10, 15), due.pendingDueAt)
        assertNull(due.nextDueAt)
    }

    @Test
    fun afterDoseDoseTakenLateAnswersThePlannedOccurrence() {
        val events = listOf(taken(null, at(3, 10, 8), nextDueAt = at(3, 10, 11, 30)))
        assertEquals(
            DoseMatch(at(3, 10, 11, 30), MatchKind.DUE),
            ScheduleLogic.matchDose(input(med, afterDose, events = events), at(3, 10, 12), NY),
        )
    }

    @Test
    fun afterDoseDoseTakenEarlyCountsFromTheRealTakenTime() {
        val events = listOf(taken(null, at(3, 10, 8), nextDueAt = at(3, 10, 11, 30)))
        val takenAt = at(3, 10, 10, 45)
        val match = ScheduleLogic.matchDose(input(med, afterDose, events = events), takenAt, NY)
        assertEquals(DoseMatch(null, MatchKind.EXTRA), match)
        val next = ScheduleLogic.resolveNextDue(takenAt, NextDose.After(210), takenAt, NY)
        assertEquals(at(3, 10, 14, 15), next)
        val logged = events + taken(match.dueAt, takenAt, nextDueAt = next)
        assertEquals(at(3, 10, 14, 15), evaluate(input(med, afterDose, events = logged), at(3, 10, 11)).nextDueAt)
    }

    @Test
    fun afterDoseDurationIsRealElapsedTimeAcrossDst() {
        // 00:30 EST + 4 h = 05:30 EDT (the clock jumped from 02:00 to 03:00).
        assertEquals(at(3, 8, 5, 30), ScheduleLogic.resolveNextDue(at(3, 8, 0, 30), NextDose.After(240), at(3, 8, 0, 30), NY))
    }

    @Test
    fun afterDoseExplicitTimeLaterTodayIsUsedAsIs() {
        val takenAt = at(3, 10, 8)
        assertEquals(at(3, 10, 12, 15), ScheduleLogic.resolveNextDue(takenAt, NextDose.At(LocalTime.of(12, 15)), takenAt, NY))
    }

    @Test
    fun afterDoseExplicitTimeAlreadyPassedRollsToTomorrow() {
        val takenAt = at(3, 10, 22)
        assertEquals(at(3, 11, 7), ScheduleLogic.resolveNextDue(takenAt, NextDose.At(LocalTime.of(7, 0)), takenAt, NY))
    }

    @Test
    fun afterDoseExplicitTimeIsRelativeToNowWhenTheDoseIsBackdated() {
        assertEquals(
            at(3, 11, 9),
            ScheduleLogic.resolveNextDue(at(3, 10, 8), NextDose.At(LocalTime.of(9, 0)), at(3, 10, 10), NY),
        )
    }

    @Test
    fun skippedAfterDoseOccurrenceLeavesNothingDueUntilTheNextDose() {
        val events = listOf(taken(null, at(3, 10, 8), nextDueAt = at(3, 10, 11, 30)), skipped(at(3, 10, 11, 30)))
        val status = evaluate(input(med, afterDose, events = events), at(3, 10, 12))
        assertNull(status.pendingDueAt)
        assertNull(status.nextDueAt)
    }

    // --- Stop for today ---------------------------------------------------------------------

    @Test
    fun stoppedAfterDoseMedicineStaysStoppedUntilTheNextDoseShowingEffectEnd() {
        val events = listOf(taken(null, at(3, 10, 18), nextDueAt = at(3, 10, 21, 30)))
        val state = MedicineAlertState(stoppedAt = at(3, 10, 19))
        val nextDay = evaluate(input(med, afterDose, events = events, state = state), at(3, 11, 9))
        assertTrue(nextDay.stopped)
        assertNull(nextDay.pendingDueAt)
        assertNull(nextDay.nextDueAt)
        assertEquals(at(3, 10, 21, 30), nextDay.effectEndsAt)
        assertTrue(nextDay.missedDueTimes.isEmpty())

        val logged = events + taken(null, at(3, 11, 9, 30), nextDueAt = at(3, 11, 13))
        val resumed = evaluate(input(med, afterDose, events = logged, state = state), at(3, 11, 10))
        assertFalse(resumed.stopped)
        assertNull(resumed.effectEndsAt)
        assertEquals(at(3, 11, 13), resumed.nextDueAt)
    }

    @Test
    fun stoppedFixedMedicineResumesAtItsFirstOccurrenceOfTheNextDay() {
        val state = MedicineAlertState(stoppedAt = at(3, 10, 15))
        val stopped = evaluate(input(med, tid, events = afterMorning, state = state), at(3, 10, 21))
        assertTrue(stopped.stopped)
        assertNull(stopped.pendingDueAt)
        assertEquals(at(3, 11, 0), stopped.resumesAt)
        assertEquals(at(3, 11, 8), stopped.nextDueAt)

        val nextDay = evaluate(input(med, tid, events = afterMorning, state = state), at(3, 11, 9))
        assertFalse(nextDay.stopped)
        assertEquals(at(3, 11, 8), nextDay.pendingDueAt)
        // The doses skipped by stopping are never reported as missed.
        assertEquals(emptyList<Long>(), nextDay.missedDueTimes)
    }

    @Test
    fun stoppingLateInTheDayResumesAtAMidnightOccurrence() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(0), t(12)))
        val state = MedicineAlertState(stoppedAt = at(3, 10, 23, 59))
        assertEquals(at(3, 11, 0), evaluate(input(med, rule, state = state), at(3, 10, 23, 59)).nextDueAt)
    }

    // --- Course end -------------------------------------------------------------------------

    @Test
    fun courseEndsOnceTheTotalDosesWereTaken() {
        val course = med.copy(totalDoses = 2)
        val one = input(course, tid, events = listOf(taken(at(3, 10, 8), at(3, 10, 8))))
        assertFalse(ScheduleLogic.shouldDeactivate(one, at(3, 10, 9), NY))
        val two = input(course, tid, events = one.events + taken(at(3, 10, 14), at(3, 10, 14)))
        assertTrue(ScheduleLogic.shouldDeactivate(two, at(3, 10, 15), NY))
        val status = evaluate(two, at(3, 10, 21))
        assertTrue(status.courseEnded)
        assertNull(status.pendingDueAt)
        assertNull(status.nextDueAt)
        assertTrue(status.missedDueTimes.isEmpty())
    }

    @Test
    fun courseEndsAfterTheEndDateAndItsUnansweredDosesAreMissed() {
        val course = med.copy(endDate = LocalDate.of(2026, 3, 10))
        val lastDay = evaluate(input(course, tid, events = afterMorning), at(3, 10, 23))
        assertFalse(lastDay.courseEnded)
        assertEquals(at(3, 10, 20), lastDay.pendingDueAt)
        assertNull(lastDay.nextDueAt)

        val after = input(course, tid, events = afterMorning)
        val status = evaluate(after, at(3, 11, 0, 1))
        assertTrue(status.courseEnded)
        assertTrue(ScheduleLogic.shouldDeactivate(after, at(3, 11, 0, 1), NY))
        assertNull(status.pendingDueAt)
        assertEquals(listOf(at(3, 10, 14), at(3, 10, 20)), status.missedDueTimes)
    }

    @Test
    fun inactiveMedicineIsNotDeactivatedAgain() {
        val course = medicine(active = false).copy(totalDoses = 1)
        assertFalse(ScheduleLogic.shouldDeactivate(input(course, tid, events = afterMorning), at(3, 10, 9), NY))
    }

    @Test
    fun reactivatedMedicineDoesNotReportDosesFromWhileItWasOff() {
        val reactivated = medicine(activeSince = at(3, 12, 9))
        val status = evaluate(input(reactivated, tid, events = afterMorning), at(3, 12, 10))
        assertNull(status.pendingDueAt)
        assertTrue(status.missedDueTimes.isEmpty())
        assertEquals(at(3, 12, 14), status.nextDueAt)
    }

    // --- Time-zone change -------------------------------------------------------------------

    @Test
    fun travellingEastDoesNotTurnAnsweredDosesIntoMissedOrRepeatThem() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(8)))
        // Taken at 08:00 New York (14:00 Berlin), then the phone switches to Berlin.
        val events = listOf(taken(at(3, 10, 8), at(3, 10, 8)))
        val status = ScheduleLogic.evaluate(input(med, rule, events = events), at(3, 10, 20, zone = BERLIN), BERLIN)
        assertNull(status.pendingDueAt)
        assertTrue(status.missedDueTimes.isEmpty())
        assertEquals(at(3, 11, 8, zone = BERLIN), status.nextDueAt)
    }

    @Test
    fun travellingWestFollowsTheNewLocalTimes() {
        val rule = ScheduleRule.timesOfDay(1, listOf(t(8)))
        // Taken at 08:00 Berlin (02:00 New York), then the phone switches to New York.
        val events = listOf(taken(at(3, 10, 8, zone = BERLIN), at(3, 10, 8, zone = BERLIN)))
        val status = ScheduleLogic.evaluate(input(med, rule, events = events), at(3, 10, 3), NY)
        assertNull(status.pendingDueAt)
        assertEquals(at(3, 10, 8), status.nextDueAt)
    }

    // --- Home list --------------------------------------------------------------------------

    @Test
    fun upcomingListsOverdueFirstThenTheNext24Hours() {
        val a = input(medicine(1), tid, events = afterMorning)
        val b = input(
            medicine(2),
            ScheduleRule.timesOfDay(2, listOf(t(9), t(21))),
            events = listOf(taken(at(3, 10, 9), at(3, 10, 9), medicineId = 2)),
        )
        val list = ScheduleLogic.upcoming(listOf(a, b), at(3, 10, 15), NY)
        assertEquals(
            listOf(
                UpcomingDose(1, at(3, 10, 14), overdue = true),
                UpcomingDose(1, at(3, 10, 20), overdue = false),
                UpcomingDose(2, at(3, 10, 21), overdue = false),
                UpcomingDose(1, at(3, 11, 8), overdue = false),
                UpcomingDose(2, at(3, 11, 9), overdue = false),
                UpcomingDose(1, at(3, 11, 14), overdue = false),
            ),
            list,
        )
    }

    @Test
    fun upcomingAddsEachMedicinesNextDoseWhenFurtherThan24Hours() {
        val weekly = input(
            medicine(2).copy(startDate = LocalDate.of(2026, 3, 1)),
            ScheduleRule.timesOfDay(2, listOf(t(9)), DayFilter.everyNDays(7)),
            events = listOf(taken(at(3, 8, 9), at(3, 8, 9), medicineId = 2)),
        )
        val list = ScheduleLogic.upcoming(listOf(input(medicine(1), tid, events = afterMorning), weekly), at(3, 10, 9), NY)
        assertEquals(UpcomingDose(2, at(3, 15, 9), overdue = false), list.last())
        assertEquals(1, list.count { it.medicineId == 2L })
    }

    @Test
    fun upcomingShowsTheSnoozeOfAnOverdueDose() {
        val state = MedicineAlertState(snoozedDueAt = at(3, 10, 14), snoozedUntil = at(3, 10, 14, 15))
        val list = ScheduleLogic.upcoming(listOf(input(med, tid, events = afterMorning, state = state)), at(3, 10, 14, 5), NY)
        assertEquals(UpcomingDose(1, at(3, 10, 14), overdue = true, snoozedUntil = at(3, 10, 14, 15)), list.first())
    }

    @Test
    fun upcomingSkipsInactiveAndStoppedAfterDoseMedicines() {
        val stopped = input(
            medicine(2),
            ScheduleRule.afterDose(2, 210),
            events = listOf(taken(null, at(3, 10, 8), medicineId = 2, nextDueAt = at(3, 10, 11, 30))),
            state = MedicineAlertState(stoppedAt = at(3, 10, 9)),
        )
        val off = input(medicine(3, active = false), ScheduleRule.timesOfDay(3, listOf(t(12))))
        assertEquals(emptyList<UpcomingDose>(), ScheduleLogic.upcoming(listOf(stopped, off), at(3, 10, 10), NY))
    }

    @Test
    fun upcomingIncludesAfterDoseNextDose() {
        val events = listOf(taken(null, at(3, 10, 8), nextDueAt = at(3, 10, 11, 30)))
        assertEquals(
            listOf(UpcomingDose(1, at(3, 10, 11, 30), overdue = false)),
            ScheduleLogic.upcoming(listOf(input(med, ScheduleRule.afterDose(1, 210), events = events)), at(3, 10, 9), NY),
        )
    }
}
