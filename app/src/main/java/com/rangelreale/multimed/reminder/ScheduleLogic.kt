package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.AlertSettings
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.RuleKind
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.data.time
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.TreeSet

/** How the user chose the next reminder when logging a dose of an AfterDose medicine. */
sealed interface NextDose {
    /** Remind [minutes] after the dose was taken. */
    data class After(val minutes: Int) : NextDose

    /** Remind at a wall-clock time (the next occurrence of it). */
    data class At(val time: LocalTime) : NextDose
}

/** Everything the engine needs about one medicine. All times are epoch millis. */
data class MedicineInput(
    val medicine: Medicine,
    val rules: List<ScheduleRule>,
    /** The medicine's dose history, in any order. */
    val events: List<DoseEvent> = emptyList(),
    val alertState: MedicineAlertState = MedicineAlertState(),
    /** The medicine's resolved alert settings (see `resolveAlertSettings`). */
    val alert: AlertSettings = AlertSettings(),
)

/** One due occurrence of a medicine. */
data class DueDose(val medicineId: Long, val dueAt: Long)

/**
 * The state of one medicine at a given moment.
 *
 * @param pendingDueAt the latest occurrence that is due and unanswered (overdue), if any.
 * @param missedDueTimes earlier unanswered occurrences, ascending: the controller records each
 * as a [DoseStatus.MISSED] event (they were superseded by [pendingDueAt], or the course ended).
 * @param nextDueAt the first unanswered occurrence after now, honoring stop for today.
 * @param snoozedUntil when the pending dose rings again, if it was snoozed.
 * @param stopped stopped for today (some rule of it is still stopped).
 * @param resumesAt while fixed rules are stopped: start of the next local day.
 * @param effectEndsAt while an AfterDose medicine is stopped: its planned next dose.
 * @param courseEnded end date passed or total doses taken: the medicine should be deactivated.
 */
data class MedicineStatus(
    val medicineId: Long,
    val pendingDueAt: Long? = null,
    val missedDueTimes: List<Long> = emptyList(),
    val nextDueAt: Long? = null,
    val snoozedUntil: Long? = null,
    val stopped: Boolean = false,
    val resumesAt: Long? = null,
    val effectEndsAt: Long? = null,
    val courseEnded: Boolean = false,
)

/** A row of the Home list. */
data class UpcomingDose(
    val medicineId: Long,
    val dueAt: Long,
    val overdue: Boolean,
    val snoozedUntil: Long? = null,
)

/** The next alarm: it fires at [triggerAt] and rings for every dose in [doses]. */
data class AlarmPlan(val triggerAt: Long, val doses: List<DueDose>)

/** The next heads-up banner: shown at [showAt] for every dose in [doses]. */
data class HeadsUpPlan(val showAt: Long, val doses: List<DueDose>)

enum class MatchKind {
    /** The dose answers the pending (due or overdue) occurrence. */
    DUE,

    /** Taken within the early window before the next fixed occurrence, which it satisfies. */
    EARLY,

    /** Not tied to any occurrence: an unscheduled extra dose (or an early AfterDose dose). */
    EXTRA,
}

/**
 * How a dose taken at some time fits the schedule.
 *
 * @param dueAt the occurrence to store in [DoseEvent.dueAt], or null for an extra dose.
 * @param missedDueTimes occurrences to record as missed before it.
 */
data class DoseMatch(val dueAt: Long?, val kind: MatchKind, val missedDueTimes: List<Long> = emptyList())

/**
 * Pure scheduling rules: occurrences are derived on demand from the medicines, their rules and
 * history, never stored. No Android, no clock: callers pass `now` and the [ZoneId].
 */
object ScheduleLogic {
    const val MINUTE_MS = 60_000L
    private const val DAY_MS = 24 * 60 * MINUTE_MS

    /** Unanswered occurrences older than this are ignored (not reported as missed). */
    const val MISSED_LOOKBACK_MS = 7 * DAY_MS

    /** Home lists every occurrence this far ahead. */
    const val UPCOMING_HORIZON_MS = DAY_MS

