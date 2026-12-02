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
import com.rangelreale.multimed.data.ScheduleRule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The controller's writes for take, skip, take now, medicine edits and course end. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReminderControllerTest {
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

    /** Adds a medicine through the controller at [since]; it is active from then. */
    private suspend fun add(vararg rules: ScheduleRule, since: Long = at(3, 10, 0), medicine: Medicine = Medicine(name = "A", activeSince = 0)): Long {
        now = since
        return controller.saveMedicine(medicine, rules.toList())
    }

    private suspend fun history(id: Long): List<Pair<DoseStatus, Long?>> =
        db.doseEventDao().forMedicine(id).sortedBy { it.dueAt ?: it.takenAt }.map { it.status to it.dueAt }

    private suspend fun events(id: Long): List<DoseEvent> = db.doseEventDao().forMedicine(id)

    @Test
    fun takingTheOverdueDoseRecordsTheMissedOneBeforeIt() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 15)
        val result = controller.takeDose(id, takenAt = now)!!
        assertEquals(MatchKind.DUE, result.kind)
        assertEquals(at(3, 10, 14), result.dueAt)
        assertEquals(listOf(DoseStatus.MISSED to at(3, 10, 8), DoseStatus.TAKEN to at(3, 10, 14)), history(id))
        assertEquals(now, events(id).single { it.status == DoseStatus.TAKEN }.takenAt)
    }

    @Test
    fun skippingRecordsSkippedAndEarlierMissed() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 15)
        controller.skipDose(id, at(3, 10, 14))
        assertEquals(listOf(DoseStatus.MISSED to at(3, 10, 8), DoseStatus.SKIPPED to at(3, 10, 14)), history(id))
    }

    @Test
    fun takeNowEarlySatisfiesTheNextDoseOtherwiseItIsExtra() = runBlocking {
        val id = add(threeTimesADay(0), since = at(3, 10, 9))
        now = at(3, 10, 10)
        val extra = controller.takeDose(id, takenAt = now)!!
        assertEquals(MatchKind.EXTRA, extra.kind)
        assertNull(extra.dueAt)

        now = at(3, 10, 12, 30)
        val early = controller.takeDose(id, takenAt = now)!!
        assertEquals(MatchKind.EARLY, early.kind)
        assertEquals(at(3, 10, 14), early.dueAt)
        assertEquals(listOf(DoseStatus.TAKEN to null, DoseStatus.TAKEN to at(3, 10, 14)), history(id).sortedBy { it.second ?: 0 })
    }

    @Test
    fun editedTakenTimeIsStoredAndMatchedAtThatTime() = runBlocking {
        val id = add(threeTimesADay(0))
        now = at(3, 10, 21)
        // Taken at 14:10, logged at 21:00: answers 14:00, 08:00 was missed, 20:00 stays pending.
        val result = controller.takeDose(id, takenAt = at(3, 10, 14, 10))!!
        assertEquals(at(3, 10, 14), result.dueAt)
        assertEquals(at(3, 10, 14, 10), events(id).single { it.status == DoseStatus.TAKEN }.takenAt)
        assertEquals(listOf(DoseStatus.MISSED to at(3, 10, 8), DoseStatus.TAKEN to at(3, 10, 14)), history(id))
    }

    @Test
    fun afterDoseUsesTheRuleDefaultInterval() = runBlocking {
        val id = add(ScheduleRule.afterDose(0, 210))
        now = at(3, 10, 9)
        val result = controller.takeDose(id, takenAt = at(3, 10, 8, 30))!!
        assertEquals(at(3, 10, 12), result.nextDueAt)
        val event = events(id).single()
        assertEquals(at(3, 10, 12), event.nextDueAt)
        assertEquals(210, event.intervalMinutes)

        // The next dose answers the planned time; a chosen clock time stores no interval.
        now = at(3, 10, 12, 5)
        val second = controller.takeDose(id, takenAt = now, next = NextDose.At(t(18)))!!
        assertEquals(at(3, 10, 12), second.dueAt)
        assertEquals(at(3, 10, 18), second.nextDueAt)
        assertNull(events(id).first().intervalMinutes)
    }

    @Test
    fun takingTheLastDoseOfTheCourseDeactivatesTheMedicine() = runBlocking {
        val id = add(threeTimesADay(0), medicine = Medicine(name = "Antibiotic", activeSince = 0, totalDoses = 2))
        now = at(3, 10, 8)
        assertFalse(controller.takeDose(id, now)!!.courseEnded)
        now = at(3, 10, 14)
        assertTrue(controller.takeDose(id, now)!!.courseEnded)
        assertFalse(db.medicineDao().get(id)!!.active)
        // A finished course cannot be reactivated as is.
        assertFalse(controller.setActive(id, true))
        assertFalse(db.medicineDao().get(id)!!.active)
    }

    @Test
    fun refreshRecordsMissedDosesAndEndsCoursesByDate() = runBlocking {
        val id = add(threeTimesADay(0), medicine = Medicine(name = "A", activeSince = 0, endDate = LocalDate.of(2026, 3, 10)))
        now = at(3, 10, 21)
        controller.refresh()
        assertEquals(listOf(DoseStatus.MISSED to at(3, 10, 8), DoseStatus.MISSED to at(3, 10, 14)), history(id))
        assertTrue(db.medicineDao().get(id)!!.active)

        now = at(3, 11, 9)
        controller.refresh()
        assertEquals(DoseStatus.MISSED to at(3, 10, 20), history(id).last())
        assertFalse(db.medicineDao().get(id)!!.active)
    }

    @Test
    fun newMedicineStartsNowAndEditingTheScheduleRestartsIt() = runBlocking {
        val id = add(ScheduleRule.timesOfDay(0, listOf(t(20))), since = at(3, 10, 9))
        assertEquals(at(3, 10, 9), db.medicineDao().get(id)!!.activeSince)

        // Adding 08:00 at 10:00 must not make today's 08:00 overdue.
        now = at(3, 10, 10)
        val medicine = db.medicineDao().get(id)!!
        controller.saveMedicine(medicine.copy(name = "B"), listOf(ScheduleRule.timesOfDay(id, listOf(t(8), t(20)))))
        val saved = db.medicineDao().get(id)!!
        assertEquals("B", saved.name)
        assertEquals(at(3, 10, 10), saved.activeSince)
        val input = MedicineInput(saved, db.scheduleRuleDao().forMedicine(id))
        assertNull(ScheduleLogic.evaluate(input, now, NY).pendingDueAt)

        // Renaming only keeps the schedule's start.
        now = at(3, 10, 11)
        controller.saveMedicine(saved.copy(name = "C"), listOf(ScheduleRule.timesOfDay(id, listOf(t(8), t(20)))))
        assertEquals(at(3, 10, 10), db.medicineDao().get(id)!!.activeSince)
    }

    @Test
    fun restartingKeepsTheEveryNDaysCycle() = runBlocking {
        val id = add(ScheduleRule.timesOfDay(0, listOf(t(8)), DayFilter.everyNDays(2)), since = at(3, 10, 0))
        now = at(3, 11, 10)
        val medicine = db.medicineDao().get(id)!!
        controller.saveMedicine(medicine, listOf(ScheduleRule.timesOfDay(id, listOf(t(9)), DayFilter.everyNDays(2))))
        assertEquals(LocalDate.of(2026, 3, 10), db.medicineDao().get(id)!!.startDate)
    }

    @Test
    fun deactivatingRecordsMissedAndDeletingRemovesEverything() = runBlocking {
        val id = add(threeTimesADay(0))
        settings.updateAlertState(id) { it.copy(stoppedAt = 1) }
        now = at(3, 10, 15)
        assertTrue(controller.setActive(id, false))
        assertFalse(db.medicineDao().get(id)!!.active)
        assertEquals(listOf(DoseStatus.MISSED to at(3, 10, 8)), history(id))
        assertNull(settings.currentAlertStates()[id])

        now = at(3, 12, 15)
        assertTrue(controller.setActive(id, true))
        assertEquals(now, db.medicineDao().get(id)!!.activeSince)

        controller.deleteMedicine(id)
        assertNull(db.medicineDao().get(id))
        assertEquals(emptyList<DoseEvent>(), events(id))
    }
}
