package com.rangelreale.multimed.ui.history

import com.rangelreale.multimed.data.DoseAmount
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.taken
import com.rangelreale.multimed.data.time
import com.rangelreale.multimed.data.usualDose
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What a history row says happened. */
enum class EntryKind { TAKEN, SKIPPED, MISSED, EXTRA }

/**
 * A row of the History list.
 *
 * @param time taken time for a taken dose, due time for a skipped or missed one.
 * @param plannedDueAt the due time a taken dose answered, when it differs from [time] by a
 * minute or more (shown as "due 8:00 AM").
 * @param sincePrevious taken doses: millis since the previous taken dose of the same medicine,
 * or null for the first one and the first after a stop.
 * @param dose the amount taken when one was given (variable dose), else the medicine's usual
 * dose; null when neither.
 */
data class HistoryEntry(
    val event: DoseEvent,
    val medicine: Medicine,
    val kind: EntryKind,
    val time: Long,
    val plannedDueAt: Long?,
    val sincePrevious: Long?,
    val dose: DoseAmount? = null,
)

/** The entries of one local day, newest first. */
data class HistoryDay(val date: LocalDate, val entries: List<HistoryEntry>)

/** How a day header reads. */
enum class DayLabel { TODAY, YESTERDAY, DATE }

/** Pure parts of the History screen: rows, grouping and labels. */
object HistoryLogic {
    private const val MINUTE_MS = 60_000L

    /**
     * A taken dose that answered no due time is an extra one, except for a medicine taken on
     * demand ([onDemand]: no fixed rule, only AfterDose or none), where that is the usual way.
     */
    fun kind(event: DoseEvent, onDemand: Boolean = false): EntryKind = when (event.status) {
        DoseStatus.TAKEN -> if (event.dueAt == null && !onDemand) EntryKind.EXTRA else EntryKind.TAKEN
        DoseStatus.SKIPPED -> EntryKind.SKIPPED
        DoseStatus.MISSED -> EntryKind.MISSED
    }

    /**
     * The rows of [events] (any order) whose medicine is known, newest first, for one medicine
     * ([medicineId]) or all (null). The time since the previous dose counts only taken doses of
     * the same medicine and is left out on a dose that starts a session. [onDemand] holds the
     * medicines taken on demand (see [kind]).
     */
    fun entries(
        events: List<DoseEvent>,
        medicines: Map<Long, Medicine>,
        medicineId: Long? = null,
        onDemand: Set<Long> = emptySet(),
    ): List<HistoryEntry> {
        val previousTaken = HashMap<Long, Long>()
        events.filter { it.status == DoseStatus.TAKEN }
            .groupBy { it.medicineId }
            .values
            .forEach { taken ->
                taken.sortedWith(compareBy<DoseEvent>({ it.time }, { it.id })).zipWithNext().forEach { (before, event) ->
                    previousTaken[event.id] = event.time - before.time
                }
            }
        return events
            .filter { medicineId == null || it.medicineId == medicineId }
            .mapNotNull { event ->
                val medicine = medicines[event.medicineId] ?: return@mapNotNull null
                val taken = event.status == DoseStatus.TAKEN
                HistoryEntry(
                    event = event,
                    medicine = medicine,
                    kind = kind(event, event.medicineId in onDemand),
                    time = event.time,
                    plannedDueAt = event.dueAt?.takeIf { taken && kotlin.math.abs(it - event.time) >= MINUTE_MS },
                    sincePrevious = if (taken && !event.startsSession) previousTaken[event.id] else null,
                    dose = event.taken ?: medicine.usualDose,
                )
            }
            .sortedWith(compareByDescending<HistoryEntry> { it.time }.thenByDescending { it.event.id })
    }

    /** [entries] (newest first) grouped by local day, newest day first. */
    fun byDay(entries: List<HistoryEntry>, zone: ZoneId): List<HistoryDay> =
        entries.groupBy { Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate() }
            .map { (date, list) -> HistoryDay(date, list) }

    fun dayLabel(date: LocalDate, today: LocalDate): DayLabel = when (date) {
        today -> DayLabel.TODAY
        today.minusDays(1) -> DayLabel.YESTERDAY
        else -> DayLabel.DATE
    }

    /**
     * The corrections offered for an entry. A taken dose of a medicine whose dose varies
     * ([variableDose]), or one with an amount, can change its amount.
     */
    fun actions(event: DoseEvent, now: Long, variableDose: Boolean = false): List<EntryAction> {
        val due = event.dueAt
        return when (event.status) {
            DoseStatus.TAKEN -> listOfNotNull(
                EntryAction.CHANGE_TIME,
                EntryAction.CHANGE_DOSE.takeIf { variableDose || event.taken != null },
                EntryAction.MARK_SKIPPED.takeIf { due != null },
                EntryAction.MARK_MISSED.takeIf { due != null && due <= now },
                EntryAction.DELETE,
            )
            DoseStatus.SKIPPED -> listOfNotNull(
                EntryAction.MARK_TAKEN,
                EntryAction.MARK_MISSED.takeIf { due != null && due <= now },
                EntryAction.DELETE,
            )
            // Deleting a missed dose would only record it missed again: correct it instead.
            DoseStatus.MISSED -> listOf(EntryAction.MARK_TAKEN, EntryAction.MARK_SKIPPED)
        }
    }
}

/** A correction offered on a history entry. */
enum class EntryAction { CHANGE_TIME, CHANGE_DOSE, MARK_TAKEN, MARK_SKIPPED, MARK_MISSED, DELETE }
