package com.rangelreale.multimed.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * Everything a JSON backup holds: medicines with their rules, the history, the global settings and
 * the recent AfterDose durations. The transient alert state (snooze, stop for today, last alert)
 * is left out: it only makes sense on the phone that rang.
 *
 * Ids are kept as they were, so an import restores the same medicines, rules and history rows.
 */
data class Backup(
    val exportedAt: Long,
    val settings: GlobalSettings,
    val medicines: List<MedicineWithRules>,
    val doses: List<DoseEvent>,
    val recentIntervals: Map<Long, List<Int>> = emptyMap(),
)

/** A file that is not a multimed backup, is from a newer version, or is inconsistent. */
class BackupFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The JSON encoding of a [Backup]: `{"format": "multimed-backup", "version": 1, ...}`. Times are
 * epoch millis, dates and clock times ISO text, enums their names. [decode] accepts any version up
 * to [VERSION] and checks that every rule and dose belongs to a medicine in the file.
 */
object BackupCodec {
    const val FORMAT = "multimed-backup"
    const val VERSION = 1

    fun encode(backup: Backup): String = JSONObject()
        .put("format", FORMAT)
        .put("version", VERSION)
        .put("exportedAt", backup.exportedAt)
        .put("settings", backup.settings.toJson())
        .put("medicines", JSONArray(backup.medicines.map { it.toJson() }))
        .put("doses", JSONArray(backup.doses.map { it.toJson() }))
        .put(
            "recentIntervals",
            JSONArray(
                backup.recentIntervals.toSortedMap().map { (id, minutes) ->
                    JSONObject().put("medicineId", id).put("minutes", JSONArray(minutes))
                },
            ),
        )
        .toString(2)

    fun decode(text: String): Backup {
        val root = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw BackupFormatException("not JSON", e)
        }
        if (root.optString("format") != FORMAT) throw BackupFormatException("not a multimed backup")
        val version = root.optInt("version", 0)
        if (version !in 1..VERSION) throw BackupFormatException("unsupported version $version")
        val backup = try {
            Backup(
                exportedAt = root.getLong("exportedAt"),
                settings = root.optJSONObject("settings")?.toSettings() ?: GlobalSettings(),
                medicines = root.getJSONArray("medicines").objects().map { it.toMedicineWithRules() },
                doses = root.getJSONArray("doses").objects().map { it.toDoseEvent() },
                recentIntervals = root.optJSONArray("recentIntervals")?.objects()?.associate { entry ->
                    entry.getLong("medicineId") to entry.getJSONArray("minutes").ints()
                }.orEmpty(),
            )
        } catch (e: JSONException) {
            throw BackupFormatException("malformed backup: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            // Unknown enum names, bad dates or times (DateTimeParseException is one).
            throw BackupFormatException("malformed backup: ${e.message}", e)
        }
        validate(backup)
        return backup
    }

    private fun validate(backup: Backup) {
        val ids = backup.medicines.map { it.medicine.id }
        if (ids.any { it <= 0 } || ids.toSet().size != ids.size) throw BackupFormatException("bad medicine ids")
        val known = ids.toSet()
        val rules = backup.medicines.flatMap { it.rules }
        if (rules.any { it.medicineId !in known }) throw BackupFormatException("rule of an unknown medicine")
        if (backup.doses.any { it.medicineId !in known }) throw BackupFormatException("dose of an unknown medicine")
        val ruleIds = rules.map { it.id }
        val doseIds = backup.doses.map { it.id }
        if (ruleIds.toSet().size != ruleIds.size || doseIds.toSet().size != doseIds.size) {
            throw BackupFormatException("duplicate ids")
        }
    }

    // --- settings

    private fun GlobalSettings.toJson() = JSONObject()
        .put("preAlertMinutes", preAlertMinutes)
        .put("repeatMinutes", repeatMinutes)
        .put("keepRinging", keepRinging)
        .putOpt("alarmSound", alarmSound)
        .put("vibrate", vibrate)
        .put("raiseVolume", raiseVolume)
        .put("earlyWindowMinutes", earlyWindowMinutes)
        .put("groupWindowMinutes", groupWindowMinutes)