    /** How far ahead to look for a medicine's next occurrence. */
    private const val NEXT_SEARCH_DAYS = 2 * 366
    private const val SEARCH_CHUNK_DAYS = 7

    /**
     * Resolves when the next dose of an AfterDose medicine is due (as tdtt does).
     *
     * For [NextDose.At], the next occurrence of that time after both [takenAt] and [now] is
     * used, so picking a time earlier than now means tomorrow.
     */
    fun resolveNextDue(takenAt: Long, next: NextDose, now: Long, zone: ZoneId): Long = when (next) {
        is NextDose.After -> takenAt + next.minutes * MINUTE_MS
        is NextDose.At -> {
            val reference = Instant.ofEpochMilli(maxOf(takenAt, now)).atZone(zone)
            var candidate = reference.toLocalDate().atTime(next.time).atZone(zone)
            if (!candidate.isAfter(reference)) candidate = reference.toLocalDate().plusDays(1).atTime(next.time).atZone(zone)
            candidate.toInstant().toEpochMilli()
        }
    }

    /**
     * Wall-clock times [rule] produces for the series of [day] (an Interval series runs 24 hours
     * from the anchor, so it can end on the next day). "Every N days" counts from [anchorDate].
     * AfterDose rules have no fixed times.
     */
    fun ruleTimesOn(rule: ScheduleRule, day: LocalDate, anchorDate: LocalDate): List<LocalDateTime> {
        if (!rule.days.allows(day, anchorDate)) return emptyList()
        return when (rule.kind) {
            RuleKind.TIMES_OF_DAY -> rule.times.map { day.atTime(it) }
            RuleKind.INTERVAL -> intervalTimes(rule, day)
            RuleKind.AFTER_DOSE -> emptyList()
        }
    }

    private fun intervalTimes(rule: ScheduleRule, day: LocalDate): List<LocalDateTime> {
        val period = rule.intervalMinutes?.takeIf { it > 0 } ?: return emptyList()
        val start = day.atTime(rule.anchor ?: LocalTime.MIDNIGHT)
        val end = start.plusDays(1)
        val result = mutableListOf<LocalDateTime>()
        var t = start
        while (t.isBefore(end)) {
            if (inWindow(t.toLocalTime(), rule.windowStart, rule.windowEnd)) result += t
            t = t.plusMinutes(period.toLong())
        }
        return result
    }

    /** Whether [t] is inside the daily window (inclusive); a window may cross midnight. */
    private fun inWindow(t: LocalTime, start: LocalTime?, end: LocalTime?): Boolean = when {
        start == null || end == null || start == end -> true
        start < end -> t >= start && t <= end
        else -> t >= start || t <= end
    }

    /**
     * Due times of [medicine]'s fixed rules (TimesOfDay and Interval) in
     * ([fromExclusive], [toInclusive]], ascending, equal times merged. Wall-clock times that
     * fall in a DST gap move forward by the gap; repeated ones use the earlier offset.
     * Respects the course's start and end dates, not [Medicine.active] nor the history.
     */
    fun occurrences(
        medicine: Medicine,
        rules: List<ScheduleRule>,
        fromExclusive: Long,
        toInclusive: Long,
        zone: ZoneId,
    ): List<Long> {
        if (toInclusive <= fromExclusive) return emptyList()
        val anchorDate = everyNDaysAnchor(medicine, zone)
        val result = TreeSet<Long>()
        var day = localDate(fromExclusive, zone).minusDays(1)
        val lastDay = localDate(toInclusive, zone)
        while (!day.isAfter(lastDay)) {
            for (rule in rules) {
                for (time in ruleTimesOn(rule, day, anchorDate)) {
                    val at = time.atZone(zone).toInstant().toEpochMilli()
                    if (at in (fromExclusive + 1)..toInclusive && withinCourseDates(medicine, at, zone)) {
                        result += at
                    }
                }
            }
            day = day.plusDays(1)
        }
        return result.toList()
    }

