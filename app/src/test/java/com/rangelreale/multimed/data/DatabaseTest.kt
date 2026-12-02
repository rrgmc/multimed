package com.rangelreale.multimed.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.appContainer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** The Room database opens and round-trips medicines, rules and history. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    @After
    fun close() = db.close()

    @Test
    fun medicineWithRulesRoundTrips() = runBlocking {
        val medicine = Medicine(
            name = "Antibiotic",
            doseText = "1 pill",
            activeSince = 1_000,
            startDate = LocalDate.of(2026, 3, 1),
            endDate = LocalDate.of(2026, 3, 10),
            totalDoses = 20,
            preAlertMinutes = 0,
            alarmSound = Medicine.SYSTEM_DEFAULT_SOUND,
            keepRinging = false,
        )
        val id = db.medicineDao().insert(medicine)
        val rules = listOf(
            ScheduleRule.timesOfDay(id, listOf(LocalTime.of(8, 0), LocalTime.of(20, 30)), DayFilter.weekdays(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)),
            ScheduleRule.interval(id, 240, LocalTime.of(7, 0), LocalTime.of(7, 0), LocalTime.of(23, 0), DayFilter.everyNDays(2)),
            ScheduleRule.afterDose(id, 210),
        )
        db.scheduleRuleDao().replaceForMedicine(id, rules)

        val loaded = db.medicineDao().getWithRules(id)!!
        assertEquals(medicine.copy(id = id), loaded.medicine)
        assertEquals(rules, loaded.rules.map { it.copy(id = 0) })
        assertEquals(listOf(loaded), db.medicineDao().observeAllWithRules().first())
    }

    @Test
    fun replacingRulesDropsTheOldOnes() = runBlocking {
        val id = db.medicineDao().insert(Medicine(name = "A", activeSince = 0))
        db.scheduleRuleDao().replaceForMedicine(id, listOf(ScheduleRule.afterDose(id, 60)))
        db.scheduleRuleDao().replaceForMedicine(id, listOf(ScheduleRule.timesOfDay(id, listOf(LocalTime.NOON))))
        assertEquals(listOf(RuleKind.TIMES_OF_DAY), db.scheduleRuleDao().forMedicine(id).map { it.kind })
    }

    @Test
    fun historyIsOrderedNewestFirstAndCountsTakenDoses() = runBlocking {
        val id = db.medicineDao().insert(Medicine(name = "A", activeSince = 0))
        val dao = db.doseEventDao()
        dao.insert(DoseEvent(medicineId = id, status = DoseStatus.TAKEN, dueAt = 100, takenAt = 110, nextDueAt = 500, intervalMinutes = 60))
        dao.insert(DoseEvent(medicineId = id, status = DoseStatus.MISSED, dueAt = 200))
        dao.insert(DoseEvent(medicineId = id, status = DoseStatus.TAKEN, takenAt = 300))
        assertEquals(listOf(300L, 200L, 110L), dao.forMedicine(id).map { it.time })
        assertEquals(2, dao.countTaken(id))
        assertEquals(dao.all(), dao.observeAll().first())
    }

    @Test
    fun deactivatingAndDeletingAMedicine() = runBlocking {
        val id = db.medicineDao().insert(Medicine(name = "A", activeSince = 0))
        db.scheduleRuleDao().insert(ScheduleRule.afterDose(id, 60))
        db.doseEventDao().insert(DoseEvent(medicineId = id, status = DoseStatus.TAKEN, takenAt = 1))
        db.medicineDao().deactivate(id)
        assertFalse(db.medicineDao().get(id)!!.active)
        db.medicineDao().setActive(id, true, 5_000)
        assertEquals(5_000L, db.medicineDao().get(id)!!.activeSince)

        db.medicineDao().delete(id)
        assertNull(db.medicineDao().get(id))
        assertEquals(emptyList<ScheduleRule>(), db.scheduleRuleDao().forMedicine(id))
        assertEquals(emptyList<DoseEvent>(), db.doseEventDao().forMedicine(id))
    }

    @Test
    fun appContainerProvidesOneDatabaseAndTheSettings() = runBlocking {
        val container = context.appContainer
        assertSame(container.database, container.database)
        container.settings.clear()
        assertEquals(GlobalSettings(), container.settings.current())
        container.settings.updateAlertState(7) { it.copy(stoppedAt = 123) }
        assertEquals(mapOf(7L to MedicineAlertState(stoppedAt = 123)), container.settings.currentAlertStates())
        container.settings.clearAlertState(7)
        assertEquals(emptyMap<Long, MedicineAlertState>(), container.settings.currentAlertStates())
        container.settings.clear()
    }
}
