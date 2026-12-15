package com.rangelreale.multimed.reminder

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.AppDatabase
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.ScheduleRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** M4 controller paths: stop for today / resume per rule kind, edit next reminder, take via the picker. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StopAndNextReminderTest {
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

    private suspend fun add(name: String, vararg rules: ScheduleRule): Long {
        now = at(3, 10, 0)
        return controller.saveMedicine(Medicine(name = name, activeSince = 0), rules.toList())
    }

    /** An AfterDose medicine (default 3h30) with a dose taken at 08:00: next due 11:30. */
    private suspend fun afterDose(name: String = "Pain relief"): Long {
        val id = add(name, ScheduleRule.afterDose(0, 210))
        now = at(3, 10, 8)
        controller.takeDose(id, now)
        return id
    }

    private suspend fun status(id: Long): MedicineStatus {
        val m = db.medicineDao().getWithRules(id)!!
        val input = MedicineInput(m.medicine, m.rules, db.doseEventDao().forMedicine(id), settings.currentAlertStates()[id] ?: MedicineAlertState())
        return ScheduleLogic.evaluate(input, now, NY)
    }

    private suspend fun events(id: Long): List<DoseEvent> = db.doseEventDao().forMedicine(id)

    private suspend fun recent(id: Long): List<Int> = settings.recentIntervals.first()[id].orEmpty()

    @Test
    fun fixedMedicineStoppedForTodayResumesTomorrowWithoutMissedDoses() = runBlocking {
        val id = add("Fixed", threeTimesADay(0))
        now = at(3, 10, 9)
        controller.stopForToday(id)
        val stopped = status(id)
        assertTrue(stopped.stopped)
        assertNull(stopped.pendingDueAt)
        assertEquals(at(3, 11, 0), stopped.resumesAt)
        // Today's remaining doses do not ring: next alarm tomorrow 08:00.
        assertEquals(at(3, 11, 8), alerts.alarmAt)

        // Logging a dose keeps a fixed medicine stopped for the day.
        now = at(3, 10, 13)
        controller.takeDose(id, now)
        assertNotNull(settings.currentAlertStates()[id]?.stoppedAt)
        assertEquals(at(3, 11, 8), alerts.alarmAt)

        now = at(3, 11, 9)
        controller.refresh()
        assertFalse(status(id).stopped)
        assertEquals(at(3, 11, 8), status(id).pendingDueAt)
        assertTrue(events(id).none { it.status == DoseStatus.MISSED })
    }

    @Test
    fun resumingAFixedMedicineRecordsTheHiddenDosesAsSkipped() = runBlocking {
        val id = add("Fixed", threeTimesADay(0))
        now = at(3, 10, 9)
        controller.stopForToday(id)
        now = at(3, 10, 15)
        controller.resume(id)
        assertNull(settings.currentAlertStates()[id]?.stoppedAt)
        assertEquals(
            listOf(DoseStatus.SKIPPED to at(3, 10, 8), DoseStatus.SKIPPED to at(3, 10, 14)),
            events(id).sortedBy { it.dueAt }.map { it.status to it.dueAt },
        )
        assertNull(status(id).pendingDueAt)
        assertEquals(at(3, 10, 20), alerts.alarmAt)
    }

    @Test
    fun afterDoseStaysStoppedUntilTheNextDoseIsLogged() = runBlocking {
        val id = afterDose()
        now = at(3, 10, 9)
        controller.stopForToday(id)
        assertNull(alerts.alarmAt)

        // Past its planned time it still does not ring; Home shows when the effect ended.
        now = at(3, 10, 23)
        controller.refresh()
        val stopped = status(id)
        assertTrue(stopped.stopped)
        assertNull(stopped.pendingDueAt)
        assertEquals(at(3, 10, 11, 30), stopped.effectEndsAt)
        assertNull(alerts.alarmAt)

        // Next day: still stopped. Logging a dose clears the stop and starts a new session.
        now = at(3, 11, 9)
        controller.takeDose(id, now, NextDose.After(240))
        assertNull(settings.currentAlertStates()[id]?.stoppedAt)
        val latest = events(id).first()
        assertTrue(latest.startsSession)
        assertNull(latest.dueAt)
        assertFalse(status(id).stopped)
        assertEquals(at(3, 11, 13), alerts.alarmAt)
    }

    @Test
    fun resumingAnAfterDoseMedicineMakesItsPlannedDoseDueAgain() = runBlocking {
        val id = afterDose()
        now = at(3, 10, 9)
        controller.stopForToday(id)
        now = at(3, 10, 12)
        controller.resume(id)
        assertEquals(at(3, 10, 11, 30), status(id).pendingDueAt)
        assertTrue(events(id).none { it.status == DoseStatus.SKIPPED })
        // Overdue: the alarm is set in the past, so it rings at once.
        assertEquals(at(3, 10, 11, 30), alerts.alarmAt)
    }

    @Test
    fun takeAndStopForTodayLogsTheDoseAndKeepsItsEffectEndWithoutRinging() = runBlocking {
        val id = afterDose()
        now = at(3, 10, 11, 30)
        controller.onAlarmFired()
        val dismissed = alerts.dismissals

        // Taken now (the same millisecond as the stop): the stop still holds.
        controller.takeDose(id, now, NextDose.After(240), stopForToday = true)
        assertEquals(dismissed + 1, alerts.dismissals)
        assertNull(alerts.alarmAt)
        val latest = events(id).first()
        assertEquals(DoseStatus.TAKEN, latest.status)
        assertEquals(at(3, 10, 15, 30), latest.nextDueAt)

        // Past the effect's end it still does not ring; Home shows when it ended.
        now = at(3, 10, 20)
        controller.refresh()
        val stopped = status(id)
        assertTrue(stopped.stopped)
        assertNull(stopped.pendingDueAt)
        assertEquals(at(3, 10, 15, 30), stopped.effectEndsAt)
        assertNull(alerts.alarmAt)

        // The next day's dose clears the stop as usual.
        now = at(3, 11, 9)
        controller.takeDose(id, now)
        assertNull(settings.currentAlertStates()[id]?.stoppedAt)
        assertEquals(at(3, 11, 12, 30), alerts.alarmAt)
    }

    @Test
    fun stopForTodayStopsTheRingingAlarmForThatMedicineOnly() = runBlocking {
        val a = add("A", ScheduleRule.timesOfDay(0, listOf(t(8))))
        val b = add("B", ScheduleRule.timesOfDay(0, listOf(t(8, 2))))
        now = at(3, 10, 8)
        controller.onAlarmFired()
        assertEquals(2, alerts.rings.single().doses.size)
        val dismissed = alerts.dismissals

        controller.stopForToday(a)
        assertEquals(listOf(b), alerts.updated!!.doses.map { it.medicineId })
        assertEquals(dismissed, alerts.dismissals)

        controller.stopForToday(b)
        assertEquals(dismissed + 1, alerts.dismissals)
        assertEquals(at(3, 11, 8), alerts.alarmAt)
    }

    @Test
    fun editNextReminderMovesThePlannedDoseAndReschedules() = runBlocking {
        val id = afterDose()
        assertEquals(at(3, 10, 11, 30), alerts.alarmAt)

        now = at(3, 10, 9)
        assertEquals(at(3, 10, 10), controller.editNextReminder(id, NextDose.After(120)))
        assertEquals(at(3, 10, 10), alerts.alarmAt)
        val edited = events(id).single()
        assertEquals(at(3, 10, 10), edited.nextDueAt)
        assertEquals(120, edited.intervalMinutes)
        assertEquals(listOf(120), recent(id))

        // A clock time earlier than now is tomorrow (crossing midnight); no interval is stored.
        now = at(3, 10, 9, 30)
        controller.editNextReminder(id, NextDose.At(t(0, 15)))
        assertEquals(at(3, 11, 0, 15), events(id).single().nextDueAt)
        assertNull(events(id).single().intervalMinutes)
        assertEquals(at(3, 11, 0, 15), alerts.alarmAt)
        assertEquals(listOf(120), recent(id))
    }

    @Test
    fun editNextReminderClearsStopAndSnooze() = runBlocking {
        val id = afterDose()
        now = at(3, 10, 11, 30)
        controller.onAlarmFired()
        controller.snooze(id, 15)
        controller.stopForToday(id)
        now = at(3, 10, 12)
        controller.editNextReminder(id, NextDose.After(300))
        val state = settings.currentAlertStates()[id]
        assertNull(state?.stoppedAt)
        assertNull(state?.snoozedUntil)
        assertEquals(at(3, 10, 13), alerts.alarmAt)
    }

    @Test
    fun editNextReminderNeedsALoggedDose() = runBlocking {
        val id = add("New", ScheduleRule.afterDose(0, 60))
        assertNull(controller.editNextReminder(id, NextDose.After(90)))
        val fixed = add("Fixed", threeTimesADay(0))
        assertNull(controller.editNextReminder(fixed, NextDose.After(90)))
    }

    @Test
    fun takingViaThePickerRecordsTheChosenIntervalAndRemembersIt() = runBlocking {
        val id = add("Pain relief", ScheduleRule.afterDose(0, 210))
        now = at(3, 10, 8)
        controller.takeDose(id, at(3, 10, 7, 45), NextDose.After(180))
        val first = events(id).single()
        assertEquals(at(3, 10, 7, 45), first.takenAt)
        assertEquals(180, first.intervalMinutes)
        assertEquals(at(3, 10, 10, 45), first.nextDueAt)
        assertEquals(listOf(180), recent(id))

        now = at(3, 10, 10, 45)
        controller.takeDose(id, now, NextDose.After(240))
        assertEquals(listOf(240, 180), recent(id))
        // A clock time is not a duration: not remembered.
        now = at(3, 10, 14, 45)
        controller.takeDose(id, now, NextDose.At(t(18)))
        assertEquals(listOf(240, 180), recent(id))
        // The default interval (no choice made) is not remembered either.
        now = at(3, 10, 18)
        controller.takeDose(id, now)
        assertEquals(listOf(240, 180), recent(id))

        // Deleting the medicine forgets them.
        controller.deleteMedicine(id)
        assertEquals(emptyList<Int>(), recent(id))
    }

    @Test
    fun afterDoseAlarmStaysDueUntilADoseIsLogged() = runBlocking {
        val id = afterDose()
        now = at(3, 10, 11, 30)
        controller.onAlarmFired()
        assertEquals(id, alerts.rings.single().doses.single().medicineId)
        // The alarm screen's Take only silences the sound and opens the picker: nothing is
        // logged, so the dose stays pending and the alarm repeats.
        assertEquals(at(3, 10, 11, 35), alerts.alarmAt)
        now = at(3, 10, 11, 35)
        controller.onAlarmFired()
        assertEquals(2, alerts.rings.size)

        // Logged through the picker: answers the due dose, the alarm stops and moves on.
        val dismissed = alerts.dismissals
        now = at(3, 10, 11, 36)
        val result = controller.takeDose(id, at(3, 10, 11, 30), NextDose.After(195))!!
        assertEquals(MatchKind.DUE, result.kind)
        assertEquals(at(3, 10, 11, 30), result.dueAt)
        assertEquals(at(3, 10, 14, 45), result.nextDueAt)
        assertEquals(dismissed + 1, alerts.dismissals)
        assertEquals(at(3, 10, 14, 45), alerts.alarmAt)
    }
}
