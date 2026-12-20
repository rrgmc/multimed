package com.rangelreale.multimed.widget

import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.RuleKind
import com.rangelreale.multimed.reminder.ActiveDose
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.home.HomeState
import com.rangelreale.multimed.ui.home.HomeViewModel
import java.time.ZoneId

/** Where a single medicine stands, as its widget shows it. */
sealed interface MedicineWidgetStatus {
    /** The chosen medicine was deleted: the widget asks for another one. */
    data object Removed : MedicineWidgetStatus

    /** The course ended or the medicine was turned off. */
    data object Inactive : MedicineWidgetStatus

    /** Active but nothing scheduled: an AfterDose medicine waiting to be started (or skipped). */
    data object NotStarted : MedicineWidgetStatus

    /** A dose due now or overdue ([label]: due now, late or snoozed). */
    data class Due(val dueAt: Long, val label: DoseLabel) : MedicineWidgetStatus

    /** The next dose, not due yet ([label]: its countdown, or snoozed when postponed). */
    data class Next(val dueAt: Long, val label: DoseLabel) : MedicineWidgetStatus

    /**
     * Stopped for today. AfterDose: [effectEndsAt] is the planned next dose (null if none), and it
     * stays stopped until a dose is logged. Fixed rules: it resumes at [resumesAt].
     */
    data class Stopped(val effectEndsAt: Long?, val resumesAt: Long?) : MedicineWidgetStatus
}

/**
 * The widget of one medicine at [now] in [zone]: its [status], whether it is an AfterDose medicine
 * ([afterDose]: the next dose is chosen when one is taken), its last dose ([lastTakenAt]), the
 * course ([takenCount] of [Medicine.totalDoses]) and, for AfterDose, how much of the time between
 * the last dose and the planned next one has passed ([progress], 0..1) and, when its doses
 * overlap, every dose still in effect ([overlapping], oldest first).
 */
data class MedicineWidgetState(
    val now: Long,
    val zone: ZoneId,
    val medicine: Medicine?,
    val status: MedicineWidgetStatus,
    val afterDose: Boolean = false,
    val lastTakenAt: Long? = null,
    val takenCount: Int = 0,
    val progress: Float? = null,
    val overlapping: List<ActiveDose> = emptyList(),
) {
    /** Tapping the widget logs a dose: one is due, or the medicine waits to be started. */
    val takeOnTap: Boolean
        get() = status is MedicineWidgetStatus.Due || status == MedicineWidgetStatus.NotStarted
}

/** The widget's layout for its size: more details as it grows. */
enum class MedicineLayout {
    /** One cell wide: name and the main value (countdown, late, Start) stacked. */
    TINY,

    /** One row: name and its status line. */
    COMPACT,

    /** Name, big status, next time, last dose and the AfterDose progress bar. */
    MEDIUM,

    /** As [MEDIUM], plus the course and a Take / Start button. */
    LARGE,
}

/** The per-medicine widget's pure logic: its state, layout by size and next refresh. */
object MedicineWidgetLogic {
    /** Narrower than this (one cell), the [MedicineLayout.TINY] layout. */
    const val TINY_MAX_WIDTH_DP = 100

    /** From this height, the [MedicineLayout.MEDIUM] layout (below: one row). */
    const val MEDIUM_MIN_HEIGHT_DP = 100

    /** From this height, the [MedicineLayout.LARGE] layout. */
    const val LARGE_MIN_HEIGHT_DP = 170

    /** At most this many overlapping doses get a line each on [MedicineLayout.LARGE]; more share one. */
    const val MAX_DOSE_LINES = 3

    fun layout(widthDp: Float, heightDp: Float): MedicineLayout = when {
        widthDp < TINY_MAX_WIDTH_DP -> MedicineLayout.TINY
        heightDp < MEDIUM_MIN_HEIGHT_DP -> MedicineLayout.COMPACT
        heightDp < LARGE_MIN_HEIGHT_DP -> MedicineLayout.MEDIUM
        else -> MedicineLayout.LARGE
    }

    /** The state of the widget of [medicineId], from the same inputs and logic as Home. */
    fun build(
        medicineId: Long,
        medicines: List<MedicineWithRules>,
        events: List<DoseEvent>,
        settings: GlobalSettings,
        alertStates: Map<Long, MedicineAlertState>,
        now: Long,
        zone: ZoneId,
    ): MedicineWidgetState {
        val home = HomeViewModel.buildState(medicines, events, settings, alertStates, emptyMap(), now, zone)
        return fromHome(medicineId, home, medicines, events, zone)
    }

