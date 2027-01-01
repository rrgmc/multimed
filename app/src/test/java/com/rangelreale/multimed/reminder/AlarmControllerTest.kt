package com.rangelreale.multimed.reminder

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.AppDatabase
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.ScheduleRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The controller's alarm decisions (what to schedule, ring, update, dismiss) on a fixed clock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlarmControllerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val settings = context.appContainer.settings
    private var now = at(3, 10, 0)
    private var onClock: () -> Unit = {}
    private val alerts = FakeAlerts()
    private val controller = ReminderController(
        db.medicineDao(),
        db.scheduleRuleDao(),
        db.doseEventDao(),
        db.backupDao(),
        settings,
        alerts,
        clock = {
            onClock()
            now
        },
        zone = { NY },
    )

    @Before
    fun clearSettings() = runBlocking { settings.clear() }

    @After
    fun close() = runBlocking {
        settings.clear()
        db.close()
    }

    /** A medicine due daily at [hour]:[minute], added at 00:00 on March 10. */
    private suspend fun daily(name: String, hour: Int, minute: Int = 0, medicine: Medicine = Medicine(name = name, activeSince = 0)): Long {
        now = at(3, 10, 0)
        return controller.saveMedicine(medicine.copy(name = name), listOf(ScheduleRule.timesOfDay(0, listOf(t(hour, minute)))))
    }

    /** A and B due at 08:00 and 08:03 (one group), C at 09:00; it is 08:00 and the alarm fired. */
    private suspend fun ringGroup(): Triple<Long, Long, Long> {
        val a = daily("A", 8)
        val b = daily("B", 8, 3)
        val c = daily("C", 9)
        now = at(3, 10, 8)
        controller.onAlarmFired()
        return Triple(a, b, c)
    }

    @Test
    fun alarmIsScheduledForTheEarliestDoseOverAllMedicines() = runBlocking {
        daily("A", 14)
        assertEquals(at(3, 10, 14), alerts.alarmAt)
        daily("B", 7, 30)
        assertEquals(at(3, 10, 7, 30), alerts.alarmAt)
        daily("C", 20)
        assertEquals(at(3, 10, 7, 30), alerts.alarmAt)
    }

    @Test
    fun nothingScheduledMeansNoAlarm() = runBlocking {
        controller.refresh()
        assertNull(alerts.alarmAt)
        val id = daily("A", 8)
        controller.setActive(id, false)
        assertNull(alerts.alarmAt)
        assertTrue(alerts.rings.isEmpty())
    }

    @Test
    fun aDoseIsLoggedAndTheAlarmStoppedEvenIfTheScreenClosesMeanwhile() = runBlocking {
        val a = daily("A", 8)
        now = at(3, 10, 8)
        controller.onAlarmFired()
        val dismissals = alerts.dismissals
        val screen = Job()
        // The alarm screen closes, and cancels its scope, while the controller is at work.
        onClock = { screen.cancel() }
        CoroutineScope(screen + Dispatchers.Default).launch { controller.takeDose(a, now) }.join()
        onClock = {}
        assertEquals(DoseStatus.TAKEN, db.doseEventDao().forMedicine(a).single().status)
        assertEquals(dismissals + 1, alerts.dismissals)
        assertEquals(at(3, 11, 8), alerts.alarmAt)
    }

    @Test
    fun dosesInTheGroupWindowRingOnceTogether() = runBlocking {
        val (a, b, _) = ringGroup()
        val ring = alerts.rings.single()
        assertEquals(listOf(a to at(3, 10, 8), b to at(3, 10, 8, 3)), ring.doses.map { it.medicineId to it.dueAt })
        assertEquals(listOf("A", "B"), ring.doses.map { it.name })
        // Ignored: both repeat together after repeatMinutes (5).
        assertEquals(at(3, 10, 8, 5), alerts.alarmAt)
        // B does not ring again at its own due time.
        now = at(3, 10, 8, 3)
        controller.onAlarmFired()
        assertEquals(1, alerts.rings.size)
    }

    @Test
    fun ignoredAlarmRepeatsAndRingsAgain() = runBlocking {
        ringGroup()
        now = at(3, 10, 8, 5)
        controller.onAlarmFired()
        assertEquals(2, alerts.rings.size)
        assertEquals(2, alerts.rings.last().doses.size)
        assertEquals(at(3, 10, 8, 10), alerts.alarmAt)
    }

    @Test
    fun staleAlarmDoesNotRing() = runBlocking {
        daily("A", 8)
        now = at(3, 10, 7)
        controller.onAlarmFired()
        assertTrue(alerts.rings.isEmpty())
        assertEquals(at(3, 10, 8), alerts.alarmAt)
    }

    @Test
    fun takingOneOfTheGroupLeavesTheOtherRinging() = runBlocking {
        val (a, b, _) = ringGroup()
        val dismissed = alerts.dismissals
        now = at(3, 10, 8, 1)
        controller.takeDose(a, now)
        assertEquals(listOf(b), alerts.updated!!.doses.map { it.medicineId })
        assertEquals(dismissed, alerts.dismissals)
        // B (rung early, not answered) still repeats.
        assertEquals(at(3, 10, 8, 5), alerts.alarmAt)

        // B taken early, within its early window: it answers the 08:03 dose and the alarm stops.
        controller.takeDose(b, now)
        assertEquals(dismissed + 1, alerts.dismissals)
        assertEquals(DoseStatus.TAKEN to at(3, 10, 8, 3), db.doseEventDao().forMedicine(b).single().let { it.status to it.dueAt })
        assertEquals(at(3, 10, 9), alerts.alarmAt)
    }

    @Test
    fun takeAllStopsTheAlarmAndSchedulesTheNextDose() = runBlocking {
        val (a, b, c) = ringGroup()
        val dismissed = alerts.dismissals
        now = at(3, 10, 8, 1)
        controller.takeAll()
        assertEquals(dismissed + 1, alerts.dismissals)
        assertEquals(1, db.doseEventDao().forMedicine(a).size)
        assertEquals(1, db.doseEventDao().forMedicine(b).size)
        assertEquals(0, db.doseEventDao().forMedicine(c).size)
        assertEquals(at(3, 10, 9), alerts.alarmAt)
    }

    @Test
    fun snoozeAllStopsTheAlarmUntilTheSnoozeEnds() = runBlocking {
        ringGroup()
        val dismissed = alerts.dismissals
        now = at(3, 10, 8, 1)
        controller.snoozeAll(15)
        assertEquals(dismissed + 1, alerts.dismissals)
        assertEquals(at(3, 10, 8, 16), alerts.alarmAt)
        now = at(3, 10, 8, 16)
        controller.onAlarmFired()
        assertEquals(listOf("A", "B"), alerts.rings.last().doses.map { it.name })
    }

    @Test
    fun snoozingOneMedicineLeavesTheOthersRinging() = runBlocking {
        val (a, b, _) = ringGroup()
        now = at(3, 10, 8, 1)
        controller.snooze(a, 30)
        assertEquals(listOf(b), alerts.updated!!.doses.map { it.medicineId })
        controller.skipDose(b, at(3, 10, 8, 3))
        assertEquals(DoseStatus.SKIPPED, db.doseEventDao().forMedicine(b).single().status)
        // Nothing rings now; A rings again at the end of its snooze.
        assertEquals(at(3, 10, 8, 31), alerts.alarmAt)
    }

    @Test
    fun postponingAnUpcomingDoseMovesItsAlarmLater() = runBlocking {
        val a = daily("A", 8)
        now = at(3, 10, 7)
        controller.postpone(a, at(3, 10, 8), 30)
        assertEquals(at(3, 10, 8, 30), alerts.alarmAt)
        // Postponing again counts from the postponed time.
        controller.postpone(a, at(3, 10, 8), 15)
        assertEquals(at(3, 10, 8, 45), alerts.alarmAt)
        // Nothing rings at the original time; the dose rings when the postpone ends.
        now = at(3, 10, 8, 1)
        controller.onAlarmFired()
        assertTrue(alerts.rings.isEmpty())
        now = at(3, 10, 8, 45)
        controller.onAlarmFired()
        assertEquals(listOf(a), alerts.rings.single().doses.map { it.medicineId })
    }

    @Test
    fun postponingToAChosenTimeMovesItsAlarmThere() = runBlocking {
        val a = daily("A", 8)
        now = at(3, 10, 6)
        controller.postponeUntil(a, at(3, 10, 8), at(3, 10, 10, 20))
        assertEquals(at(3, 10, 10, 20), alerts.alarmAt)
        // A time not after the due time is refused.
        controller.postponeUntil(a, at(3, 10, 8), at(3, 10, 7))
        assertEquals(at(3, 10, 10, 20), alerts.alarmAt)
        now = at(3, 10, 10, 20)
        controller.onAlarmFired()
        assertEquals(listOf(a), alerts.rings.single().doses.map { it.medicineId })
    }

    @Test
    fun postponeIgnoresADoseThatIsNotTheNextOne() = runBlocking {
        val a = daily("A", 8)
        now = at(3, 10, 7)
        controller.postpone(a, at(3, 11, 8), 30)
        assertEquals(at(3, 10, 8), alerts.alarmAt)
    }

    @Test
    fun snoozeEndingWithinTheGroupWindowRingsWithTheGroup() = runBlocking {
        val (a, b, _) = ringGroup()
        // A snoozed at 08:00:30 for 5 minutes; B rang early and repeats at 08:05.
        now = at(3, 10, 8) + 30_000
        controller.snooze(a, 5)
        now = at(3, 10, 8, 5)
        controller.onAlarmFired()
        // One ring for both, not a second one 30 seconds later for A.
        assertEquals(listOf(a, b), alerts.rings.last().doses.map { it.medicineId })
        assertEquals(at(3, 10, 8, 10), alerts.alarmAt)
    }

    @Test
    fun groupKeepsRingingIfAnyMedicineDoesAndRepeatsAtTheGlobalInterval() = runBlocking {
        controller.updateSettings { it.setRepeatMinutes(7) }
        daily("A", 8, medicine = Medicine(name = "A", activeSince = 0, keepRinging = false))
        daily("B", 8, 2, medicine = Medicine(name = "B", activeSince = 0, keepRinging = true))
        now = at(3, 10, 8)
        controller.onAlarmFired()
        val alert = alerts.rings.single().alert
        assertTrue(alert.keepRinging)
        assertEquals(7, alert.repeatMinutes)
        assertEquals(at(3, 10, 8, 7), alerts.alarmAt)
    }

    @Test
    fun headsUpHookGetsTheNextBanner() = runBlocking {
        daily("A", 8)
        assertEquals(at(3, 10, 7, 50), alerts.headsUp!!.showAt)
    }
}
