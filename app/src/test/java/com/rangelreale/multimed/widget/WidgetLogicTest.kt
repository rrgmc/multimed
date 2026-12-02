package com.rangelreale.multimed.widget

import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.reminder.MIN
import com.rangelreale.multimed.reminder.NY
import com.rangelreale.multimed.reminder.at
import com.rangelreale.multimed.reminder.medicine
import com.rangelreale.multimed.reminder.t
import com.rangelreale.multimed.ui.home.HomeRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetLogicTest {
    private val now = at(3, 10, 12)

    /** A medicine active since an hour ago, due daily at [hour]:[minute]. */
    private fun daily(id: Long, hour: Int, minute: Int = 0, active: Boolean = true) =
        MedicineWithRules(medicine(id, activeSince = now - 60 * MIN, active = active), listOf(ScheduleRule.timesOfDay(id, listOf(t(hour, minute)))))

    private fun build(
        medicines: List<MedicineWithRules>,
        states: Map<Long, MedicineAlertState> = emptyMap(),
        at: Long = now,
    ) = WidgetLogic.build(medicines, emptyList(), GlobalSettings(), states, at, NY)

    /** 11:50 (10 minutes late), 12:10 (in 10 minutes) and 14:00. */
    private val three = listOf(daily(3, 14), daily(2, 12, 10), daily(1, 11, 50))

    @Test
    fun listsHomesDosesOverdueFirst() {
        val rows = build(three).rows
        assertEquals(listOf(1L, 2L, 3L), rows.take(3).map { it.medicine.id })
        assertEquals(listOf(true, false, false), rows.take(3).map { it.overdue })
        assertEquals(at(3, 10, 11, 50), rows[0].dueAt)
        // The next 24 hours: tomorrow's 11:50 comes last.
        assertEquals(at(3, 11, 11, 50), rows.last().dueAt)
    }

    @Test
    fun labelsCountDownAndShowLateDoses() {
        val rows = build(three).rows
        assertEquals(DoseLabel.Late("10m"), WidgetLogic.label(rows[0], now))
        // Heads-up 10 min by default: red from 15 minutes before.
        assertEquals(DoseLabel.In("10m", urgent = true), WidgetLogic.label(rows[1], now))
        assertEquals(DoseLabel.In("2h", urgent = false), WidgetLogic.label(rows[2], now))
        assertEquals(DoseLabel.In("16m", urgent = false), WidgetLogic.label(rows[1], now - 6 * MIN))
        assertEquals(DoseLabel.DueNow, WidgetLogic.label(rows[1], at(3, 10, 12, 10) + 30_000))
        assertEquals(DoseLabel.Late("1m"), WidgetLogic.label(rows[1], at(3, 10, 12, 11)))
    }

    @Test
    fun snoozedDoseShowsItsSnoozeTime() {
        val until = now + 5 * MIN
        val state = MedicineAlertState(snoozedDueAt = at(3, 10, 11, 50), snoozedUntil = until)
        val first = build(three, mapOf(1L to state)).rows.first()
        assertEquals(1L, first.medicine.id)
        assertEquals(until, first.snoozedUntil)
        assertEquals(DoseLabel.Snoozed(until), WidgetLogic.label(first, now))
    }

    @Test
    fun stoppedMedicinesAreNotListed() {
        val rows = build(three, mapOf(3L to MedicineAlertState(stoppedAt = now - MIN))).rows
        assertEquals(listOf(1L, 2L), rows.map { it.medicine.id }.distinct())
    }

    @Test
    fun medicinesHiddenFromTheWidgetAreNotListed() {
        val hidden = three.map { if (it.medicine.id == 1L) it.copy(medicine = it.medicine.copy(showInWidget = false)) else it }
        val state = build(hidden)
        // The overdue 11:50 dose and its next one are left out; the others keep Home's order.
        assertEquals(listOf(2L, 3L), state.rows.map { it.medicine.id }.distinct())
        assertEquals(false, state.rows.first().overdue)

        val allHidden = build(hidden.map { it.copy(medicine = it.medicine.copy(showInWidget = false)) })
        assertEquals(WidgetEmpty.NOTHING_SCHEDULED, allHidden.empty)
    }

    @Test
    fun emptyStates() {
        assertEquals(WidgetEmpty.NO_MEDICINES, build(emptyList()).empty)
        assertEquals(WidgetEmpty.NOTHING_SCHEDULED, build(listOf(daily(1, 9, active = false))).empty)
        assertNull(build(three).empty)
    }

    @Test
    fun rowsFitTheWidgetSize() {
        assertEquals(1, WidgetLogic.rowsThatFit(40f))
        assertEquals(1, WidgetLogic.rowsThatFit(99f))
        assertEquals(3, WidgetLogic.rowsThatFit(110f))
        assertEquals(6, WidgetLogic.rowsThatFit(180f))
        assertEquals(WidgetLogic.MAX_ROWS, WidgetLogic.rowsThatFit(260f))
        assertEquals(WidgetLogic.MAX_ROWS, WidgetLogic.rowsThatFit(2000f))
        val state = build(three)
        assertEquals(1, WidgetLogic.visibleRows(state, 40f).size)
        assertEquals(3, WidgetLogic.visibleRows(state, 110f).size)
        assertEquals(state.rows, WidgetLogic.visibleRows(state, 180f))
    }

    @Test
    fun refreshesAtTheNextMinuteOrWhenTheCountdownChanges() {
        val row = HomeRow(medicine(1), at(3, 10, 12, 10), overdue = false, preAlertMinutes = 10)
        val state = WidgetState(now, NY, hasMedicines = true, rows = listOf(row))
        assertEquals(now + MIN, WidgetLogic.nextRefresh(state, now))
        assertEquals(now + MIN, WidgetLogic.nextRefresh(state, now + 30_000))
        // A due time off the minute (an AfterDose dose): its countdown changes first.
        val odd = state.copy(rows = listOf(row.copy(dueAt = at(3, 10, 12, 10) + 20_000)))
        assertEquals(now + 20_000, WidgetLogic.nextRefresh(odd, now))
        // Late: "1m late" turns into "2m late" a whole minute after the due time.
        val late = state.copy(rows = listOf(row.copy(dueAt = now - 90_000, overdue = true)))
        assertEquals(now + 30_000, WidgetLogic.nextRefresh(late, now))
        // Nothing scheduled still ticks (a stopped medicine resumes the next day) ...
        assertEquals(now + MIN, WidgetLogic.nextRefresh(state.copy(rows = emptyList()), now))
        // ... but without medicines only a state change can show something.
        assertNull(WidgetLogic.nextRefresh(WidgetState(now, NY, hasMedicines = false, rows = emptyList()), now))
    }
}
