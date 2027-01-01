package com.rangelreale.multimed.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/**
 * Databases from older versions open with the current one: each test builds an old version from
 * its exported schema (`app/schemas`), fills it with raw SQL and lets Room migrate it, which
 * also validates the migrated schema against the current entities.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "migration-test.db"

    @Before
    @After
    fun deleteDatabase() {
        context.deleteDatabase(name)
    }

    /** Creates an empty database of schema [version], as Room would have. */
    private fun createVersion(version: Int): SQLiteDatabase {
        val schema = File("schemas/${AppDatabase::class.java.name}/$version.json")
            .readText()
            .let { JSONObject(it).getJSONObject("database") }
        val file = context.getDatabasePath(name).apply { parentFile?.mkdirs() }
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
        db.version = version
        return db
    }

    @Test
    fun version1DropsTheGlobalOnlyAlertOverridesAndKeepsEverythingElse() = runBlocking {
        createVersion(1).use { db ->
            db.execSQL(
                "INSERT INTO medicines (id, name, doseText, notes, color, active, activeSince, startDate, endDate, " +
                    "totalDoses, preAlertMinutes, repeatMinutes, keepRinging, alarmSound, vibrate, raiseVolume, " +
                    "earlyWindowMinutes) VALUES (1, 'A', '1 pill', 'n', 7, 1, 1000, '2026-03-01', NULL, 20, 15, 3, 0, " +
                    "'content://a', 0, 0, 30)",
            )
            db.execSQL(
                "INSERT INTO schedule_rules (id, medicineId, kind, times, intervalMinutes, anchor, windowStart, " +
                    "windowEnd, day_kind, day_weekdays, day_everyNDays) " +
                    "VALUES (1, 1, 'AFTER_DOSE', '', 240, NULL, NULL, NULL, 'EVERY_DAY', '', 1)",
            )
            db.execSQL(
                "INSERT INTO dose_events (id, medicineId, status, dueAt, takenAt, nextDueAt, intervalMinutes, " +
                    "startsSession) VALUES (1, 1, 'TAKEN', NULL, 500, 900, 240, 0)",
            )
        }

        val room = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            val loaded = room.medicineDao().getWithRules(1)!!
            assertEquals(
                Medicine(
                    id = 1,
                    name = "A",
                    doseText = "1 pill",
                    notes = "n",
                    color = 7,
                    activeSince = 1000,
                    startDate = LocalDate.of(2026, 3, 1),
                    totalDoses = 20,
                    preAlertMinutes = 15,
                    keepRinging = false,
                    alarmSound = "content://a",
                    earlyWindowMinutes = 30,
                ),
                loaded.medicine,
            )
            assertEquals(listOf(240), loaded.rules.map { it.intervalMinutes })
            assertEquals(listOf(500L), room.doseEventDao().forMedicine(1).map { it.takenAt })

            val columns = room.openHelper.readableDatabase.query("PRAGMA table_info(medicines)").use { c ->
                buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
            }
            for (dropped in listOf("repeatMinutes", "vibrate", "raiseVolume")) assertFalse(dropped, dropped in columns)
        } finally {
            room.close()
        }
    }

    @Test
    fun version2ShowsEveryMedicineInTheWidget() = runBlocking {
        createVersion(2).use { db ->
            db.execSQL(
                "INSERT INTO medicines (id, name, doseText, notes, color, active, activeSince, startDate, endDate, " +
                    "totalDoses, preAlertMinutes, keepRinging, alarmSound, earlyWindowMinutes) " +
                    "VALUES (1, 'A', '1 pill', 'n', 7, 0, 1000, NULL, '2026-04-01', NULL, NULL, 1, NULL, 20)",
            )
        }

        val room = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            assertEquals(
                Medicine(
                    id = 1,
                    name = "A",
                    doseText = "1 pill",
                    notes = "n",
                    color = 7,
                    active = false,
                    activeSince = 1000,
                    endDate = LocalDate.of(2026, 4, 1),
                    keepRinging = true,
                    earlyWindowMinutes = 20,
                    showInWidget = true,
                ),
                room.medicineDao().get(1),
            )
        } finally {
            room.close()
        }
    }

    @Test
    fun version3GivesEveryMedicineAnEmptyMemo() = runBlocking {
        createVersion(3).use { db ->
            db.execSQL(
                "INSERT INTO medicines (id, name, doseText, notes, color, active, activeSince, startDate, endDate, " +
                    "totalDoses, preAlertMinutes, keepRinging, alarmSound, earlyWindowMinutes, showInWidget) " +
                    "VALUES (1, 'A', '1 pill', 'n', 7, 1, 1000, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 0)",
            )
        }

        val room = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            assertEquals(
                Medicine(id = 1, name = "A", doseText = "1 pill", notes = "n", color = 7, activeSince = 1000, showInWidget = false, memo = ""),
                room.medicineDao().get(1),
            )
        } finally {
            room.close()
        }
    }

    @Test
    fun version4FollowsNoDoseTimeAndKeepsNoOffset() = runBlocking {
        createVersion(4).use { db ->
            db.execSQL(
                "INSERT INTO medicines (id, name, doseText, notes, color, active, activeSince, startDate, endDate, " +
                    "totalDoses, preAlertMinutes, keepRinging, alarmSound, earlyWindowMinutes, showInWidget, memo) " +
                    "VALUES (1, 'A', '', '', 7, 1, 1000, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, 'm')",
            )
            db.execSQL(
                "INSERT INTO dose_events (id, medicineId, status, dueAt, takenAt, nextDueAt, intervalMinutes, " +
                    "startsSession) VALUES (1, 1, 'TAKEN', 400, 500, NULL, NULL, 0)",
            )
        }

        val room = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            assertEquals(
                Medicine(id = 1, name = "A", color = 7, activeSince = 1000, memo = "m", followsDose = false),
                room.medicineDao().get(1),
            )
            assertEquals(
                listOf(DoseEvent(id = 1, medicineId = 1, status = DoseStatus.TAKEN, dueAt = 400, takenAt = 500, shiftMinutes = null)),
                room.doseEventDao().forMedicine(1),
            )
        } finally {
            room.close()
        }
    }

    @Test
    fun version5HasNoVariableDoseAndNoAmount() = runBlocking {
        createVersion(5).use { db ->
            db.execSQL(
                "INSERT INTO medicines (id, name, doseText, notes, color, active, activeSince, startDate, endDate, " +
                    "totalDoses, preAlertMinutes, keepRinging, alarmSound, earlyWindowMinutes, showInWidget, memo, followsDose) " +
                    "VALUES (1, 'A', '', '', 7, 1, 1000, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, '', 1)",
            )
            db.execSQL(
                "INSERT INTO dose_events (id, medicineId, status, dueAt, takenAt, nextDueAt, intervalMinutes, " +
                    "startsSession, shiftMinutes) VALUES (1, 1, 'TAKEN', 400, 500, NULL, NULL, 0, 30)",
            )
        }

        val room = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            assertEquals(
                Medicine(id = 1, name = "A", color = 7, activeSince = 1000, followsDose = true, variableDose = false),
                room.medicineDao().get(1),
            )
            assertEquals(
                listOf(DoseEvent(id = 1, medicineId = 1, status = DoseStatus.TAKEN, dueAt = 400, takenAt = 500, shiftMinutes = 30, amount = null)),
                room.doseEventDao().forMedicine(1),
            )
        } finally {
            room.close()
        }
    }

    @Test
    fun version6KeepsItsDoseTextsAndHasNoDoseType() = runBlocking {
        createVersion(6).use { db ->
            db.execSQL(
                "INSERT INTO medicines (id, name, doseText, notes, color, active, activeSince, startDate, endDate, " +
                    "totalDoses, preAlertMinutes, keepRinging, alarmSound, earlyWindowMinutes, showInWidget, memo, followsDose, variableDose) " +
                    "VALUES (1, 'A', '1 pill', '', 7, 1, 1000, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, '', 0, 1)",
            )
            db.execSQL(
                "INSERT INTO dose_events (id, medicineId, status, dueAt, takenAt, nextDueAt, intervalMinutes, " +
                    "startsSession, shiftMinutes, amount) VALUES (1, 1, 'TAKEN', 400, 500, NULL, NULL, 0, NULL, '1/2')",
            )
        }

        val room = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        try {
            val medicine = room.medicineDao().get(1)!!
            assertEquals(
                Medicine(id = 1, name = "A", doseText = "1 pill", color = 7, activeSince = 1000, variableDose = true, doseUnit = null, doseQuantity = null, allowFractions = false),
                medicine,
            )
            assertEquals(DoseAmount.Text("1 pill"), medicine.usualDose)
            val event = room.doseEventDao().forMedicine(1).single()
            assertEquals(DoseEvent(id = 1, medicineId = 1, status = DoseStatus.TAKEN, dueAt = 400, takenAt = 500, amount = "1/2", quantity = null, unit = null), event)
            assertEquals(DoseAmount.Text("1/2"), event.taken)
        } finally {
            room.close()
        }
    }
}
