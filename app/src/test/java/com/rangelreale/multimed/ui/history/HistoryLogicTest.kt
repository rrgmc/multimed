package com.rangelreale.multimed.ui.history

import com.rangelreale.multimed.data.DoseAmount
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.reminder.HOUR
import com.rangelreale.multimed.reminder.MIN
import com.rangelreale.multimed.reminder.NY
import com.rangelreale.multimed.reminder.at
import com.rangelreale.multimed.reminder.medicine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class HistoryLogicTest {
    private val medicines = mapOf(1L to medicine(1), 2L to medicine(2))

    private fun taken(id: Long, takenAt: Long, dueAt: Long? = null, medicineId: Long = 1, startsSession: Boolean = false, amount: String? = null) =
        DoseEvent(id = id, medicineId = medicineId, status = DoseStatus.TAKEN, dueAt = dueAt, takenAt = takenAt, startsSession = startsSession, amount = amount)

    private fun missed(id: Long, dueAt: Long, medicineId: Long = 1) =
        DoseEvent(id = id, medicineId = medicineId, status = DoseStatus.MISSED, dueAt = dueAt)

    private fun skipped(id: Long, dueAt: Long, medicineId: Long = 1) =
        DoseEvent(id = id, medicineId = medicineId, status = DoseStatus.SKIPPED, dueAt = dueAt)

    @Test
    fun kindsAndTimes() {
        val entries = HistoryLogic.entries(
            listOf(
                taken(1, at(3, 10, 8, 5), dueAt = at(3, 10, 8)),
                taken(2, at(3, 10, 10)),
                skipped(3, at(3, 10, 14)),
                missed(4, at(3, 10, 20)),
                taken(5, at(3, 11, 8), dueAt = at(3, 11, 8)),
            ),
            medicines,
        )
        assertEquals(listOf(5L, 4L, 3L, 2L, 1L), entries.map { it.event.id })
        assertEquals(listOf(EntryKind.TAKEN, EntryKind.MISSED, EntryKind.SKIPPED, EntryKind.EXTRA, EntryKind.TAKEN), entries.map { it.kind })
        assertEquals(at(3, 10, 20), entries[1].time)
        // The planned time shows only when it differs from the taken time.
        assertEquals(at(3, 10, 8), entries[4].plannedDueAt)
        assertNull(entries[0].plannedDueAt)
        assertNull(entries[1].plannedDueAt)
    }

    @Test
    fun anUnscheduledDoseOfAMedicineTakenOnDemandIsNotExtra() {
        val events = listOf(taken(1, at(3, 10, 8)), taken(2, at(3, 10, 9), medicineId = 2))
        val entries = HistoryLogic.entries(events, medicines, onDemand = setOf(2L)).associateBy { it.event.id }
        assertEquals(EntryKind.EXTRA, entries.getValue(1).kind)
        assertEquals(EntryKind.TAKEN, entries.getValue(2).kind)
    }

    @Test
    fun theDoseShownIsTheAmountTakenElseTheMedicineDose() {
        val withDose = mapOf(1L to medicine(1).copy(doseText = "1 pill"), 2L to medicine(2))
        val entries = HistoryLogic.entries(
            listOf(taken(1, at(3, 10, 8)), taken(2, at(3, 10, 9), amount = "2 pills"), taken(3, at(3, 10, 10), medicineId = 2)),
            withDose,
        ).associateBy { it.event.id }
        assertEquals(DoseAmount.Text("1 pill"), entries.getValue(1).dose)
        assertEquals(DoseAmount.Text("2 pills"), entries.getValue(2).dose)
        assertNull(entries.getValue(3).dose)
    }

    @Test
    fun timeSincePreviousCountsTakenDosesOfTheSameMedicine() {
        val entries = HistoryLogic.entries(
            listOf(
                taken(1, at(3, 10, 8)),
                taken(2, at(3, 10, 9), medicineId = 2),
                missed(3, at(3, 10, 12)),
                taken(4, at(3, 10, 14, 30)),
                taken(5, at(3, 10, 20), startsSession = true),
                taken(6, at(3, 10, 21, 15)),
            ),
            medicines,
        ).associateBy { it.event.id }
        assertNull(entries.getValue(1).sincePrevious)
        assertNull(entries.getValue(2).sincePrevious)
        assertNull(entries.getValue(3).sincePrevious)
        assertEquals(6 * HOUR + 30 * MIN, entries.getValue(4).sincePrevious)
        // Across a stop the gap means nothing.
        assertNull(entries.getValue(5).sincePrevious)
        assertEquals(HOUR + 15 * MIN, entries.getValue(6).sincePrevious)
    }

    @Test
    fun filterKeepsTheGapsOfTheMedicine() {
        val events = listOf(taken(1, at(3, 10, 8)), taken(2, at(3, 10, 9), medicineId = 2), taken(3, at(3, 10, 12)))
        val entries = HistoryLogic.entries(events, medicines, medicineId = 1)
        assertEquals(listOf(3L, 1L), entries.map { it.event.id })
        assertEquals(4 * HOUR, entries.first().sincePrevious)
        // Unknown medicines are left out.
        assertEquals(listOf(1L, 3L), HistoryLogic.entries(events, mapOf(1L to medicine(1))).map { it.event.id }.sorted())
    }

    @Test
    fun groupedByLocalDayNewestFirst() {
        val entries = HistoryLogic.entries(
            listOf(taken(1, at(3, 9, 23, 30)), taken(2, at(3, 10, 0, 30)), taken(3, at(3, 10, 8))),
            medicines,
        )
        val days = HistoryLogic.byDay(entries, NY)
        assertEquals(listOf(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 9)), days.map { it.date })
        assertEquals(listOf(3L, 2L), days[0].entries.map { it.event.id })
        assertEquals(listOf(1L), days[1].entries.map { it.event.id })
    }

    @Test
    fun dayLabels() {
        val today = LocalDate.of(2026, 3, 10)
        assertEquals(DayLabel.TODAY, HistoryLogic.dayLabel(today, today))
        assertEquals(DayLabel.YESTERDAY, HistoryLogic.dayLabel(today.minusDays(1), today))
        assertEquals(DayLabel.DATE, HistoryLogic.dayLabel(today.minusDays(2), today))
    }

    @Test
    fun actionsPerStatus() {
        val now = at(3, 10, 12)
        assertEquals(
            listOf(EntryAction.CHANGE_TIME, EntryAction.MARK_SKIPPED, EntryAction.MARK_MISSED, EntryAction.DELETE),
            HistoryLogic.actions(taken(1, at(3, 10, 8), dueAt = at(3, 10, 8)), now),
        )
        // Taken early for a dose still ahead: it cannot be missed yet.
        assertEquals(
            listOf(EntryAction.CHANGE_TIME, EntryAction.MARK_SKIPPED, EntryAction.DELETE),
            HistoryLogic.actions(taken(1, at(3, 10, 11), dueAt = at(3, 10, 14)), now),
        )
        assertEquals(listOf(EntryAction.CHANGE_TIME, EntryAction.DELETE), HistoryLogic.actions(taken(1, at(3, 10, 8)), now))
        assertEquals(
            listOf(EntryAction.MARK_TAKEN, EntryAction.MARK_MISSED, EntryAction.DELETE),
            HistoryLogic.actions(skipped(1, at(3, 10, 8)), now),
        )
        assertEquals(listOf(EntryAction.MARK_TAKEN, EntryAction.MARK_SKIPPED), HistoryLogic.actions(missed(1, at(3, 10, 8)), now))
    }

    @Test
    fun aTakenDoseOfAVariableDoseCanChangeItsAmount() {
        val now = at(3, 10, 12)
        assertEquals(
            listOf(EntryAction.CHANGE_TIME, EntryAction.CHANGE_DOSE, EntryAction.DELETE),
            HistoryLogic.actions(taken(1, at(3, 10, 8)), now, variableDose = true),
        )
        // An amount given before the medicine stopped varying can still be corrected.
        assertEquals(
            listOf(EntryAction.CHANGE_TIME, EntryAction.CHANGE_DOSE, EntryAction.DELETE),
            HistoryLogic.actions(taken(1, at(3, 10, 8), amount = "2"), now),
        )
        assertEquals(
            listOf(EntryAction.MARK_TAKEN, EntryAction.MARK_MISSED, EntryAction.DELETE),
            HistoryLogic.actions(skipped(1, at(3, 10, 8)), now, variableDose = true),
        )
    }
}