    /** The first fixed-rule occurrence after [after], or null if none within two years. */
    fun firstOccurrenceAfter(medicine: Medicine, rules: List<ScheduleRule>, after: Long, zone: ZoneId): Long? {
        val fixed = rules.filter { it.kind != RuleKind.AFTER_DOSE }
        if (fixed.isEmpty()) return null
        val endLimit = medicine.endDate?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
        var from = after
        repeat(NEXT_SEARCH_DAYS / SEARCH_CHUNK_DAYS) {
            if (endLimit != null && from >= endLimit) return null
            val to = from + SEARCH_CHUNK_DAYS * DAY_MS
            occurrences(medicine, fixed, from, to, zone).firstOrNull()?.let { return it }
            from = to
        }
        return null
    }

    /** The course ended: the total doses were taken, or the end date is past. */
    fun courseEnded(input: MedicineInput, now: Long, zone: ZoneId): Boolean =
        courseCompletedByCount(input) || courseEndedByDate(input.medicine, now, zone)

    /** Whether the controller should deactivate the medicine now. */
    fun shouldDeactivate(input: MedicineInput, now: Long, zone: ZoneId): Boolean =
        input.medicine.active && courseEnded(input, now, zone)

    private fun courseCompletedByCount(input: MedicineInput): Boolean {
        val total = input.medicine.totalDoses ?: return false
        return input.events.count { it.status == DoseStatus.TAKEN } >= total
    }

    private fun courseEndedByDate(medicine: Medicine, now: Long, zone: ZoneId): Boolean =
        medicine.endDate?.let { localDate(now, zone).isAfter(it) } ?: false

    /** The state of one medicine at [now]. An inactive medicine has no occurrences at all. */
    fun evaluate(input: MedicineInput, now: Long, zone: ZoneId): MedicineStatus {
        val medicine = input.medicine
        if (!medicine.active) return MedicineStatus(medicine.id)
        val plan = plan(input, now, zone)
        val completed = courseCompletedByCount(input)
        val ended = completed || courseEndedByDate(medicine, now, zone)

        val due = TreeSet<Long>()
        if (!completed) {
            due += occurrences(medicine, plan.fixedRules, plan.fixedBound, now, zone)
            plan.afterDoseDue?.takeIf { it <= now }?.let { due += it }
        }
        val pending = if (ended) null else due.lastOrNull()
        val missed = if (ended) due.toList() else due.toList().dropLast(1)

        val next = if (ended) {
            null
        } else {
            val nextFixed = firstOccurrenceAfter(medicine, plan.fixedRules, maxOf(now, plan.fixedBound), zone)
            val nextAfterDose = plan.afterDoseDue?.takeIf { it > now }
            listOfNotNull(nextFixed, nextAfterDose).minOrNull()
        }
        val state = input.alertState
        // A snooze applies to the dose it was set for: the pending one, or the next one when it
        // was snoozed while ringing early with its group.
        val snoozedFor = pending ?: next
        val snoozedUntil = state.snoozedUntil?.takeIf { snoozedFor != null && state.snoozedDueAt == snoozedFor }
        val fixedStopped = plan.fixedRules.isNotEmpty() && plan.resumesAt != null && now < plan.resumesAt
        return MedicineStatus(
            medicineId = medicine.id,
            pendingDueAt = pending,
            missedDueTimes = missed,
            nextDueAt = next,
            snoozedUntil = snoozedUntil,
            stopped = fixedStopped || plan.afterDoseStopped,
            resumesAt = plan.resumesAt?.takeIf { fixedStopped },
            effectEndsAt = plan.effectEndsAt,
            courseEnded = ended,
        )
    }

    /**
     * How a dose of [input]'s medicine taken at [takenAt] fits its schedule: it answers the
     * pending occurrence if there is one; otherwise it satisfies the next fixed occurrence if
     * that is at most the early window away; otherwise it is an extra dose. AfterDose doses
     * taken before they are due are extra too: their next due time counts from [takenAt].
     */
    fun matchDose(input: MedicineInput, takenAt: Long, zone: ZoneId): DoseMatch {
        val status = evaluate(input, takenAt, zone)
        status.pendingDueAt?.let { return DoseMatch(it, MatchKind.DUE, status.missedDueTimes) }
        if (!input.medicine.active || status.courseEnded) return DoseMatch(null, MatchKind.EXTRA, status.missedDueTimes)
        val plan = plan(input, takenAt, zone)
        val nextFixed = firstOccurrenceAfter(input.medicine, plan.fixedRules, maxOf(takenAt, plan.fixedBound), zone)
        val window = input.alert.earlyWindowMinutes * MINUTE_MS
        return if (nextFixed != null && nextFixed - takenAt <= window) {
            DoseMatch(nextFixed, MatchKind.EARLY, status.missedDueTimes)
        } else {
            DoseMatch(null, MatchKind.EXTRA, status.missedDueTimes)
        }
    }

