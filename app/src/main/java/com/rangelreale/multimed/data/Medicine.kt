package com.rangelreale.multimed.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/**
 * A medicine and its alert overrides. Its schedule is the union of its [ScheduleRule]s.
 *
 * @param color ARGB color shown next to the medicine.
 * @param active false once the course ended or the user turned it off: no occurrences at all.
 * @param activeSince epoch millis since which the schedule applies: occurrences at or before it
 * are never pending nor missed. Set when the medicine is created and when it is reactivated.
 * @param startDate first local date doses are due, or null to start right away. Also the day
 * "every N days" filters count from (falling back to the local date of [activeSince]).
 * @param endDate last local date doses are due; the course ends after it.
 * @param totalDoses the course ends once this many doses were taken.
 *
 * The alert overrides are null to use the global setting (see [resolveAlertSettings]). The repeat
 * interval, vibration and volume boost are global only and have no override here.
 * [alarmSound] is a sound URI, or [SYSTEM_DEFAULT_SOUND] for the system default alarm sound.
 *
 * @param showInWidget false to leave the medicine's doses out of the home-screen widget (Home
 * still lists them).
 * @param notes short text shown with the medicine, also on the alarm screen.
 * @param memo longer free text kept for the record; shown only in the editor.
 * @param followsDose *Follow the time I take it*: the fixed rules' times are the usual times,
 * moved by one offset derived from the latest taken dose (see `ScheduleLogic.currentShift`).
 * @param variableDose the amount changes from dose to dose: logging a dose asks for it (optional),
 * kept in the [DoseEvent].
 * @param doseUnit the *dose type*: what the dose is counted or measured in, or null for the free
 * text of [doseText]. [doseText] is kept, and shown while there is no [doseQuantity].
 * @param doseQuantity the usual dose in [doseUnit]s (see [usualDose]), null when not given.
 * @param allowFractions a counted [doseUnit] can be split: half a pill, one and a half.
 */
@Entity(tableName = "medicines")
data class Medicine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val doseText: String = "",
    val notes: String = "",
    val color: Int = DEFAULT_COLOR,
    val active: Boolean = true,
    val activeSince: Long,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val totalDoses: Int? = null,
    val preAlertMinutes: Int? = null,
    val keepRinging: Boolean? = null,
    val alarmSound: String? = null,
    val earlyWindowMinutes: Int? = null,
    @ColumnInfo(defaultValue = "1") val showInWidget: Boolean = true,
    @ColumnInfo(defaultValue = "") val memo: String = "",
    @ColumnInfo(defaultValue = "0") val followsDose: Boolean = false,
    @ColumnInfo(defaultValue = "0") val variableDose: Boolean = false,
    val doseUnit: DoseUnit? = null,
    val doseQuantity: Double? = null,
    @ColumnInfo(defaultValue = "0") val allowFractions: Boolean = false,
) {
    companion object {
        const val DEFAULT_COLOR = 0xFF3F51B5.toInt()

        /** [alarmSound] override meaning "system default alarm sound" (null means "use global"). */
        const val SYSTEM_DEFAULT_SOUND = ""
    }
}

/** A medicine with all its schedule rules. */
data class MedicineWithRules(
    @Embedded val medicine: Medicine,
    @Relation(parentColumn = "id", entityColumn = "medicineId")
    val rules: List<ScheduleRule>,
)

@Dao
interface MedicineDao {
    @Insert
    suspend fun insert(medicine: Medicine): Long

    @Update
    suspend fun update(medicine: Medicine)

    @Query("DELETE FROM medicines WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM medicines WHERE id = :id")
    suspend fun get(id: Long): Medicine?

    @Query("SELECT * FROM medicines ORDER BY name COLLATE NOCASE")
    suspend fun all(): List<Medicine>

    @Query("SELECT * FROM medicines ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<Medicine>>

    @Transaction
    @Query("SELECT * FROM medicines ORDER BY name COLLATE NOCASE")
    fun observeAllWithRules(): Flow<List<MedicineWithRules>>

    @Transaction
    @Query("SELECT * FROM medicines ORDER BY name COLLATE NOCASE")
    suspend fun allWithRules(): List<MedicineWithRules>

    @Transaction
    @Query("SELECT * FROM medicines WHERE id = :id")
    suspend fun getWithRules(id: Long): MedicineWithRules?

    /**
     * Turns a medicine on or off. Reactivating passes the current time as [activeSince] so
     * occurrences from while it was off never count as missed.
     */
    @Query("UPDATE medicines SET active = :active, activeSince = :activeSince WHERE id = :id")
    suspend fun setActive(id: Long, active: Boolean, activeSince: Long)

    /** Deactivates a medicine whose course ended, keeping its [Medicine.activeSince]. */
    @Query("UPDATE medicines SET active = 0 WHERE id = :id")
    suspend fun deactivate(id: Long)
}
