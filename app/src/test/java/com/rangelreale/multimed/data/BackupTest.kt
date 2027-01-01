package com.rangelreale.multimed.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.reminder.FakeAlerts
import com.rangelreale.multimed.reminder.HOUR
import com.rangelreale.multimed.reminder.NY
import com.rangelreale.multimed.reminder.ReminderController
import com.rangelreale.multimed.reminder.at
import com.rangelreale.multimed.reminder.t
import com.rangelreale.multimed.reminder.threeTimesADay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate

/** JSON backup: the format round-trips, bad files are refused, and an import restores everything. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = context.appContainer.settings
    private val databases = mutableListOf<AppDatabase>()
    private var now = at(3, 10, 0)

    private fun newDatabase() =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build().also { databases += it }

    private fun controller(db: AppDatabase, alerts: FakeAlerts = FakeAlerts()) = ReminderController(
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
        databases.forEach { it.close() }
    }

    private val sample = Backup(
        exportedAt = at(3, 12, 9),
        settings = GlobalSettings(preAlertMinutes = 15, repeatMinutes = 3, keepRinging = false, alarmSound = "content://sound/7", vibrate = false, raiseVolume = false, earlyWindowMinutes = 60, groupWindowMinutes = 10),
        medicines = listOf(
            MedicineWithRules(
                Medicine(
                    id = 3, name = "Amoxicillin", doseText = "500 mg", notes = "with food", memo = "Prescribed by Dr. A.\nRefill in March.", color = 0xFF00FF00.toInt(),
                    activeSince = at(3, 1, 0), startDate = LocalDate.of(2026, 3, 1), endDate = LocalDate.of(2026, 3, 20),
                    totalDoses = 30, preAlertMinutes = 0, keepRinging = true, alarmSound = Medicine.SYSTEM_DEFAULT_SOUND, earlyWindowMinutes = 30,
                    followsDose = true, doseUnit = DoseUnit.PILL, doseQuantity = 1.5, allowFractions = true,
                ),
                listOf(
                    ScheduleRule(id = 10, medicineId = 3, kind = RuleKind.TIMES_OF_DAY, times = listOf(t(8), t(20)), days = DayFilter.weekdays(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)),
                    ScheduleRule.interval(3, 240, t(7), t(7), t(23), DayFilter.everyNDays(2)).copy(id = 11),
                ),
            ),
            MedicineWithRules(
                Medicine(id = 5, name = "Ibuprofen", active = false, activeSince = at(3, 2, 0), showInWidget = false, variableDose = true),
                listOf(ScheduleRule.afterDose(5, 360).copy(id = 12)),
            ),
        ),
        doses = listOf(
            DoseEvent(id = 1, medicineId = 3, status = DoseStatus.TAKEN, dueAt = at(3, 2, 8), takenAt = at(3, 2, 8, 5)),
            DoseEvent(id = 2, medicineId = 3, status = DoseStatus.MISSED, dueAt = at(3, 2, 22), shiftMinutes = 120),
            DoseEvent(id = 4, medicineId = 5, status = DoseStatus.TAKEN, takenAt = at(3, 3, 9), nextDueAt = at(3, 3, 15), intervalMinutes = 360, startsSession = true, amount = "2 pills"),
            DoseEvent(id = 5, medicineId = 3, status = DoseStatus.TAKEN, takenAt = at(3, 4, 9), quantity = 1.0 / 3, unit = DoseUnit.PILL),
        ),
        recentIntervals = mapOf(5L to listOf(360, 240)),
    )

    @Test
    fun encodingRoundTrips() {
        assertEquals(sample, BackupCodec.decode(BackupCodec.encode(sample)))
    }

    @Test
    fun missingOptionalValuesTakeDefaults() {
        val text = """
            {"format": "multimed-backup", "version": 1, "exportedAt": 5,
             "medicines": [{"id": 1, "name": "A", "activeSince": 0, "rules": [{"id": 1, "kind": "AFTER_DOSE"}]}],
             "doses": [{"id": 1, "medicineId": 1, "status": "TAKEN", "takenAt": 3}]}
        """
        val backup = BackupCodec.decode(text)
        assertEquals(GlobalSettings(), backup.settings)
        val medicine = backup.medicines.single()
        assertEquals(Medicine(id = 1, name = "A", activeSince = 0), medicine.medicine)
        assertTrue("shown in the widget unless the file says otherwise", medicine.medicine.showInWidget)
        assertFalse("an older file does not follow the time taken", medicine.medicine.followsDose)
        assertFalse("an older file has no variable dose", medicine.medicine.variableDose)
        assertNull("an older file has no dose type", medicine.medicine.doseUnit)
        assertEquals(ScheduleRule(id = 1, medicineId = 1, kind = RuleKind.AFTER_DOSE), medicine.rules.single())
        assertEquals(emptyMap<Long, List<Int>>(), backup.recentIntervals)
        assertEquals(DoseEvent(id = 1, medicineId = 1, status = DoseStatus.TAKEN, takenAt = 3), backup.doses.single())
    }

    @Test
    fun badFilesAreRefused() {
        val valid = JSONObject(BackupCodec.encode(sample))
        fun refused(text: String) = assertThrows(BackupFormatException::class.java) { BackupCodec.decode(text) }

        refused("not json")
        refused("""{"format": "something-else", "version": 1}""")
        refused(JSONObject(valid.toString()).put("version", BackupCodec.VERSION + 1).toString())
        refused(JSONObject(valid.toString()).apply { remove("medicines") }.toString())
        refused(
            JSONObject(valid.toString()).apply {
                getJSONArray("doses").getJSONObject(0).put("medicineId", 99)
            }.toString(),
        )
        refused(
            JSONObject(valid.toString()).apply {
                getJSONArray("doses").getJSONObject(0).put("status", "EATEN")
            }.toString(),
        )
        refused(
            JSONObject(valid.toString()).apply {
                getJSONArray("medicines").getJSONObject(1).put("id", 3)
            }.toString(),
        )
    }

    @Test
    fun importRestoresWhatWasExported() = runBlocking {
        // The phone that exports: two medicines, some history, changed settings.
        val source = newDatabase()
        val from = controller(source)
        val a = from.saveMedicine(Medicine(name = "A", doseText = "1 pill", activeSince = 0), listOf(threeTimesADay(0)))
        val b = from.saveMedicine(Medicine(name = "B", activeSince = 0, preAlertMinutes = 0), listOf(ScheduleRule.afterDose(0, 240)))
        now = at(3, 10, 8, 5)
        from.takeDose(a, now)
        from.takeDose(b, now, com.rangelreale.multimed.reminder.NextDose.After(300))
        from.updateSettings { it.setRepeatMinutes(7) }
        val exported = from.exportBackup()
        val text = BackupCodec.encode(exported)
        val expectedRules = source.medicineDao().allWithRules().associate { it.medicine.id to it.rules }
        val expectedDoses = source.doseEventDao().all()
        settings.clear()

        // A fresh install with something of its own and a snoozed dose, replaced by the import.
        now = at(3, 10, 12)
        val target = newDatabase()
        val alerts = FakeAlerts()
        val to = controller(target, alerts)
        val other = to.saveMedicine(Medicine(name = "Old", activeSince = 0), listOf(threeTimesADay(0)))
        settings.updateAlertState(other) { it.copy(snoozedUntil = now + HOUR) }
        to.importBackup(BackupCodec.decode(text))

        assertEquals(source.medicineDao().all(), target.medicineDao().all())
        assertEquals(expectedRules, target.medicineDao().allWithRules().associate { it.medicine.id to it.rules })
        assertEquals(expectedDoses, target.doseEventDao().all())
        assertEquals(7, settings.current().repeatMinutes)
        assertEquals(listOf(300), settings.currentRecentIntervals(b))
        assertTrue(settings.currentAlertStates().isEmpty())
        // The alarms come back: A at 14:00, B at 08:05 + 5 h = 13:05.
        assertEquals(at(3, 10, 13, 5), alerts.alarmAt)
    }

    @Test
    fun importRecordsDosesMissedSinceTheExport() = runBlocking {
        val source = newDatabase()
        val from = controller(source)
        val a = from.saveMedicine(Medicine(name = "A", activeSince = 0), listOf(threeTimesADay(0)))
        val text = BackupCodec.encode(from.exportBackup())

        // Restored the next morning: yesterday's 08:00, 14:00 and 20:00 were superseded by 08:00 today.
        now = at(3, 11, 9)
        val target = newDatabase()
        val alerts = FakeAlerts()
        controller(target, alerts).importBackup(BackupCodec.decode(text))

        val statuses = target.doseEventDao().forMedicine(a).map { it.status }.toSet()
        assertEquals(setOf(DoseStatus.MISSED), statuses)
        assertFalse(target.doseEventDao().forMedicine(a).isEmpty())
        // 08:00 today is still unanswered: it rings at once.
        assertEquals(at(3, 11, 8), alerts.alarmAt)
    }

    @Test
    fun exportOfAnEmptyAppImportsToNothing() = runBlocking {
        val db = newDatabase()
        val controller = controller(db)
        controller.saveMedicine(Medicine(name = "A", activeSince = 0), listOf(threeTimesADay(0)))
        val empty = Backup(exportedAt = now, settings = GlobalSettings(), medicines = emptyList(), doses = emptyList())
        val alerts = FakeAlerts()
        controller(db, alerts).importBackup(BackupCodec.decode(BackupCodec.encode(empty)))
        assertTrue(db.medicineDao().all().isEmpty())
        assertNull(alerts.alarmAt)
        assertEquals(emptyMap<Long, List<Int>>(), settings.recentIntervals.first())
        assertEquals(GlobalSettings(), settings.current())
    }
}