    /**
     * The scheduled dose a dose of [input]'s medicine taken at [takenAt] (in the past, logged
     * later from History) most likely answered, or null for an extra dose. As in [matchDose]
     * at that moment: the latest occurrence at or before [takenAt] (fixed rules, or the
     * AfterDose time planned by the dose before it), else the next fixed one within the early
     * window. Only occurrences since the medicine became active and at most
     * [MISSED_LOOKBACK_MS] before [takenAt] count; one already answered by a taken dose does
     * not (a missed or skipped one does: the past dose corrects it).
     */
    fun suggestDueAt(input: MedicineInput, takenAt: Long, zone: ZoneId): Long? {
        val medicine = input.medicine
        val fixed = input.rules.filter { it.kind != RuleKind.AFTER_DOSE }
        val from = maxOf(medicine.activeSince, takenAt - MISSED_LOOKBACK_MS)
        val takenDue = input.events.filter { it.status == DoseStatus.TAKEN }.mapNotNull { it.dueAt }.toSet()
        val latestFixed = occurrences(medicine, fixed, from, takenAt, zone).lastOrNull()
        val afterDose = if (input.rules.any { it.kind == RuleKind.AFTER_DOSE }) {
            plannedDose(input.events.filter { it.status == DoseStatus.TAKEN && it.time < takenAt })
                ?.nextDueAt?.takeIf { it in (from + 1)..takenAt }
        } else {
            null
        }
        val latest = listOfNotNull(latestFixed, afterDose).maxOrNull()
        if (latest != null && latest !in takenDue) return latest
        val early = occurrences(medicine, fixed, maxOf(takenAt, medicine.activeSince), takenAt + input.alert.earlyWindowMinutes * MINUTE_MS, zone)
        return early.firstOrNull()?.takeIf { it !in takenDue }
    }

    /**
     * The Home list: every overdue dose, every occurrence within [horizonMs] after [now], and
     * each active medicine's next occurrence when it is further away. Overdue first, then by
     * due time.
     */
    fun upcoming(
        inputs: List<MedicineInput>,
        now: Long,
        zone: ZoneId,
        horizonMs: Long = UPCOMING_HORIZON_MS,
    ): List<UpcomingDose> {
        val result = mutableListOf<UpcomingDose>()
        for (input in inputs) {
            if (!input.medicine.active) continue
            val status = evaluate(input, now, zone)
            val id = input.medicine.id
            status.pendingDueAt?.let { result += UpcomingDose(id, it, overdue = true, snoozedUntil = status.snoozedUntil) }
            if (status.courseEnded) continue
            val plan = plan(input, now, zone)
            val horizon = now + horizonMs
            val soon = TreeSet<Long>()
            soon += occurrences(input.medicine, plan.fixedRules, maxOf(now, plan.fixedBound), horizon, zone)
            plan.afterDoseDue?.takeIf { it > now && it <= horizon }?.let { soon += it }
            if (soon.isEmpty()) status.nextDueAt?.let { soon += it }
            soon.forEach { result += UpcomingDose(id, it, overdue = false) }
        }
        return result.sortedWith(compareBy({ !it.overdue }, { it.dueAt }, { it.medicineId }))
    }