    /** Missing values take their defaults; out-of-range ones are clamped to what Settings allows. */
    private fun JSONObject.toSettings(): GlobalSettings {
        val d = GlobalSettings()
        return GlobalSettings(
            preAlertMinutes = optInt("preAlertMinutes", d.preAlertMinutes).coerceIn(GlobalSettings.PRE_ALERT_RANGE),
            repeatMinutes = optInt("repeatMinutes", d.repeatMinutes).coerceIn(GlobalSettings.REPEAT_RANGE),
            keepRinging = optBoolean("keepRinging", d.keepRinging),
            alarmSound = optStringOrNull("alarmSound"),
            vibrate = optBoolean("vibrate", d.vibrate),
            raiseVolume = optBoolean("raiseVolume", d.raiseVolume),
            earlyWindowMinutes = optInt("earlyWindowMinutes", d.earlyWindowMinutes).coerceIn(GlobalSettings.EARLY_WINDOW_RANGE),
            groupWindowMinutes = optInt("groupWindowMinutes", d.groupWindowMinutes).coerceIn(GlobalSettings.GROUP_WINDOW_RANGE),
        )
    }

    // --- medicines and rules

    private fun MedicineWithRules.toJson(): JSONObject {
        val m = medicine
        return JSONObject()
            .put("id", m.id)
            .put("name", m.name)
            .put("doseText", m.doseText)
            .put("notes", m.notes)
            .put("color", m.color)
            .put("active", m.active)
            .put("activeSince", m.activeSince)
            .putOpt("startDate", m.startDate?.toString())
            .putOpt("endDate", m.endDate?.toString())
            .putOpt("totalDoses", m.totalDoses)
            .putOpt("preAlertMinutes", m.preAlertMinutes)
            .putOpt("keepRinging", m.keepRinging)
            .putOpt("alarmSound", m.alarmSound)
            .putOpt("earlyWindowMinutes", m.earlyWindowMinutes)
            .put("showInWidget", m.showInWidget)
            .put("memo", m.memo)
            .put("followsDose", m.followsDose)
            .put("variableDose", m.variableDose)
            .putOpt("doseUnit", m.doseUnit?.name)
            .putOpt("doseQuantity", m.doseQuantity)
            .put("allowFractions", m.allowFractions)
            .put("rules", JSONArray(rules.sortedBy { it.id }.map { it.toJson() }))
    }

    private fun JSONObject.toMedicineWithRules(): MedicineWithRules {
        val id = getLong("id")
        val medicine = Medicine(
            id = id,
            name = getString("name"),
            doseText = optString("doseText", ""),
            notes = optString("notes", ""),
            color = optInt("color", Medicine.DEFAULT_COLOR),
            active = optBoolean("active", true),
            activeSince = getLong("activeSince"),
            startDate = optStringOrNull("startDate")?.let(LocalDate::parse),
            endDate = optStringOrNull("endDate")?.let(LocalDate::parse),
            totalDoses = optIntOrNull("totalDoses"),
            preAlertMinutes = optIntOrNull("preAlertMinutes")?.coerceIn(GlobalSettings.PRE_ALERT_RANGE),
            keepRinging = if (has("keepRinging") && !isNull("keepRinging")) getBoolean("keepRinging") else null,
            alarmSound = optStringOrNull("alarmSound"),
            earlyWindowMinutes = optIntOrNull("earlyWindowMinutes")?.coerceIn(GlobalSettings.EARLY_WINDOW_RANGE),
            showInWidget = optBoolean("showInWidget", true),
            memo = optString("memo", ""),
            followsDose = optBoolean("followsDose", false),
            variableDose = optBoolean("variableDose", false),
            doseUnit = optStringOrNull("doseUnit")?.let(DoseUnit::valueOf),
            doseQuantity = optQuantityOrNull("doseQuantity"),
            allowFractions = optBoolean("allowFractions", false),
        )
        val rules = optJSONArray("rules")?.objects()?.map { it.toRule(id) }.orEmpty()
        return MedicineWithRules(medicine, rules)
    }

    private fun ScheduleRule.toJson() = JSONObject()
        .put("id", id)
        .put("kind", kind.name)
        .put("times", JSONArray(times.map { it.toString() }))
        .putOpt("intervalMinutes", intervalMinutes)
        .putOpt("anchor", anchor?.toString())
        .putOpt("windowStart", windowStart?.toString())
        .putOpt("windowEnd", windowEnd?.toString())
        .put(
            "days",
            JSONObject()
                .put("kind", days.kind.name)
                .put("weekdays", JSONArray(days.weekdays.sorted().map { it.name }))
                .put("everyNDays", days.everyNDays),
        )

