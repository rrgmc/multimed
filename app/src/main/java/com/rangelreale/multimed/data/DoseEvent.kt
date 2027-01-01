package com.rangelreale.multimed.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

enum class DoseStatus { TAKEN, SKIPPED, MISSED }

/**
 * One entry of a medicine's history.
 *
 * @param dueAt epoch millis of the occurrence this event answers, or null for an unscheduled
 * (extra) dose. Occurrences at or before the latest [dueAt] of a medicine are never pending.
 * @param takenAt epoch millis the dose was taken (null when skipped or missed).
 * @param nextDueAt AfterDose rules: when the next dose is due, chosen when logging.
 * @param intervalMinutes AfterDose rules: the duration chosen for [nextDueAt], or null for an
 * explicit time; used to recompute [nextDueAt] when [takenAt] is edited.
 * @param startsSession true when logged while the medicine was stopped for today: the gap
 * since the previous dose is meaningless.
 * @param shiftMinutes the offset (wall-clock minutes) [dueAt] was computed with, for a medicine
 * that follows the time taken: its usual due time is [dueAt] minus it. Null when the medicine
 * did not follow the time taken, or for an AfterDose due time.
 * @param amount the amount taken as free text, for a medicine whose dose varies
 * ([Medicine.variableDose]) and has no dose type; null when not given (see [taken]).
 * @param quantity the amount taken in [unit]s, for one with a dose type; both null when not given.
 * @param unit the medicine's dose type when the dose was logged.
 */
@Entity(
    tableName = "dose_events",
    foreignKeys = [
        ForeignKey(
            entity = Medicine::class,
            parentColumns = ["id"],
            childColumns = ["medicineId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("medicineId")],
)
data class DoseEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicineId: Long,
    val status: DoseStatus,
    val dueAt: Long? = null,
    val takenAt: Long? = null,
    val nextDueAt: Long? = null,
    val intervalMinutes: Int? = null,
    @ColumnInfo(defaultValue = "0") val startsSession: Boolean = false,
    val shiftMinutes: Int? = null,
    val amount: String? = null,
    val quantity: Double? = null,
    val unit: DoseUnit? = null,
)

/** When the event happened, for ordering: taken time, else its due time. */
val DoseEvent.time: Long get() = takenAt ?: dueAt ?: 0L

@Dao
interface DoseEventDao {
    @Insert
    suspend fun insert(event: DoseEvent): Long

    @Insert
    suspend fun insertAll(events: List<DoseEvent>)

    @Update
    suspend fun update(event: DoseEvent)

    @Delete
    suspend fun delete(event: DoseEvent)

    @Query("SELECT * FROM dose_events ORDER BY COALESCE(takenAt, dueAt) DESC, id DESC")
    fun observeAll(): Flow<List<DoseEvent>>

    @Query("SELECT * FROM dose_events ORDER BY COALESCE(takenAt, dueAt) DESC, id DESC")
    suspend fun all(): List<DoseEvent>

    @Query(
        "SELECT * FROM dose_events WHERE medicineId = :medicineId " +
            "ORDER BY COALESCE(takenAt, dueAt) DESC, id DESC",
    )
    fun observeForMedicine(medicineId: Long): Flow<List<DoseEvent>>

    @Query(
        "SELECT * FROM dose_events WHERE medicineId = :medicineId " +
            "ORDER BY COALESCE(takenAt, dueAt) DESC, id DESC",
    )
    suspend fun forMedicine(medicineId: Long): List<DoseEvent>

    @Query("SELECT * FROM dose_events WHERE id = :id")
    suspend fun get(id: Long): DoseEvent?

    @Query("SELECT COUNT(*) FROM dose_events WHERE medicineId = :medicineId AND status = 'TAKEN'")
    suspend fun countTaken(medicineId: Long): Int
}
