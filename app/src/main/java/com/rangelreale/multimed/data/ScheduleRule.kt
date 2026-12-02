package com.rangelreale.multimed.data

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

enum class RuleKind {
    /** Fixed clock [ScheduleRule.times] on the days allowed by the day filter. */
    TIMES_OF_DAY,

    /**
     * Every [ScheduleRule.intervalMinutes] of wall-clock time from [ScheduleRule.anchor], for
     * 24 hours from the anchor of each day allowed by the day filter (the grid restarts at the
     * anchor every day), optionally limited to the daily window [ScheduleRule.windowStart] to
     * [ScheduleRule.windowEnd] (inclusive; a window may cross midnight).
     */
    INTERVAL,

    /**
     * tdtt style: the next dose is due when the latest logged dose said so
     * ([DoseEvent.nextDueAt]). [ScheduleRule.intervalMinutes] is the default duration offered.
     */
    AFTER_DOSE,
}

enum class DayFilterKind { EVERY_DAY, WEEKDAYS, EVERY_N_DAYS }

/**
 * Which days a rule applies to: every day, the given [weekdays], or every [everyNDays] days
 * counted from the medicine's start date.
 */
data class DayFilter(
    val kind: DayFilterKind = DayFilterKind.EVERY_DAY,
    val weekdays: Set<DayOfWeek> = emptySet(),
    val everyNDays: Int = 1,
) {
    /** Whether the rule applies on [day], with "every N days" counted from [anchor]. */
    fun allows(day: LocalDate, anchor: LocalDate): Boolean = when (kind) {
        DayFilterKind.EVERY_DAY -> true
        DayFilterKind.WEEKDAYS -> day.dayOfWeek in weekdays
        DayFilterKind.EVERY_N_DAYS ->
            Math.floorMod(ChronoUnit.DAYS.between(anchor, day), everyNDays.coerceAtLeast(1).toLong()) == 0L
    }

    companion object {
        val EVERY_DAY = DayFilter()

        fun weekdays(vararg days: DayOfWeek) = DayFilter(DayFilterKind.WEEKDAYS, weekdays = days.toSet())

        fun everyNDays(n: Int) = DayFilter(DayFilterKind.EVERY_N_DAYS, everyNDays = n)
    }
}

/**
 * One schedule rule of a medicine; the medicine's due times are the union of its rules'.
 * Only the columns of its [kind] are used (see [RuleKind]).
 */
@Entity(
    tableName = "schedule_rules",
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
data class ScheduleRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicineId: Long,
    val kind: RuleKind,
    val times: List<LocalTime> = emptyList(),
    val intervalMinutes: Int? = null,
    val anchor: LocalTime? = null,
    val windowStart: LocalTime? = null,
    val windowEnd: LocalTime? = null,
    @Embedded(prefix = "day_") val days: DayFilter = DayFilter.EVERY_DAY,
) {
    companion object {
        fun timesOfDay(
            medicineId: Long,
            times: List<LocalTime>,
            days: DayFilter = DayFilter.EVERY_DAY,
        ) = ScheduleRule(medicineId = medicineId, kind = RuleKind.TIMES_OF_DAY, times = times, days = days)

        fun interval(
            medicineId: Long,
            everyMinutes: Int,
            anchor: LocalTime,
            windowStart: LocalTime? = null,
            windowEnd: LocalTime? = null,
            days: DayFilter = DayFilter.EVERY_DAY,
        ) = ScheduleRule(
            medicineId = medicineId,
            kind = RuleKind.INTERVAL,
            intervalMinutes = everyMinutes,
            anchor = anchor,
            windowStart = windowStart,
            windowEnd = windowEnd,
            days = days,
        )

        fun afterDose(medicineId: Long, defaultMinutes: Int) =
            ScheduleRule(medicineId = medicineId, kind = RuleKind.AFTER_DOSE, intervalMinutes = defaultMinutes)
    }
}

@Dao
abstract class ScheduleRuleDao {
    @Insert
    abstract suspend fun insert(rule: ScheduleRule): Long

    @Insert
    abstract suspend fun insertAll(rules: List<ScheduleRule>)

    @Query("DELETE FROM schedule_rules WHERE medicineId = :medicineId")
    abstract suspend fun deleteForMedicine(medicineId: Long)

    @Query("SELECT * FROM schedule_rules WHERE medicineId = :medicineId ORDER BY id")
    abstract suspend fun forMedicine(medicineId: Long): List<ScheduleRule>

    @Query("SELECT * FROM schedule_rules WHERE medicineId = :medicineId ORDER BY id")
    abstract fun observeForMedicine(medicineId: Long): Flow<List<ScheduleRule>>

    /** Replaces every rule of a medicine (the edit screen saves the whole list). */
    @Transaction
    open suspend fun replaceForMedicine(medicineId: Long, rules: List<ScheduleRule>) {
        deleteForMedicine(medicineId)
        insertAll(rules.map { it.copy(id = 0, medicineId = medicineId) })
    }
}