    /** A rule nested in a medicine belongs to it, whatever the file says. */
    private fun JSONObject.toRule(medicineId: Long): ScheduleRule {
        val days = optJSONObject("days")
        return ScheduleRule(
            id = getLong("id"),
            medicineId = medicineId,
            kind = RuleKind.valueOf(getString("kind")),
            times = optJSONArray("times")?.strings()?.map(LocalTime::parse).orEmpty(),
            intervalMinutes = optIntOrNull("intervalMinutes"),
            anchor = optStringOrNull("anchor")?.let(LocalTime::parse),
            windowStart = optStringOrNull("windowStart")?.let(LocalTime::parse),
            windowEnd = optStringOrNull("windowEnd")?.let(LocalTime::parse),
            days = if (days == null) {
                DayFilter.EVERY_DAY
            } else {
                DayFilter(
                    kind = DayFilterKind.valueOf(days.optString("kind", DayFilterKind.EVERY_DAY.name)),
                    weekdays = days.optJSONArray("weekdays")?.strings()?.map(DayOfWeek::valueOf)?.toSet().orEmpty(),
                    everyNDays = days.optInt("everyNDays", 1).coerceAtLeast(1),
                )
            },
        )
    }

    // --- history

    private fun DoseEvent.toJson() = JSONObject()
        .put("id", id)
        .put("medicineId", medicineId)
        .put("status", status.name)
        .putOpt("dueAt", dueAt)
        .putOpt("takenAt", takenAt)
        .putOpt("nextDueAt", nextDueAt)
        .putOpt("intervalMinutes", intervalMinutes)
        .put("startsSession", startsSession)
        .putOpt("shiftMinutes", shiftMinutes)
        .putOpt("amount", amount)
        .putOpt("quantity", quantity)
        .putOpt("unit", unit?.name)

    private fun JSONObject.toDoseEvent() = DoseEvent(
        id = getLong("id"),
        medicineId = getLong("medicineId"),
        status = DoseStatus.valueOf(getString("status")),
        dueAt = optLongOrNull("dueAt"),
        takenAt = optLongOrNull("takenAt"),
        nextDueAt = optLongOrNull("nextDueAt"),
        intervalMinutes = optIntOrNull("intervalMinutes"),
        startsSession = optBoolean("startsSession", false),
        shiftMinutes = optIntOrNull("shiftMinutes"),
        amount = optStringOrNull("amount"),
        quantity = optQuantityOrNull("quantity"),
        unit = optStringOrNull("unit")?.let(DoseUnit::valueOf),
    )

    // --- org.json helpers (its opt* return 0 or "" for missing values, not null)

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }

    private fun JSONArray.ints(): List<Int> = (0 until length()).map { getInt(it) }

    private fun JSONObject.optStringOrNull(name: String): String? = if (has(name) && !isNull(name)) getString(name) else null

    private fun JSONObject.optIntOrNull(name: String): Int? = if (has(name) && !isNull(name)) getInt(name) else null

    private fun JSONObject.optQuantityOrNull(name: String): Double? {
        val value = if (has(name) && !isNull(name)) getDouble(name) else return null
        require(value > 0 && value.isFinite()) { "bad $name" }
        return value
    }

    private fun JSONObject.optLongOrNull(name: String): Long? = if (has(name) && !isNull(name)) getLong(name) else null
}

/** Reads and replaces the whole database for a [Backup], each in one transaction. */
@Dao
abstract class BackupDao {
    @Query("SELECT * FROM medicines ORDER BY id")
    protected abstract suspend fun medicines(): List<Medicine>

    @Query("SELECT * FROM schedule_rules ORDER BY id")
    protected abstract suspend fun rules(): List<ScheduleRule>

    @Query("SELECT * FROM dose_events ORDER BY id")
    protected abstract suspend fun doses(): List<DoseEvent>

    @Query("DELETE FROM dose_events")
    protected abstract suspend fun deleteDoses()

    @Query("DELETE FROM schedule_rules")
    protected abstract suspend fun deleteRules()

    @Query("DELETE FROM medicines")
    protected abstract suspend fun deleteMedicines()

    @Insert
    protected abstract suspend fun insertMedicines(medicines: List<Medicine>)

    @Insert
    protected abstract suspend fun insertRules(rules: List<ScheduleRule>)

    @Insert
    protected abstract suspend fun insertDoses(doses: List<DoseEvent>)

    /** Medicines with their rules, and the whole history, as one consistent snapshot. */
    @Transaction
    open suspend fun snapshot(): Pair<List<MedicineWithRules>, List<DoseEvent>> {
        val byMedicine = rules().groupBy { it.medicineId }
        val medicines = medicines().map { MedicineWithRules(it, byMedicine[it.id].orEmpty()) }
        return medicines to doses()
    }

    /** Replaces every medicine, rule and dose with [medicines] and [doses], keeping their ids. */
    @Transaction
    open suspend fun replaceAll(medicines: List<MedicineWithRules>, doses: List<DoseEvent>) {
        deleteDoses()
        deleteRules()
        deleteMedicines()
        insertMedicines(medicines.map { it.medicine })
        insertRules(medicines.flatMap { it.rules })
        insertDoses(doses)
    }
}