    /**
     * When an alert for due time [base] rings (tdtt's repeat-while-ignored rule): at [base],
     * unless it already rang for it (lastAlertAt >= base - [toleranceMs]), then every
     * [repeatMinutes] after the last ring.
     */
    fun computeTrigger(base: Long, lastAlertAt: Long?, repeatMinutes: Int, toleranceMs: Long = 0): Long =
        if (lastAlertAt == null || lastAlertAt < base - toleranceMs) {
            base
        } else {
            lastAlertAt + repeatMinutes.coerceAtLeast(1) * MINUTE_MS
        }

    /**
     * When [status]'s medicine should ring next, or null if never: the snooze end, else the
     * pending dose (repeating while ignored), else the next dose; a new occurrence coming due
     * always rings. A ring up to [groupWindowMinutes] before a due time (rung early with its
     * group) counts as the ring for it.
     */
    fun medicineTrigger(
        status: MedicineStatus,
        state: MedicineAlertState,
        repeatMinutes: Int,
        groupWindowMinutes: Int,
    ): Long? {
        val tolerance = groupWindowMinutes.coerceAtLeast(0) * MINUTE_MS
        val next = status.nextDueAt
        val snooze = status.snoozedUntil
        val pending = status.pendingDueAt
        return when {
            // Snoozed while pending: the following occurrence still rings when due. Snoozed
            // before it was due (rung early with its group): next is the snoozed dose itself.
            snooze != null -> {
                val trigger = computeTrigger(snooze, state.lastAlertAt, repeatMinutes)
                if (pending != null) minOfNotNull(trigger, next) else trigger
            }
            pending != null -> minOfNotNull(computeTrigger(pending, state.lastAlertAt, repeatMinutes, tolerance), next)
            next != null -> computeTrigger(next, state.lastAlertAt, repeatMinutes, tolerance)
            else -> null
        }
    }

    /**
     * The next alarm over all medicines: the earliest trigger, ringing together with every
     * medicine whose trigger is at most [groupWindowMinutes] after it.
     */
    fun nextAlarm(inputs: List<MedicineInput>, now: Long, zone: ZoneId, groupWindowMinutes: Int): AlarmPlan? {
        data class Candidate(val dose: DueDose, val trigger: Long)

        val candidates = inputs.filter { it.medicine.active }.mapNotNull { input ->
            val status = evaluate(input, now, zone)
            val trigger = medicineTrigger(status, input.alertState, input.alert.repeatMinutes, groupWindowMinutes)
                ?: return@mapNotNull null
            val next = status.nextDueAt
            val dueAt = if (next != null && (status.pendingDueAt == null || trigger >= next)) next else status.pendingDueAt
            dueAt?.let { Candidate(DueDose(input.medicine.id, it), trigger) }
        }
        val earliest = candidates.minOfOrNull { it.trigger } ?: return null
        val limit = earliest + groupWindowMinutes.coerceAtLeast(0) * MINUTE_MS
        val group = candidates.filter { it.trigger <= limit }
            .map { it.dose }
            .sortedWith(compareBy({ it.dueAt }, { it.medicineId }))
        return AlarmPlan(earliest, group)
    }

    /**
     * The doses ringing at [now]: each active medicine's pending dose unless it is snoozed past
     * [now], plus a next dose at most [groupWindowMinutes] away that already rang early with its
     * group (its `lastAlertAt` is within the window before it). This is the alarm's group: the
     * alarm screen and notification list it, and the alarm stops once it is empty.
     */
    fun ringing(inputs: List<MedicineInput>, now: Long, zone: ZoneId, groupWindowMinutes: Int): List<DueDose> {
        val window = groupWindowMinutes.coerceAtLeast(0) * MINUTE_MS
        return inputs.filter { it.medicine.active }.mapNotNull { input ->
            val status = evaluate(input, now, zone)
            val snoozed = status.snoozedUntil?.let { it > now } ?: false
            val pending = status.pendingDueAt
            val next = status.nextDueAt
            val lastAlertAt = input.alertState.lastAlertAt
            when {
                snoozed -> null
                pending != null -> DueDose(input.medicine.id, pending)
                next != null && next - now <= window && lastAlertAt != null && lastAlertAt >= next - window ->
                    DueDose(input.medicine.id, next)
                else -> null
            }
        }.sortedWith(compareBy({ it.dueAt }, { it.medicineId }))
    }

