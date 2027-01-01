package com.rangelreale.multimed.reminder

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.AppDatabase
import com.rangelreale.multimed.data.DoseAmount
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.DoseUnit
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.data.taken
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
import java.time.LocalTime

/** History corrections through the controller: edits, status changes, delete + undo, past doses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HistoryControllerTest {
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
    private val repeat = GlobalSettings.DEFAULT_REPEAT_MINUTES * MIN

    @Before
    fun clearSettings() = runBlocking { settings.clear() }

    @After
    fun close() = runBlocking {
        settings.clear()
        db.close()
    }

    private suspend fun add(vararg rules: ScheduleRule, since: Long = at(3, 10, 0), medicine: Medicine = Medicine(name = "A", activeSince = 0)): Long {
        now = since
        return controller.saveMedicine(medicine, rules.toList())
    }

    private suspend fun events(id: Long): List<DoseEvent> = db.doseEventDao().forMedicine(id)

    private suspend fun history(id: Long): List<Pair<DoseStatus, Long?>> =
        events(id).sortedBy { it.dueAt ?: it.takenAt }.map { it.status to it.dueAt }

    private suspend fun status(id: Long): MedicineStatus {
        val m = db.medicineDao().getWithRules(id)!!
        val input = MedicineInput(m.medicine, m.rules, events(id), settings.currentAlertStates()[id] ?: com.rangelreale.multimed.data.MedicineAlertState())
        return ScheduleLogic.evaluate(input, now, NY)
    }

    private suspend fun takenEvent(id: Long, dueAt: Long?): DoseEvent =
        events(id).single { it.status == DoseStatus.TAKEN && it.dueAt == dueAt }

    @Test
    fun editingTheTakenTimeKeepsTheDoseItAnswered() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 14, 5)
        controller.takeDose(id, now)
        val event = takenEvent(id, at(3, 10, 14))

        assertTrue(controller.editTakenTime(event.id, at(3, 10, 13, 50)))
        assertEquals(at(3, 10, 13, 50), db.doseEventDao().get(event.id)!!.takenAt)
        assertEquals(at(3, 10, 14), db.doseEventDao().get(event.id)!!.dueAt)
        assertEquals(at(3, 10, 20), alerts.alarmAt)
        // Never in the future.
        assertFalse(controller.editTakenTime(event.id, now + MIN))
        assertEquals(at(3, 10, 13, 50), db.doseEventDao().get(event.id)!!.takenAt)
    }

    @Test
    fun editingAnAfterDoseTimeMovesADurationButNotAClockTime() = runBlocking {
        val id = add(ScheduleRule.afterDose(0, 240))
        now = at(3, 10, 9)
        controller.takeDose(id, at(3, 10, 8))
        val event = events(id).single()
        assertEquals(at(3, 10, 12), alerts.alarmAt)

        controller.editTakenTime(event.id, at(3, 10, 8, 30))
        assertEquals(at(3, 10, 12, 30), db.doseEventDao().get(event.id)!!.nextDueAt)
        assertEquals(at(3, 10, 12, 30), alerts.alarmAt)

        controller.editNextReminder(id, NextDose.At(LocalTime.of(15, 0)))
        controller.editTakenTime(event.id, at(3, 10, 7))
        assertEquals(at(3, 10, 15), db.doseEventDao().get(event.id)!!.nextDueAt)
        assertEquals(at(3, 10, 15), alerts.alarmAt)
    }

    @Test
    fun aMissedDoseBecomesTakenAndBack() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 14, 30)
        controller.refresh()
        val missed = events(id).single { it.status == DoseStatus.MISSED }
        assertEquals(at(3, 10, 8), missed.dueAt)

        assertTrue(controller.changeStatus(missed.id, DoseStatus.TAKEN, at(3, 10, 8, 10)))
        val taken = db.doseEventDao().get(missed.id)!!
        assertEquals(DoseStatus.TAKEN, taken.status)
        assertEquals(at(3, 10, 8, 10), taken.takenAt)
        // The 14:00 dose stays pending, as before.
        assertEquals(at(3, 10, 14), status(id).pendingDueAt)

        assertTrue(controller.changeStatus(missed.id, DoseStatus.MISSED))
        assertEquals(DoseStatus.MISSED to null, db.doseEventDao().get(missed.id)!!.let { it.status to it.takenAt })
        // Taken needs a time, and not a future one.
        assertFalse(controller.changeStatus(missed.id, DoseStatus.TAKEN))
        assertFalse(controller.changeStatus(missed.id, DoseStatus.TAKEN, now + MIN))
    }

    @Test
    fun takenBecomesSkippedAndSkippedBecomesTaken() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 14, 5)
        controller.takeDose(id, now)
        val event = takenEvent(id, at(3, 10, 14))

        assertTrue(controller.changeStatus(event.id, DoseStatus.SKIPPED))
        assertEquals(DoseStatus.SKIPPED, db.doseEventDao().get(event.id)!!.status)
        assertNull(db.doseEventDao().get(event.id)!!.takenAt)
        // Still answered: nothing pending, the alarm waits for 20:00.
        assertNull(status(id).pendingDueAt)
        assertEquals(at(3, 10, 20), alerts.alarmAt)

        assertTrue(controller.changeStatus(event.id, DoseStatus.TAKEN, at(3, 10, 14, 2)))
        assertEquals(at(3, 10, 14, 2), db.doseEventDao().get(event.id)!!.takenAt)
    }

    @Test
    fun anExtraDoseCannotBeSkippedOrMissed() = runBlocking {
        val id = add(threeTimesADay(0), since = at(3, 10, 9))
        now = at(3, 10, 10)
        controller.takeDose(id, now)
        val extra = takenEvent(id, null)
        assertFalse(controller.changeStatus(extra.id, DoseStatus.SKIPPED))
        assertFalse(controller.changeStatus(extra.id, DoseStatus.MISSED))
        assertEquals(DoseStatus.TAKEN, db.doseEventDao().get(extra.id)!!.status)
    }

    @Test
    fun aFutureDoseTakenEarlyCanBeSkippedButNotMissed() = runBlocking {
        val id = add(threeTimesADay(0), since = at(3, 10, 9))
        now = at(3, 10, 13)
        controller.takeDose(id, now)
        val early = takenEvent(id, at(3, 10, 14))
        assertFalse(controller.changeStatus(early.id, DoseStatus.MISSED))
        assertTrue(controller.changeStatus(early.id, DoseStatus.SKIPPED))
    }

    @Test
    fun deletingTheLatestTakeMakesItDueAgainWithoutRingingAtOnce() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 14, 5)
        controller.takeDose(id, now)
        val event = takenEvent(id, at(3, 10, 14))
        assertEquals(at(3, 10, 20), alerts.alarmAt)

        now = at(3, 10, 15)
        val deleted = controller.deleteDose(event.id)
        assertNotNull(deleted)
        assertEquals(at(3, 10, 14), status(id).pendingDueAt)
        // It counts as rung now: it reminds after the repeat interval, not at once.
        assertTrue(alerts.rings.isEmpty())
        assertEquals(now + repeat, alerts.alarmAt)

        controller.restoreDose(deleted!!)
        assertEquals(event, db.doseEventDao().get(event.id))
        assertNull(status(id).pendingDueAt)
        assertEquals(at(3, 10, 20), alerts.alarmAt)
    }

    @Test
    fun deletingASupersededTakeRecordsItMissedAndUndoPutsItBack() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 8, 5)
        controller.takeDose(id, now)
        val event = takenEvent(id, at(3, 10, 8))

        // 14:00 is due now: deleting the 08:00 take leaves 08:00 missed, 14:00 still pending.
        now = at(3, 10, 14, 30)
        controller.deleteDose(event.id)
        assertEquals(listOf(DoseStatus.MISSED to at(3, 10, 8)), history(id))
        assertEquals(at(3, 10, 14), status(id).pendingDueAt)

        controller.restoreDose(event)
        assertEquals(listOf(DoseStatus.TAKEN to at(3, 10, 8)), history(id))
        assertEquals(at(3, 10, 14), status(id).pendingDueAt)
    }

    @Test
    fun deletingAnOlderEntryChangesNothingPending() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 8, 5)
        controller.takeDose(id, now)
        now = at(3, 10, 14, 5)
        controller.takeDose(id, now)
        val alarm = alerts.alarmAt

        controller.deleteDose(takenEvent(id, at(3, 10, 8)).id)
        assertEquals(listOf(DoseStatus.TAKEN to at(3, 10, 14)), history(id))
        assertNull(status(id).pendingDueAt)
        assertEquals(alarm, alerts.alarmAt)
    }

    @Test
    fun deletingAnOldAfterDoseTakeDoesNotRevivePastTheCutoff() = runBlocking {
        val id = add(ScheduleRule.afterDose(0, 240), since = at(3, 1, 0))
        now = at(3, 1, 9)
        controller.takeDose(id, at(3, 1, 8))
        now = at(3, 1, 12, 5)
        controller.takeDose(id, now)
        val last = events(id).maxBy { it.takenAt!! }

        // Ten days later the plan of the first dose (12:00 on Mar 1) is long past the cutoff.
        now = at(3, 11, 9)
        controller.deleteDose(last.id)
        assertNull(status(id).pendingDueAt)
        assertNull(alerts.alarmAt)
        assertTrue(alerts.rings.isEmpty())
    }

    @Test
    fun deletingTheLastAfterDoseTakeBringsBackThePreviousPlan() = runBlocking {
        val id = add(ScheduleRule.afterDose(0, 240))
        now = at(3, 10, 8)
        controller.takeDose(id, now)
        now = at(3, 10, 11)
        // Early: an extra dose, the next one counts from it.
        controller.takeDose(id, now)
        assertEquals(at(3, 10, 15), alerts.alarmAt)

        controller.deleteDose(events(id).maxBy { it.takenAt!! }.id)
        assertNull(status(id).pendingDueAt)
        assertEquals(at(3, 10, 12), alerts.alarmAt)
    }

    @Test
    fun deletingADoseOfACompletedCourseReactivatesItAndUndoEndsItAgain() = runBlocking {
        val id = add(threeTimesADay(0), medicine = Medicine(name = "A", activeSince = 0, totalDoses = 2))
        now = at(3, 10, 8, 5)
        controller.takeDose(id, now)
        now = at(3, 10, 14, 5)
        assertTrue(controller.takeDose(id, now)!!.courseEnded)
        assertFalse(db.medicineDao().get(id)!!.active)
        assertNull(alerts.alarmAt)

        now = at(3, 10, 15)
        val deleted = controller.deleteDose(takenEvent(id, at(3, 10, 14)).id)!!
        val medicine = db.medicineDao().get(id)!!
        assertTrue(medicine.active)
        // Active again from now: 14:00 is not due again, the next dose is 20:00.
        assertEquals(now, medicine.activeSince)
        assertNull(status(id).pendingDueAt)
        assertEquals(at(3, 10, 20), alerts.alarmAt)

        controller.restoreDose(deleted)
        assertFalse(db.medicineDao().get(id)!!.active)
        assertNull(alerts.alarmAt)
    }

    @Test
    fun takenBecomingSkippedReopensACompletedCourse() = runBlocking {
        val id = add(threeTimesADay(0), medicine = Medicine(name = "A", activeSince = 0, totalDoses = 1))
        now = at(3, 10, 8, 5)
        controller.takeDose(id, now)
        assertFalse(db.medicineDao().get(id)!!.active)
        controller.changeStatus(takenEvent(id, at(3, 10, 8)).id, DoseStatus.SKIPPED)
        assertTrue(db.medicineDao().get(id)!!.active)
    }

    @Test
    fun aManuallyDeactivatedMedicineStaysOff() = runBlocking {
        val id = add(threeTimesADay(0), medicine = Medicine(name = "A", activeSince = 0, totalDoses = 5))
        now = at(3, 10, 8, 5)
        controller.takeDose(id, now)
        controller.setActive(id, false)
        controller.deleteDose(events(id).single().id)
        assertFalse(db.medicineDao().get(id)!!.active)
    }

    @Test
    fun aPastDoseCompletesTheCourse() = runBlocking {
        val id = add(threeTimesADay(0), medicine = Medicine(name = "A", activeSince = 0, totalDoses = 1))
        now = at(3, 10, 9)
        controller.addPastDose(id, at(3, 10, 8, 10), at(3, 10, 8))
        assertFalse(db.medicineDao().get(id)!!.active)
        assertNull(alerts.alarmAt)
    }

    @Test
    fun aPastDoseForAMissedOneTurnsItTaken() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 14, 30)
        controller.refresh()
        val missed = events(id).single()
        val input = MedicineInput(db.medicineDao().get(id)!!, db.medicineDao().getWithRules(id)!!.rules, events(id))
        assertEquals(at(3, 10, 8), ScheduleLogic.suggestDueAt(input, at(3, 10, 8, 20), NY))

        assertTrue(controller.addPastDose(id, at(3, 10, 8, 20), at(3, 10, 8)))
        val taken = events(id).single()
        assertEquals(missed.id, taken.id)
        assertEquals(DoseStatus.TAKEN, taken.status)
        assertEquals(at(3, 10, 8, 20), taken.takenAt)
        assertEquals(at(3, 10, 14), status(id).pendingDueAt)
    }

    @Test
    fun aPastDoseForThePendingOneAnswersIt() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 14, 30)
        assertTrue(controller.addPastDose(id, at(3, 10, 14, 10), at(3, 10, 14)))
        assertNull(status(id).pendingDueAt)
        assertEquals(listOf(DoseStatus.MISSED to at(3, 10, 8), DoseStatus.TAKEN to at(3, 10, 14)), history(id))
        assertEquals(at(3, 10, 20), alerts.alarmAt)
    }

    @Test
    fun aPastDoseAnsweringTheNextOneRecordsThePendingOneMissed() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 12, 30)
        assertEquals(at(3, 10, 8), status(id).pendingDueAt)
        controller.addPastDose(id, at(3, 10, 12, 20), at(3, 10, 14))
        assertEquals(listOf(DoseStatus.MISSED to at(3, 10, 8), DoseStatus.TAKEN to at(3, 10, 14)), history(id))
        assertNull(status(id).pendingDueAt)
        assertEquals(at(3, 10, 20), alerts.alarmAt)
    }

    @Test
    fun aPastExtraDoseChangesNothingScheduled() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 14, 30)
        controller.refresh()
        val before = alerts.alarmAt
        assertTrue(controller.addPastDose(id, at(3, 10, 11), null))
        assertEquals(listOf(DoseStatus.MISSED to at(3, 10, 8), DoseStatus.TAKEN to null), history(id))
        assertEquals(at(3, 10, 14), status(id).pendingDueAt)
        assertEquals(before, alerts.alarmAt)
        assertFalse(controller.addPastDose(id, now + MIN, null))
    }

    @Test
    fun aPastDoseForATakenDueTimeIsExtra() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 8, 5)
        controller.takeDose(id, now)
        now = at(3, 10, 9)
        controller.addPastDose(id, at(3, 10, 8, 30), at(3, 10, 8))
        assertEquals(listOf(DoseStatus.TAKEN to null, DoseStatus.TAKEN to at(3, 10, 8)), history(id).sortedBy { it.second ?: 0 })
    }

    @Test
    fun aPastAfterDoseDosePlansTheNextOne() = runBlocking {
        val id = add(ScheduleRule.afterDose(0, 240))
        now = at(3, 10, 9)
        assertNull(alerts.alarmAt)
        controller.addPastDose(id, at(3, 10, 8), null)
        assertEquals(at(3, 10, 12), events(id).single().nextDueAt)
        assertEquals(at(3, 10, 12), alerts.alarmAt)
    }

    @Test
    fun theAmountTakenIsKeptWithTheDoseAndCanBeCorrected() = runBlocking {
        val id = add(ScheduleRule.afterDose(0, 240), medicine = Medicine(name = "A", activeSince = 0, variableDose = true))
        now = at(3, 10, 9)
        controller.takeDose(id, now, amount = DoseAmount.Text(" 2 pills "))
        val taken = events(id).single()
        assertEquals("2 pills", taken.amount)

        assertTrue(controller.editAmount(taken.id, DoseAmount.Text("3 pills")))
        assertEquals("3 pills", events(id).single().amount)
        // None clears it; the schedule is untouched.
        assertTrue(controller.editAmount(taken.id, null))
        assertEquals(taken.copy(amount = null), events(id).single())

        now = at(3, 10, 20)
        assertTrue(controller.addPastDose(id, at(3, 10, 15), null, amount = DoseAmount.Text("1 pill")))
        assertEquals("1 pill", events(id).first { it.takenAt == at(3, 10, 15) }.amount)
    }

    @Test
    fun aQuantityIsKeptWithItsUnitAndReplacesText() = runBlocking {
        val id = add(ScheduleRule.afterDose(0, 240), medicine = Medicine(name = "A", activeSince = 0, variableDose = true, doseUnit = DoseUnit.PILL))
        now = at(3, 10, 9)
        controller.takeDose(id, now, amount = DoseAmount.Quantity(0.5, DoseUnit.PILL))
        val taken = events(id).single()
        assertEquals(DoseAmount.Quantity(0.5, DoseUnit.PILL), taken.taken)
        assertNull(taken.amount)

        assertTrue(controller.editAmount(taken.id, DoseAmount.Text("half")))
        assertEquals(DoseAmount.Text("half"), events(id).single().taken)
        assertTrue(controller.editAmount(taken.id, DoseAmount.Quantity(1.5, DoseUnit.PILL)))
        assertEquals(taken.copy(quantity = 1.5), events(id).single())
        assertTrue(controller.editAmount(taken.id, null))
        assertNull(events(id).single().taken)
    }

    @Test
    fun aDoseMarkedSkippedDropsItsAmount() = runBlocking {
        val id = add(threeTimesADay(0), medicine = Medicine(name = "A", activeSince = 0, variableDose = true))
        now = at(3, 10, 8, 5)
        controller.takeDose(id, now, amount = DoseAmount.Text("2"))
        val taken = events(id).single()
        assertTrue(controller.changeStatus(taken.id, DoseStatus.SKIPPED))
        assertNull(events(id).single().amount)
        assertFalse(controller.editAmount(taken.id, DoseAmount.Text("1")))
    }
}
