package com.rangelreale.multimed.reminder

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.AppDatabase
import com.rangelreale.multimed.data.DayFilter
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.ScheduleRule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek

/** *Follow the time I take it*: the fixed rules move by one offset derived from the last taken dose. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FollowDoseTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val settings = context.appContainer.settings
    private var now = at(3, 10, 0)
    private val alerts = FakeAlerts()
    private val controller = ReminderController(
        db.medicineDao(),
        db.scheduleRuleDao(),
        db.doseEventDao(),
        db.backupDao(),
        settings,
        alerts,
        clock = { now },
        zone = { NY },
    )

    @Before
    fun clearSettings() = runBlocking { settings.clear() }

    @After
    fun close() = runBlocking {
        settings.clear()
        db.close()
    }

    private val daily8 = ScheduleRule.timesOfDay(0, listOf(t(8)))

    private suspend fun add(vararg rules: ScheduleRule, since: Long = at(3, 10, 0), follows: Boolean = true): Long {
        now = since
        return controller.saveMedicine(Medicine(name = "A", activeSince = 0, followsDose = follows), rules.toList())
    }

    private suspend fun take(id: Long, at: Long): TakeResult? {
        now = at
        return controller.takeDose(id, at)
    }

    private suspend fun events(id: Long): List<DoseEvent> = db.doseEventDao().forMedicine(id)

    private suspend fun input(id: Long): MedicineInput {
        val m = db.medicineDao().getWithRules(id)!!
        return MedicineInput(m.medicine, m.rules, events(id), settings.currentAlertStates()[id] ?: MedicineAlertState())
    }

    private suspend fun status(id: Long): MedicineStatus = ScheduleLogic.evaluate(input(id), now, NY)

    @Test
    fun aDoseTakenTwoHoursLateRingsTwoHoursLaterTheNextDay() = runBlocking {
        val id = add(daily8)
        val result = take(id, at(3, 10, 10))!!
        assertEquals(MatchKind.DUE, result.kind)
        assertEquals(at(3, 10, 8), result.dueAt)
        assertEquals(0, events(id).single().shiftMinutes)

        assertEquals(at(3, 11, 10), status(id).nextDueAt)
        assertEquals(at(3, 11, 10), alerts.alarmAt)
        // Nothing is due at the usual time the next morning.
        now = at(3, 11, 9)
        assertNull(status(id).pendingDueAt)
    }

    @Test
    fun aFewMinutesLateDoesNotMoveIt() = runBlocking {
        val id = add(daily8)
        take(id, at(3, 10, 8, 20))
        assertEquals(at(3, 11, 8), status(id).nextDueAt)
    }

    @Test
    fun theSpecExampleShiftsKeepsAndComesBack() = runBlocking {
        val id = add(daily8)
        // 08:10: within the tolerance, tomorrow stays 08:00.
        take(id, at(3, 10, 8, 10))
        assertEquals(at(3, 11, 8), status(id).nextDueAt)
        // 10:00: tomorrow 10:00.
        take(id, at(3, 11, 10))
        assertEquals(at(3, 12, 10), status(id).nextDueAt)
        // 10:20 the day after keeps 10:00.
        take(id, at(3, 12, 10, 20))
        assertEquals(120, events(id).first().shiftMinutes)
        assertEquals(at(3, 13, 10), status(id).nextDueAt)
        // 08:15 that day answers 10:00 early, near the usual time: back to 08:00.
        val back = take(id, at(3, 13, 8, 15))!!
        assertEquals(MatchKind.EARLY, back.kind)
        assertEquals(at(3, 13, 10), back.dueAt)
        assertEquals(at(3, 14, 8), status(id).nextDueAt)
        assertEquals(at(3, 14, 8), alerts.alarmAt)
    }

    @Test
    fun aPostponedDoseTakenWhenItRingsMovesTheNextDays() = runBlocking {
        val id = add(daily8, since = at(3, 10, 6))
        controller.postponeUntil(id, at(3, 10, 8), at(3, 10, 10))
        // Only this dose moved: tomorrow is still 08:00 until it is taken.
        assertEquals(at(3, 10, 10), alerts.alarmAt)
        take(id, at(3, 10, 10))
        assertEquals(at(3, 11, 10), status(id).nextDueAt)
    }

    @Test
    fun withoutTheSwitchNothingMoves() = runBlocking {
        val id = add(daily8, follows = false)
        take(id, at(3, 10, 10))
        assertNull(events(id).single().shiftMinutes)
        assertEquals(at(3, 11, 8), status(id).nextDueAt)
    }

    @Test
    fun aDoseCloserToTheNextDueTimeAnswersItBeyondTheEarlyWindow() = runBlocking {
        val id = add(daily8)
        take(id, at(3, 10, 8))
        // 03:00 is 5 h before 08:00 (beyond the 2 h window) and 19 h after yesterday's.
        val result = take(id, at(3, 11, 3))!!
        assertEquals(MatchKind.EARLY, result.kind)
        assertEquals(at(3, 11, 8), result.dueAt)
        assertEquals(at(3, 12, 3), status(id).nextDueAt)
    }

    @Test
    fun aDoseCloserToTheAnsweredOneStaysExtra() = runBlocking {
        val id = add(daily8)
        take(id, at(3, 10, 8))
        val result = take(id, at(3, 10, 12))!!
        assertEquals(MatchKind.EXTRA, result.kind)
        assertNull(result.dueAt)
        assertEquals(at(3, 11, 8), status(id).nextDueAt)
    }

    @Test
    fun severalTimesADayAllMoveAndHomeShowsTheUsualTime() = runBlocking {
        val id = add(ScheduleRule.timesOfDay(0, listOf(t(8), t(20))))
        take(id, at(3, 10, 10))
        assertEquals(at(3, 10, 22), status(id).nextDueAt)

        val upcoming = ScheduleLogic.upcoming(listOf(input(id)), now, NY)
        assertEquals(listOf(at(3, 10, 22), at(3, 11, 10)), upcoming.map { it.dueAt })
        assertEquals(listOf(at(3, 10, 20), at(3, 11, 8)), upcoming.map { it.usualAt })
        assertEquals(at(3, 10, 20), ScheduleLogic.usualTime(input(id), at(3, 10, 22), NY))
    }

    @Test
    fun anIntervalWindowMovesWithItsTimes() = runBlocking {
        // Every 4 h from 08:00 within 08:00-20:00: 08, 12, 16, 20.
        val id = add(ScheduleRule.interval(0, 240, t(8), t(8), t(20)))
        take(id, at(3, 10, 9))
        val upcoming = ScheduleLogic.upcoming(listOf(input(id)), now, NY)
        assertEquals(listOf(at(3, 10, 13), at(3, 10, 17), at(3, 10, 21), at(3, 11, 9)), upcoming.map { it.dueAt })
    }

    @Test
    fun anOffsetCrossingMidnightKeepsTheUsualDay() = runBlocking {
        // Mondays at 22:00; 2026-03-09 is a Monday.
        val id = add(ScheduleRule.timesOfDay(0, listOf(t(22)), DayFilter.weekdays(DayOfWeek.MONDAY)), since = at(3, 9, 12))
        val result = take(id, at(3, 10, 1))!!
        assertEquals(at(3, 9, 22), result.dueAt)
        // Next Monday's 22:00 + 3 h: Tuesday 01:00.
        assertEquals(at(3, 17, 1), status(id).nextDueAt)
        now = at(3, 16, 23)
        assertNull(status(id).pendingDueAt)
    }

    @Test
    fun theWallClockHoldsAcrossDst() = runBlocking {
        // New York moves to daylight time on 2026-03-08.
        val id = add(daily8, since = at(3, 6, 12))
        take(id, at(3, 7, 10))
        assertEquals(at(3, 8, 10), status(id).nextDueAt)
        assertEquals(23 * HOUR, at(3, 8, 10) - at(3, 7, 10))
    }

    @Test
    fun missedAndSkippedDosesKeepTheOffset() = runBlocking {
        val id = add(daily8)
        take(id, at(3, 10, 10))
        // 03-11 10:00 is superseded by 03-12 10:00.
        now = at(3, 12, 11)
        controller.refresh()
        val missed = events(id).single { it.status == DoseStatus.MISSED }
        assertEquals(at(3, 11, 10) to 120, missed.dueAt to missed.shiftMinutes)
        assertEquals(at(3, 12, 10), status(id).pendingDueAt)
        controller.skipDose(id, at(3, 12, 10))
        assertEquals(120, events(id).single { it.status == DoseStatus.SKIPPED }.shiftMinutes)
        assertEquals(at(3, 13, 10), status(id).nextDueAt)
    }

    @Test
    fun undoingTheShiftingDoseMovesTheScheduleBack() = runBlocking {
        val id = add(daily8)
        take(id, at(3, 10, 10))
        val event = events(id).single()

        controller.deleteDose(event.id)
        assertEquals(at(3, 10, 8), status(id).pendingDueAt)
        assertEquals(at(3, 11, 8), status(id).nextDueAt)

        controller.restoreDose(event)
        assertNull(status(id).pendingDueAt)
        assertEquals(at(3, 11, 10), status(id).nextDueAt)
    }

    @Test
    fun editingTheTakenTimeMovesTheScheduleThroughTheSameRule() = runBlocking {
        val id = add(daily8)
        take(id, at(3, 10, 10))
        now = at(3, 10, 12)
        controller.editTakenTime(events(id).single().id, at(3, 10, 8, 5))
        assertEquals(at(3, 11, 8), status(id).nextDueAt)
        controller.editTakenTime(events(id).single().id, at(3, 10, 11))
        assertEquals(at(3, 11, 11), status(id).nextDueAt)
    }

    @Test
    fun aPastDoseAnswersTheDueTimeOfItsOffset() = runBlocking {
        val id = add(daily8)
        take(id, at(3, 10, 10))
        now = at(3, 12, 12)
        controller.refresh()
        // Forgotten on 03-11 at 10:05: it answered 10:00 (usual 08:00), now missed.
        assertEquals(at(3, 11, 10), ScheduleLogic.suggestDueAt(input(id), at(3, 11, 10, 5), NY))
        controller.addPastDose(id, at(3, 11, 10, 5), at(3, 11, 10))
        val past = events(id).single { it.dueAt == at(3, 11, 10) }
        assertEquals(DoseStatus.TAKEN to 120, past.status to past.shiftMinutes)
    }

    @Test
    fun turningTheSwitchOnKeepsTheUsualTimesAndTheOverdueDoseUntilADoseIsTaken() = runBlocking {
        val id = add(daily8, follows = false)
        take(id, at(3, 10, 10))
        now = at(3, 11, 8, 30)
        controller.saveMedicine(db.medicineDao().get(id)!!.copy(followsDose = true), listOf(daily8))
        assertEquals(0, status(id).shiftMinutes)
        assertEquals(at(3, 11, 8), status(id).pendingDueAt)
        take(id, at(3, 11, 9))
        assertEquals(at(3, 12, 9), status(id).nextDueAt)
    }

    @Test
    fun turningTheSwitchOffBringsBackTheUsualTimesFromNow() = runBlocking {
        val id = add(daily8)
        take(id, at(3, 10, 10))
        now = at(3, 11, 9)
        controller.saveMedicine(db.medicineDao().get(id)!!.copy(followsDose = false), listOf(daily8))
        // 08:00 today passed before the change: it does not show as overdue.
        assertNull(status(id).pendingDueAt)
        assertNull(status(id).shiftMinutes)
        assertEquals(at(3, 12, 8), status(id).nextDueAt)
    }
}