    /**
     * How a group of medicines with different alert settings rings: the strongest of them. Keep
     * ringing, vibrate and volume boost if any asks for it, the shortest repeat, and the sound of
     * the first medicine (the group is ordered by due time). Null for an empty group.
     */
    fun combineAlerts(alerts: List<AlertSettings>): AlertSettings? {
        val first = alerts.firstOrNull() ?: return null
        return first.copy(
            repeatMinutes = alerts.minOf { it.repeatMinutes },
            keepRinging = alerts.any { it.keepRinging },
            vibrate = alerts.any { it.vibrate },
            raiseVolume = alerts.any { it.raiseVolume },
        )
    }

    /**
     * When to show the heads-up banner before [dueAt], or null: disabled (0 minutes), already
     * shown for this due time, or already due. If its time passed but the dose is not due yet,
     * it shows right away.
     */
    fun computePreAlert(dueAt: Long?, preAlertMinutes: Int, shownFor: Long?, now: Long): Long? {
        if (dueAt == null || preAlertMinutes <= 0 || shownFor == dueAt || dueAt <= now) return null
        return maxOf(now, dueAt - preAlertMinutes * MINUTE_MS)
    }

    /**
     * The due time [input]'s heads-up banner is about, or null if it has none: its next dose,
     * unless heads-up is off for it, the dose is already due, it was snoozed while ringing early
     * with its group, or it already rang early with its group (the alarm took over).
     */
    fun headsUpTarget(input: MedicineInput, status: MedicineStatus, now: Long, groupWindowMinutes: Int): Long? {
        if (!input.medicine.active || input.alert.preAlertMinutes <= 0) return null
        val next = status.nextDueAt?.takeIf { it > now } ?: return null
        // Without a pending dose, a snooze belongs to the next dose (rung early with its group).
        if (status.pendingDueAt == null && status.snoozedUntil != null) return null
        val window = groupWindowMinutes.coerceAtLeast(0) * MINUTE_MS
        val lastAlertAt = input.alertState.lastAlertAt
        if (lastAlertAt != null && lastAlertAt >= next - window) return null
        return next
    }

    /**
     * The next heads-up banner over all medicines, for each medicine's next dose (with its own
     * resolved `preAlertMinutes`), grouped like alarms: every banner due at most
     * [groupWindowMinutes] after the earliest shows with it. Each due time gets one banner
     * (`preAlertShownFor`).
     */
    fun nextHeadsUp(inputs: List<MedicineInput>, now: Long, zone: ZoneId, groupWindowMinutes: Int): HeadsUpPlan? {
        val candidates = inputs.filter { it.medicine.active }.mapNotNull { input ->
            val status = evaluate(input, now, zone)
            val next = headsUpTarget(input, status, now, groupWindowMinutes) ?: return@mapNotNull null
            val at = computePreAlert(next, input.alert.preAlertMinutes, input.alertState.preAlertShownFor, now)
                ?: return@mapNotNull null
            DueDose(input.medicine.id, next) to at
        }
        val earliest = candidates.minOfOrNull { it.second } ?: return null
        val limit = earliest + groupWindowMinutes.coerceAtLeast(0) * MINUTE_MS
        val group = candidates.filter { it.second <= limit }
            .map { it.first }
            .sortedWith(compareBy({ it.dueAt }, { it.medicineId }))
        return HeadsUpPlan(earliest, group)
    }

    /**
     * The doses a heads-up banner was shown for and still applies to: the medicine's next dose
     * is still the one it was shown for ([headsUpTarget]). A banner for anything else is removed
     * (dose logged or skipped, snoozed, stopped, or the dose became due and the alarm took over).
     */
    fun headsUpShown(inputs: List<MedicineInput>, now: Long, zone: ZoneId, groupWindowMinutes: Int): List<DueDose> =
        inputs.filter { it.medicine.active && it.alertState.preAlertShownFor != null }.mapNotNull { input ->
            val target = headsUpTarget(input, evaluate(input, now, zone), now, groupWindowMinutes)
            if (target != null && target == input.alertState.preAlertShownFor) DueDose(input.medicine.id, target) else null
        }.sortedWith(compareBy({ it.dueAt }, { it.medicineId }))