    /** The state of [medicineId]'s widget from Home's [home] state, built from [medicines] and [events]. */
    fun fromHome(
        medicineId: Long,
        home: HomeState,
        medicines: List<MedicineWithRules>,
        events: List<DoseEvent>,
        zone: ZoneId,
    ): MedicineWidgetState {
        val now = home.now
        val item = medicines.firstOrNull { it.medicine.id == medicineId }
            ?: return MedicineWidgetState(now, zone, null, MedicineWidgetStatus.Removed)
        val medicine = item.medicine
        val afterDose = item.rules.any { it.kind == RuleKind.AFTER_DOSE }
        val lastTakenAt = home.lastTakenAt[medicineId]
            ?: events.filter { it.medicineId == medicineId && it.status == DoseStatus.TAKEN }.mapNotNull { it.takenAt }.maxOrNull()
        val takenCount = events.count { it.medicineId == medicineId && it.status == DoseStatus.TAKEN }
        val stopped = home.stopped.firstOrNull { it.medicine.id == medicineId }
        val due = home.overdue.firstOrNull { it.medicine.id == medicineId }
        val next = home.upcoming.firstOrNull { it.medicine.id == medicineId }
        val status = when {
            !medicine.active -> MedicineWidgetStatus.Inactive
            stopped != null -> MedicineWidgetStatus.Stopped(stopped.effectEndsAt.takeIf { stopped.afterDose }, stopped.nextDueAt.takeIf { !stopped.afterDose })
            due != null -> MedicineWidgetStatus.Due(due.dueAt, WidgetLogic.label(due, now))
            next != null -> MedicineWidgetStatus.Next(next.dueAt, WidgetLogic.label(next, now))
            else -> MedicineWidgetStatus.NotStarted
        }
        val progress = if (afterDose) {
            val planned = home.nextReminders[medicineId]
            val target = when (status) {
                is MedicineWidgetStatus.Next -> planned?.plannedAt
                is MedicineWidgetStatus.Stopped -> status.effectEndsAt
                else -> null
            }
            progress(planned?.lastTakenAt ?: lastTakenAt, target, now)
        } else {
            null
        }
        return MedicineWidgetState(now, zone, medicine, status, afterDose, lastTakenAt, takenCount, progress, home.overlapping[medicineId].orEmpty())
    }

    /** Whether the overlapping doses get a line each on [layout] (else one line with when each ends). */
    fun doseLines(state: MedicineWidgetState, layout: MedicineLayout): Boolean =
        layout == MedicineLayout.LARGE && state.overlapping.size <= MAX_DOSE_LINES

    /** Whether the overlapping doses' lines already say when the next dose is due. */
    fun nextIsListed(state: MedicineWidgetState): Boolean =
        (state.status as? MedicineWidgetStatus.Next)?.let { next -> state.overlapping.any { it.endsAt == next.dueAt } } == true

    /** How much of [from]..[to] has passed at [now] (0..1), or null without a span. */
    fun progress(from: Long?, to: Long?, now: Long): Float? {
        if (from == null || to == null || to <= from) return null
        return ((now - from).toFloat() / (to - from)).coerceIn(0f, 1f)
    }

    /**
     * When the widget next needs redrawing: the next whole minute, or sooner when its countdown
     * ("in 1h 23m", rounded up) or "taken 2h ago" changes first. Null when removed (only a
     * change can show something).
     */
    fun nextRefresh(state: MedicineWidgetState): Long? {
        if (state.status == MedicineWidgetStatus.Removed) return null
        val now = state.now
        val minute = now + Countdown.untilNextMinute(now)
        val dueAt = when (val s = state.status) {
            is MedicineWidgetStatus.Due -> s.dueAt
            is MedicineWidgetStatus.Next -> s.dueAt
            else -> null
        }
        val countdown = dueAt?.let { now + Math.floorMod(it - now - 1, Countdown.MINUTE_MS) + 1 }
        val since = state.lastTakenAt?.let { now + Countdown.MINUTE_MS - Math.floorMod(now - it, Countdown.MINUTE_MS) }
        return listOfNotNull(minute, countdown, since).min()
    }
}
