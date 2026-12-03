package com.rangelreale.multimed.widget

import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.home.HomeRow
import com.rangelreale.multimed.ui.home.HomeState
import com.rangelreale.multimed.ui.home.HomeViewModel
import java.time.ZoneId

/**
 * What the widget shows at [now] in [zone]: Home's doses in Home's order (overdue first, then
 * the next 24 hours and each active medicine's next dose). Stopped medicines and those with
 * [com.rangelreale.multimed.data.Medicine.showInWidget] off are not listed. The
 * zone is part of the state so a time-zone change redraws the times.
 */
data class WidgetState(val now: Long, val zone: ZoneId, val hasMedicines: Boolean, val rows: List<HomeRow>) {
    /** Why there is nothing to list, or null when there are rows. */
    val empty: WidgetEmpty?
        get() = when {
            rows.isNotEmpty() -> null
            hasMedicines -> WidgetEmpty.NOTHING_SCHEDULED
            else -> WidgetEmpty.NO_MEDICINES
        }
}

/**
 * What both widget kinds are built from, read once: [list] for the list widget, [medicine] for the
 * widget of one medicine.
 */
data class WidgetData(
    val medicines: List<MedicineWithRules>,
    val events: List<DoseEvent>,
    val settings: GlobalSettings,
    val alertStates: Map<Long, MedicineAlertState>,
    val now: Long,
    val zone: ZoneId,
) {
    private val home by lazy { HomeViewModel.buildState(medicines, events, settings, alertStates, emptyMap(), now, zone) }

    val list: WidgetState get() = WidgetLogic.fromHome(home, zone)

    /** The widget of [medicineId]; a medicine that no longer exists shows as removed. */
    fun medicine(medicineId: Long): MedicineWidgetState = MedicineWidgetLogic.fromHome(medicineId, home, medicines, events, zone)
}

enum class WidgetEmpty { NO_MEDICINES, NOTHING_SCHEDULED }

/** The first row's status line. */
sealed interface DoseLabel {
    /** "in 1h 23m", red when [urgent]. */
    data class In(val remaining: String, val urgent: Boolean) : DoseLabel

    /** "Due now" (less than a minute late). */
    data object DueNow : DoseLabel

    /** "5m late". */
    data class Late(val late: String) : DoseLabel

    /** An overdue dose snoozed until [until]. */
    data class Snoozed(val until: Long) : DoseLabel
}

/** The widget's pure logic: its rows, how many fit, the first row's label, the next refresh. */
object WidgetLogic {
    /** Below this height the widget shows one dose on a compact layout (2x1). */
    const val COMPACT_MAX_HEIGHT_DP = 100

    /** From this width the first dose's due time sits beside it; narrower, after its countdown. */
    const val WIDE_MIN_WIDTH_DP = 250

    /** Vertical padding plus the first row (name and its countdown line). */
    private const val FIRST_ROW_DP = 60

    /** Each further row. */
    private const val ROW_DP = 24

    /** At most this many doses (Glance columns hold at most ten children). */
    const val MAX_ROWS = 8

    /** Home's overdue and upcoming doses, without the medicines hidden from the widget. */
    fun fromHome(home: HomeState, zone: ZoneId): WidgetState =
        WidgetState(home.now, zone, home.hasMedicines, (home.overdue + home.upcoming).filter { it.medicine.showInWidget })

    /** The widget's state from the same inputs and logic as Home ([HomeViewModel.buildState]). */
    fun build(
        medicines: List<MedicineWithRules>,
        events: List<DoseEvent>,
        settings: GlobalSettings,
        alertStates: Map<Long, MedicineAlertState>,
        now: Long,
        zone: ZoneId,
    ): WidgetState = fromHome(HomeViewModel.buildState(medicines, events, settings, alertStates, emptyMap(), now, zone), zone)

    fun isCompact(heightDp: Float): Boolean = heightDp < COMPACT_MAX_HEIGHT_DP

    /** How many doses fit a widget [heightDp] tall: one when compact, then one per row height. */
    fun rowsThatFit(heightDp: Float): Int =
        if (isCompact(heightDp)) 1 else (1 + ((heightDp - FIRST_ROW_DP) / ROW_DP).toInt().coerceAtLeast(0)).coerceAtMost(MAX_ROWS)

    /** The rows to show on a widget [heightDp] tall. */
    fun visibleRows(state: WidgetState, heightDp: Float): List<HomeRow> = state.rows.take(rowsThatFit(heightDp))

    /** The status line of [row] at [now], as Home shows it. */
    fun label(row: HomeRow, now: Long): DoseLabel {
        val remaining = row.dueAt - now
        return when {
            row.snoozedUntil != null && row.snoozedUntil > now -> DoseLabel.Snoozed(row.snoozedUntil)
            remaining > 0 -> DoseLabel.In(Countdown.formatRemaining(remaining), Countdown.isUrgent(remaining, row.preAlertMinutes))
            -remaining < Countdown.MINUTE_MS -> DoseLabel.DueNow
            else -> DoseLabel.Late(Countdown.formatDuration(-remaining))
        }
    }

    /**
     * When the widget next needs redrawing: the next whole minute (due times, "Tomorrow" and
     * the 24-hour window move with the clock), or sooner when the first dose's countdown changes
     * first. Null when there are no medicines (only a state change can show something).
     */
    fun nextRefresh(state: WidgetState, now: Long): Long? {
        if (!state.hasMedicines) return null
        val minute = now + Countdown.untilNextMinute(now)
        val countdown = state.rows.firstOrNull()?.let { now + Math.floorMod(it.dueAt - now - 1, Countdown.MINUTE_MS) + 1 }
        return minOf(minute, countdown ?: minute)
    }
}