    /**
     * The logged dose whose [DoseEvent.nextDueAt] plans an AfterDose medicine's next dose (the
     * latest one that set it), or null if none did. *Edit next reminder* changes this event.
     */
    fun plannedDose(events: List<DoseEvent>): DoseEvent? =
        events.filter { it.nextDueAt != null }.maxWithOrNull(compareBy<DoseEvent>({ it.time }, { it.id }))

    /**
     * The fixed-rule occurrences up to [now] that *stop for today* hid and left unanswered:
     * resuming the medicine records them as skipped, so they neither ring nor count as missed.
     * Empty when the medicine is not stopped.
     */
    fun stoppedFixedDueTimes(input: MedicineInput, now: Long, zone: ZoneId): List<Long> {
        if (input.alertState.stoppedAt == null) return emptyList()
        val fixed = input.rules.filter { it.kind != RuleKind.AFTER_DOSE }
        if (fixed.isEmpty()) return emptyList()
        val unstopped = input.copy(rules = fixed, alertState = input.alertState.copy(stoppedAt = null))
        val status = evaluate(unstopped, now, zone)
        return status.missedDueTimes + listOfNotNull(status.pendingDueAt)
    }

    /** History-derived facts shared by the functions above. */
    private class Plan(
        val fixedRules: List<ScheduleRule>,
        /** Fixed occurrences at or before this are answered, stopped or too old. */
        val fixedBound: Long,
        val resumesAt: Long?,
        val afterDoseStopped: Boolean,
        /** The unanswered AfterDose occurrence (past or future), unless stopped. */
        val afterDoseDue: Long?,
        val effectEndsAt: Long?,
    )

    private fun plan(input: MedicineInput, now: Long, zone: ZoneId): Plan {
        val medicine = input.medicine
        val events = input.events
        val fixedRules = input.rules.filter { it.kind != RuleKind.AFTER_DOSE }
        val hasAfterDose = input.rules.any { it.kind == RuleKind.AFTER_DOSE }
        val stoppedAt = input.alertState.stoppedAt
        val oldest = now - MISSED_LOOKBACK_MS

        // Fixed rules resume at the start of the local day after "stop for today".
        val resumesAt = stoppedAt?.let { localDate(it, zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }
        var fixedBound = maxOf(medicine.activeSince, oldest)
        events.mapNotNull { it.dueAt }.maxOrNull()?.let { fixedBound = maxOf(fixedBound, it) }
        if (resumesAt != null) fixedBound = maxOf(fixedBound, resumesAt - 1)

        // AfterDose stays stopped until a dose is logged after stopping.
        val afterDoseStopped = hasAfterDose && stoppedAt != null &&
            events.none { it.status == DoseStatus.TAKEN && (it.takenAt ?: Long.MIN_VALUE) >= stoppedAt }
        val planned = if (hasAfterDose) plannedDose(events)?.nextDueAt else null
        val afterDoseDue = planned?.takeIf { at ->
            !afterDoseStopped && at > medicine.activeSince && at > oldest &&
                events.none { it.dueAt == at } && withinCourseDates(medicine, at, zone)
        }
        return Plan(
            fixedRules = fixedRules,
            fixedBound = fixedBound,
            resumesAt = resumesAt,
            afterDoseStopped = afterDoseStopped,
            afterDoseDue = afterDoseDue,
            effectEndsAt = planned.takeIf { afterDoseStopped },
        )
    }

    private fun everyNDaysAnchor(medicine: Medicine, zone: ZoneId): LocalDate =
        medicine.startDate ?: localDate(medicine.activeSince, zone)

    private fun withinCourseDates(medicine: Medicine, at: Long, zone: ZoneId): Boolean {
        val date = localDate(at, zone)
        return medicine.startDate?.let { !date.isBefore(it) } != false &&
            medicine.endDate?.let { !date.isAfter(it) } != false
    }

    private fun localDate(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    private fun minOfNotNull(a: Long, b: Long?): Long = if (b == null) a else minOf(a, b)
}
