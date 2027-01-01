package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.Backup
import com.rangelreale.multimed.data.BackupDao
import com.rangelreale.multimed.data.DayFilterKind
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseEventDao
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.MedicineDao
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.RuleKind
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.data.ScheduleRuleDao
import com.rangelreale.multimed.data.SettingsRepository
import com.rangelreale.multimed.data.resolveAlertSettings
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/** What logging a dose did. */
data class TakeResult(
    /** How the dose fit the schedule (answered the due dose, an early dose, or an extra one). */
    val kind: MatchKind,
    /** The occurrence it answered, or null for an extra dose. */
    val dueAt: Long?,
    /** AfterDose medicines: when the next dose is due. */
    val nextDueAt: Long?,
    /** The dose completed the course: the medicine was deactivated. */
    val courseEnded: Boolean,
)

/** The active medicines' engine inputs, from the stored medicines, history and alert state. */
fun buildInputs(
    medicines: List<MedicineWithRules>,
    events: List<DoseEvent>,
    settings: GlobalSettings,
    alertStates: Map<Long, MedicineAlertState>,
): List<MedicineInput> {
    val byMedicine = events.groupBy { it.medicineId }
    return medicines.filter { it.medicine.active }.map {
        MedicineInput(
            medicine = it.medicine,
            rules = it.rules,
            events = byMedicine[it.medicine.id].orEmpty(),
            alertState = alertStates[it.medicine.id] ?: MedicineAlertState(),
            alert = resolveAlertSettings(settings, it.medicine),
        )
    }
}

/** The ringing group at [now] with its combined alert settings, or null if nothing rings. */
fun ringingAlarm(inputs: List<MedicineInput>, now: Long, zone: ZoneId, groupWindowMinutes: Int): RingingAlarm? {
    val byId = inputs.associateBy { it.medicine.id }
    val doses = ScheduleLogic.ringing(inputs, now, zone, groupWindowMinutes).mapNotNull { dose ->
        val medicine = byId[dose.medicineId]?.medicine ?: return@mapNotNull null
        RingingDose(medicine.id, medicine.name, medicine.doseText, dose.dueAt)
    }
    val alert = ScheduleLogic.combineAlerts(doses.mapNotNull { byId[it.medicineId]?.alert }) ?: return null
    return RingingAlarm(doses, alert)
}

/** The heads-up banner's doses that still apply at [now], with names, or null if none. */
fun headsUpBanner(inputs: List<MedicineInput>, now: Long, zone: ZoneId, groupWindowMinutes: Int): HeadsUpBanner? {
    val byId = inputs.associateBy { it.medicine.id }
    val doses = ScheduleLogic.headsUpShown(inputs, now, zone, groupWindowMinutes).mapNotNull { dose ->
        val medicine = byId[dose.medicineId]?.medicine ?: return@mapNotNull null
        RingingDose(medicine.id, medicine.name, medicine.doseText, dose.dueAt)
    }
    return if (doses.isEmpty()) null else HeadsUpBanner(doses)
}

/**
 * The single entry point for every state change: the UI, receivers and the alarm screen never
 * write the database or the alert state directly. Each change runs under one mutex, asks
 * [ScheduleLogic] what to record, writes it, and ends in [applyLocked].
 *
 * @param alerts the Android side effects (alarm, ringing service, notifications).
 * @param clock current epoch millis.
 * @param zone the current time zone (read on every change, so a time-zone change applies).
 */
class ReminderController(
    private val medicineDao: MedicineDao,
    private val ruleDao: ScheduleRuleDao,
    private val doseDao: DoseEventDao,
    private val backupDao: BackupDao,
    private val settings: SettingsRepository,
    private val alerts: AlertEffects,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val mutex = Mutex()

    /**
     * Runs one state change under the mutex, to its end even if the caller is canceled: logging a
     * dose closes the alarm screen, which cancels its scope before [applyLocked] stopped the alarm.
     */
    private suspend fun <T> locked(change: suspend () -> T): T =
        withContext(NonCancellable) { mutex.withLock { change() } }

    /**
     * Logs a dose of [medicineId] taken at [takenAt]. It answers the pending dose, satisfies the
     * next fixed one when early enough, or is recorded as an extra dose ([ScheduleLogic.matchDose]);
     * occurrences it supersedes are recorded as missed. For an AfterDose medicine [next] sets the
     * next reminder (default: the rule's interval after [takenAt]). With [stopForToday] the
     * medicine is then stopped for today in the same step: an AfterDose next dose only marks when
     * the effect ends, and nothing rings until the next dose is logged. Returns null if the
     * medicine no longer exists.
     */
    suspend fun takeDose(
        medicineId: Long,
        takenAt: Long,
        next: NextDose? = null,
        stopForToday: Boolean = false,
        amount: String? = null,
    ): TakeResult? = locked {
        val result = takeLocked(medicineId, takenAt, next, amount)
        if (result != null && stopForToday && medicineDao.get(medicineId)?.active == true) {
            // After the dose just logged: an AfterDose stop ends at a dose taken at or after it.
            val stoppedAt = maxOf(clock(), takenAt) + 1
            settings.updateAlertState(medicineId) { it.copy(stoppedAt = stoppedAt, snoozedDueAt = null, snoozedUntil = null) }
        }
        applyLocked()
        result
    }

    /** Takes every dose ringing now, at now (AfterDose: the rule's default next interval). */
    suspend fun takeAll() = locked {
        val now = clock()
        ringingLocked(now)?.doses?.forEach { takeLocked(it.medicineId, now, null) }
        applyLocked()
    }

    /**
     * Logs a dose and handles *stop for today*: a medicine with only an AfterDose rule resumes
     * (its stop is cleared, and the dose starts a new session); one with fixed rules stays
     * stopped until the next day, as the spec says (its AfterDose part, if any, resumes anyway).
     * A duration chosen for the next AfterDose dose becomes the medicine's most recent one.
     */
    private suspend fun takeLocked(medicineId: Long, takenAt: Long, next: NextDose?, amount: String? = null): TakeResult? {
        val now = clock()
        val zone = zone()
        val input = loadInput(medicineId) ?: return null
        val match = ScheduleLogic.matchDose(input, takenAt, zone)
        recordMissed(input, match.missedDueTimes, zone)

        val afterDose = input.rules.firstOrNull { it.kind == RuleKind.AFTER_DOSE }
        val chosen = next ?: afterDose?.intervalMinutes?.let { NextDose.After(it) }
        val nextDueAt = if (afterDose != null && chosen != null) {
            ScheduleLogic.resolveNextDue(takenAt, chosen, now, zone)
        } else {
            null
        }
        val stopped = ScheduleLogic.evaluate(input, now, zone).stopped
        doseDao.insert(
            DoseEvent(
                medicineId = medicineId,
                status = DoseStatus.TAKEN,
                dueAt = match.dueAt,
                takenAt = takenAt,
                shiftMinutes = match.shiftMinutes,
                nextDueAt = nextDueAt,
                intervalMinutes = if (nextDueAt != null) (chosen as? NextDose.After)?.minutes else null,
                // The first dose after "stop for today": the gap since the previous one is meaningless.
                startsSession = stopped && afterDose != null,
                amount = cleanAmount(amount),
            ),
        )
        if (afterDose != null && next is NextDose.After) settings.rememberInterval(medicineId, next.minutes)
        if (input.alertState.stoppedAt != null && input.rules.all { it.kind == RuleKind.AFTER_DOSE }) {
            settings.updateAlertState(medicineId) { it.copy(stoppedAt = null) }
        }
        val ended = syncLocked(medicineId, now, zone)
        return TakeResult(match.kind, match.dueAt, nextDueAt, ended)
    }

    /**
     * *Edit next reminder* of an AfterDose medicine: moves its planned next dose to [next],
     * counted from the last dose's taken time (or the next occurrence of a clock time). A
     * duration becomes the most recent one; a snooze is dropped and a stop for today cleared.
     * Returns the new due time, or null if no dose planned one yet.
     */
    suspend fun editNextReminder(medicineId: Long, next: NextDose): Long? = locked {
        val now = clock()
        val zone = zone()
        val input = loadInput(medicineId) ?: return@locked null
        if (input.rules.none { it.kind == RuleKind.AFTER_DOSE }) return@locked null
        val planned = ScheduleLogic.plannedDose(input.events) ?: return@locked null
        val takenAt = planned.takenAt ?: return@locked null
        val nextDueAt = ScheduleLogic.resolveNextDue(takenAt, next, now, zone)
        doseDao.update(planned.copy(nextDueAt = nextDueAt, intervalMinutes = (next as? NextDose.After)?.minutes))
        if (next is NextDose.After) settings.rememberInterval(medicineId, next.minutes)
        resumeLocked(input, now, zone)
        settings.updateAlertState(medicineId) { it.copy(snoozedDueAt = null, snoozedUntil = null) }
        applyLocked()
        nextDueAt
    }

    /**
     * *Stop for today*: [medicineId] stops ringing now. Fixed rules resume at their first
     * occurrence of the next local day, and the doses skipped meanwhile are never reported
     * missed; an AfterDose rule stays stopped until its next dose is logged. A ringing alarm for
     * it stops (the group keeps ringing for the others).
     */
    suspend fun stopForToday(medicineId: Long) = locked {
        val now = clock()
        val zone = zone()
        // Doses already superseded before the stop are missed, as they would be without it.
        syncLocked(medicineId, now, zone)
        if (medicineDao.get(medicineId)?.active != true) return@locked
        settings.updateAlertState(medicineId) { it.copy(stoppedAt = now, snoozedDueAt = null, snoozedUntil = null) }
        applyLocked()
    }

    /**
     * Ends *stop for today* now (Home's Resume). The fixed doses it hid until now are recorded as
     * skipped, so they neither ring nor count as missed; later ones ring as usual. An AfterDose
     * dose planned before the stop is due again (overdue if its time passed).
     */
    suspend fun resume(medicineId: Long) = locked {
        val now = clock()
        val zone = zone()
        val input = loadInput(medicineId) ?: return@locked
        resumeLocked(input, now, zone)
        applyLocked()
    }

    private suspend fun resumeLocked(input: MedicineInput, now: Long, zone: ZoneId) {
        if (input.alertState.stoppedAt == null) return
        val id = input.medicine.id
        if (ScheduleLogic.evaluate(input, now, zone).stopped) {
            val skipped = ScheduleLogic.stoppedFixedDueTimes(input, now, zone)
            if (skipped.isNotEmpty()) {
                doseDao.insertAll(
                    skipped.map {
                        DoseEvent(medicineId = id, status = DoseStatus.SKIPPED, dueAt = it, shiftMinutes = ScheduleLogic.shiftFor(input, it, zone))
                    },
                )
            }
        }
        settings.updateAlertState(id) { it.copy(stoppedAt = null) }
    }

    /**
     * History: moves taken dose [eventId] to [takenAt] (not in the future). It keeps the
     * occurrence it answered; an AfterDose next dose chosen as a duration moves with it (a
     * clock time stays). Following the time taken, the offset derived from it moves too.
     * Returns false if the entry is gone, not taken, or [takenAt] is ahead.
     */
    suspend fun editTakenTime(eventId: Long, takenAt: Long): Boolean = locked {
        val event = doseDao.get(eventId) ?: return@locked false
        if (event.status != DoseStatus.TAKEN || takenAt > clock()) return@locked false
        correctLocked(event.medicineId) {
            val minutes = event.intervalMinutes
            val nextDueAt = if (event.nextDueAt != null && minutes != null) {
                takenAt + minutes * ScheduleLogic.MINUTE_MS
            } else {
                event.nextDueAt
            }
            doseDao.update(event.copy(takenAt = takenAt, nextDueAt = nextDueAt))
        }
        true
    }

    /**
     * History: sets the amount taken of taken dose [eventId] (blank clears it). It changes no
     * schedule. Returns false if the entry is gone or not taken.
     */
    suspend fun editAmount(eventId: Long, amount: String?): Boolean = locked {
        val event = doseDao.get(eventId) ?: return@locked false
        if (event.status != DoseStatus.TAKEN) return@locked false
        val updated = event.copy(amount = cleanAmount(amount))
        if (updated != event) correctLocked(event.medicineId) { doseDao.update(updated) }
        true
    }

    /**
     * History: changes entry [eventId] to [status]. Taken needs [takenAt] (not in the future;
     * an AfterDose medicine plans its next dose from it with the rule's interval, as Take does).
     * Skipped and missed need a scheduled entry (an extra dose can only be deleted), and missed
     * a due time already past; they drop the taken time and the planned next dose. Returns false
     * if the change is not possible.
     */
    suspend fun changeStatus(eventId: Long, status: DoseStatus, takenAt: Long? = null): Boolean = locked {
        val now = clock()
        val event = doseDao.get(eventId) ?: return@locked false
        val updated = when (status) {
            DoseStatus.TAKEN -> {
                if (takenAt == null || takenAt > now) return@locked false
                if (event.status == DoseStatus.TAKEN) {
                    event.copy(takenAt = takenAt)
                } else {
                    val interval = afterDoseInterval(event.medicineId)
                    event.copy(
                        status = status,
                        takenAt = takenAt,
                        nextDueAt = interval?.let { takenAt + it * ScheduleLogic.MINUTE_MS },
                        intervalMinutes = interval,
                    )
                }
            }
            DoseStatus.SKIPPED, DoseStatus.MISSED -> {
                val dueAt = event.dueAt ?: return@locked false
                if (status == DoseStatus.MISSED && dueAt > now) return@locked false
                event.copy(status = status, takenAt = null, nextDueAt = null, intervalMinutes = null, amount = null)
            }
        }
        if (updated != event) correctLocked(event.medicineId) { doseDao.update(updated) }
        true
    }

    /**
     * History: deletes entry [eventId] and returns it (for [restoreDose], the snackbar's Undo),
     * or null if it is gone. The occurrence it answered is unanswered again and follows the
     * usual rules: due again if it is still the latest one (it reminds after the repeat
     * interval, not at once), missed if a later one came due since, ignored past the 7-day
     * cutoff. A course the deleted dose had completed is active again.
     */
    suspend fun deleteDose(eventId: Long): DoseEvent? = locked {
        val event = doseDao.get(eventId) ?: return@locked null
        correctLocked(event.medicineId) { doseDao.delete(event) }
        event
    }

    /**
     * Undoes [deleteDose]: puts [event] back as it was, replacing a missed entry recorded for
     * its due time meanwhile.
     */
    suspend fun restoreDose(event: DoseEvent) = locked {
        if (medicineDao.get(event.medicineId) == null || doseDao.get(event.id) != null) return@locked
        correctLocked(event.medicineId) {
            if (event.dueAt != null) {
                doseDao.forMedicine(event.medicineId)
                    .filter { it.dueAt == event.dueAt && it.status == DoseStatus.MISSED }
                    .forEach { doseDao.delete(it) }
            }
            doseDao.insert(event)
        }
    }

    /**
     * History: logs a forgotten dose of [medicineId] taken at [takenAt] (not in the future).
     * With [dueAt] (see [ScheduleLogic.suggestDueAt]) it answers that occurrence: a missed or
     * skipped entry for it becomes taken; one already taken leaves this an extra dose; a new
     * one records the pending dose it supersedes as missed, as Take does, and stores the offset in
     * effect at [takenAt] (following the time taken). An AfterDose medicine plans its next dose
     * with the rule's interval. [amount] is the amount taken (variable dose). Returns false if
     * the medicine is gone or [takenAt] is ahead.
     */
    suspend fun addPastDose(medicineId: Long, takenAt: Long, dueAt: Long?, amount: String? = null): Boolean = locked {
        val now = clock()
        val zone = zone()
        if (takenAt > now) return@locked false
        val input = loadInput(medicineId) ?: return@locked false
        val interval = afterDoseInterval(medicineId)
        val existing = dueAt?.let { due -> input.events.firstOrNull { it.dueAt == due } }
        val taken = DoseEvent(
            medicineId = medicineId,
            status = DoseStatus.TAKEN,
            takenAt = takenAt,
            nextDueAt = interval?.let { takenAt + it * ScheduleLogic.MINUTE_MS },
            intervalMinutes = interval,
            amount = cleanAmount(amount),
        )
        correctLocked(medicineId) {
            when {
                existing == null && dueAt != null -> {
                    if (input.medicine.active) {
                        syncLocked(medicineId, now, zone)
                        loadInput(medicineId)?.let { current ->
                            val pending = ScheduleLogic.evaluate(current, now, zone).pendingDueAt
                            recordMissed(current, listOfNotNull(pending?.takeIf { it < dueAt }), zone)
                        }
                    }
                    doseDao.insert(taken.copy(dueAt = dueAt, shiftMinutes = ScheduleLogic.shiftFor(input, dueAt, zone, before = takenAt)))
                }
                existing != null && existing.status != DoseStatus.TAKEN ->
                    doseDao.update(
                        taken.copy(
                            id = existing.id,
                            dueAt = existing.dueAt,
                            shiftMinutes = existing.shiftMinutes,
                            startsSession = existing.startsSession,
                        ),
                    )
                else -> doseDao.insert(taken)
            }
        }
        true
    }

    /** The AfterDose rule's default interval of [medicineId], or null if it has none. */
    private suspend fun afterDoseInterval(medicineId: Long): Int? =
        medicineDao.getWithRules(medicineId)?.rules
            ?.firstOrNull { it.kind == RuleKind.AFTER_DOSE }?.intervalMinutes?.takeIf { it > 0 }

    /**
     * Applies a history correction of [medicineId] ([change]) and brings the state in line:
     * superseded doses are recorded missed and a completed course ends, as always. A dose the
     * change made due again (a deleted take, a taken dose turned skipped) is not rung at once:
     * it counts as rung now, so it shows overdue and reminds after the repeat interval. A course
     * the change took back below its dose count (and not past its end date) is active again,
     * from now. Ends in [applyLocked].
     */
    private suspend fun correctLocked(medicineId: Long, change: suspend () -> Unit) {
        val now = clock()
        val zone = zone()
        val before = loadInput(medicineId)
        val pendingBefore = before?.let { ScheduleLogic.evaluate(it, now, zone).pendingDueAt }
        val takenBefore = before?.events?.count { it.status == DoseStatus.TAKEN } ?: 0
        change()
        val after = loadInput(medicineId)
        if (after != null && !after.medicine.active) {
            val total = after.medicine.totalDoses
            val takenAfter = after.events.count { it.status == DoseStatus.TAKEN }
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val endPassed = after.medicine.endDate?.let { today.isAfter(it) } ?: false
            if (total != null && takenBefore >= total && takenAfter < total && !endPassed) {
                medicineDao.setActive(medicineId, true, now)
                settings.clearAlertState(medicineId)
            }
        }
        if (!syncLocked(medicineId, now, zone)) {
            val pending = loadInput(medicineId)?.let { ScheduleLogic.evaluate(it, now, zone).pendingDueAt }
            if (pending != null && pending != pendingBefore) {
                settings.updateAlertState(medicineId) { state -> state.copy(lastAlertAt = maxOf(state.lastAlertAt ?: now, now)) }
            }
        }
        applyLocked()
    }

    /** Skips the occurrence of [medicineId] due at [dueAt]; earlier unanswered ones become missed. */
    suspend fun skipDose(medicineId: Long, dueAt: Long) = locked {
        val now = clock()
        val zone = zone()
        val input = loadInput(medicineId) ?: return@locked
        val status = ScheduleLogic.evaluate(input, now, zone)
        recordMissed(input, status.missedDueTimes.filter { it < dueAt }, zone)
        doseDao.insert(
            DoseEvent(medicineId = medicineId, status = DoseStatus.SKIPPED, dueAt = dueAt, shiftMinutes = ScheduleLogic.shiftFor(input, dueAt, zone)),
        )
        syncLocked(medicineId, now, zone)
        applyLocked()
    }

    /**
     * Inserts ([Medicine.id] 0) or updates a medicine and replaces its rules. A new medicine is
     * active from now. When the schedule of an active medicine changes (its rules, its start date,
     * or the offset *Follow the time I take it* moves it by), its unanswered doses so far are
     * recorded as missed first, and the new schedule applies from now on, so a time added before
     * now does not show as overdue. Returns the medicine's id.
     */
    suspend fun saveMedicine(medicine: Medicine, rules: List<ScheduleRule>): Long = locked {
        val now = clock()
        val zone = zone()
        val id = if (medicine.id == 0L) {
            medicineDao.insert(medicine.copy(active = true, activeSince = now))
        } else {
            val old = medicineDao.getWithRules(medicine.id) ?: return@locked 0L
            var updated = medicine.copy(active = old.medicine.active, activeSince = old.medicine.activeSince)
            if (updated.active && scheduleChanged(old.medicine, old.rules, updated, rules, zone)) {
                syncLocked(medicine.id, now, zone)
                updated = restartSchedule(updated, rules, now, zone)
            }
            medicineDao.update(updated)
            updated.id
        }
        ruleDao.replaceForMedicine(id, rules)
        syncLocked(id, now, zone)
        applyLocked()
        id
    }

    /**
     * Turns a medicine on or off. A reactivated medicine starts its schedule from now; if its
     * course already ended (end date past, or every dose taken) it stays off and this returns
     * false.
     */
    suspend fun setActive(medicineId: Long, active: Boolean): Boolean = locked {
        val now = clock()
        val zone = zone()
        val ok = if (active) {
            medicineDao.setActive(medicineId, true, now)
            !syncLocked(medicineId, now, zone)
        } else {
            syncLocked(medicineId, now, zone)
            medicineDao.deactivate(medicineId)
            true
        }
        settings.clearAlertState(medicineId)
        applyLocked()
        ok
    }

    /** Deletes a medicine with its rules and history. */
    suspend fun deleteMedicine(medicineId: Long) = locked {
        medicineDao.delete(medicineId)
        settings.clearAlertState(medicineId)
        settings.forgetIntervals(medicineId)
        applyLocked()
    }

    /**
     * Snoozes [medicineId]'s ringing dose (the pending one, or the next one when it rang early
     * with its group) for [minutes]; it rings again then, unless answered first.
     */
    suspend fun snooze(medicineId: Long, minutes: Int) = locked {
        val now = clock()
        val input = loadInput(medicineId) ?: return@locked
        val status = ScheduleLogic.evaluate(input, now, zone())
        val dueAt = status.pendingDueAt ?: status.nextDueAt ?: return@locked
        snoozeLocked(medicineId, dueAt, now, minutes)
        applyLocked()
    }

    /**
     * Postpones a medicine's next dose (not due yet, nothing pending) by [minutes] from its due
     * time (or from where an earlier postpone put it): it rings then, as a snooze set ahead of
     * time. Ignored unless [dueAt] is still that next dose.
     */
    suspend fun postpone(medicineId: Long, dueAt: Long, minutes: Int) = locked {
        postponeLocked(medicineId, dueAt) { snoozedUntil ->
            maxOf(dueAt, snoozedUntil ?: dueAt) + minutes.coerceAtLeast(1) * ScheduleLogic.MINUTE_MS
        }
    }

    /**
     * Postpones a medicine's next dose (not due yet, nothing pending) to [until], a time after
     * its due time chosen as a duration or a clock time: it rings then, as a snooze set ahead of
     * time. Only this dose moves (a medicine that follows the time taken moves the next ones
     * when it is taken). Ignored unless [dueAt] is still that next dose and [until] is after it.
     */
    suspend fun postponeUntil(medicineId: Long, dueAt: Long, until: Long) = locked {
        if (until <= dueAt) return@locked
        postponeLocked(medicineId, dueAt) { until }
    }

    private suspend fun postponeLocked(medicineId: Long, dueAt: Long, until: (snoozedUntil: Long?) -> Long) {
        val now = clock()
        val input = loadInput(medicineId) ?: return
        val status = ScheduleLogic.evaluate(input, now, zone())
        if (status.pendingDueAt != null || status.stopped || status.nextDueAt != dueAt) return
        val end = until(status.snoozedUntil)
        settings.updateAlertState(medicineId) { it.copy(snoozedDueAt = dueAt, snoozedUntil = end) }
        applyLocked()
    }

    /** Snoozes every dose ringing now for [minutes]. */
    suspend fun snoozeAll(minutes: Int) = locked {
        val now = clock()
        ringingLocked(now)?.doses?.forEach { snoozeLocked(it.medicineId, it.dueAt, now, minutes) }
        applyLocked()
    }

    private suspend fun snoozeLocked(medicineId: Long, dueAt: Long, now: Long, minutes: Int) {
        val until = now + minutes.coerceAtLeast(1) * ScheduleLogic.MINUTE_MS
        settings.updateAlertState(medicineId) { it.copy(snoozedDueAt = dueAt, snoozedUntil = until) }
    }

    /**
     * The exact alarm fired. If a trigger is really due (not a stale alarm), every medicine of
     * the alarm's group plus every dose still ringing records the ring in `lastAlertAt` (so
     * repeats count from now) and the group starts ringing.
     */
    suspend fun onAlarmFired() = locked {
        val now = clock()
        val zone = zone()
        syncAllLocked(now, zone)
        val global = settings.current()
        val window = global.groupWindowMinutes
        val inputs = loadAllInputs(global)
        val plan = ScheduleLogic.nextAlarm(inputs, now, zone, window)
        if (plan != null && plan.triggerAt <= now + FIRE_TOLERANCE_MS) {
            val group = plan.doses.map { it.medicineId }.toSet()
            val ids = group + ScheduleLogic.ringing(inputs, now, zone, window).map { it.medicineId }
            ids.forEach { id ->
                settings.updateAlertState(id) { state ->
                    // A snooze ending within the group window rings now with its group.
                    val snoozeEnd = state.snoozedUntil?.let { if (id in group && it > now) now else it }
                    state.copy(lastAlertAt = now, snoozedUntil = snoozeEnd)
                }
            }
            ringingAlarm(loadAllInputs(global), now, zone, window)?.let(alerts::ring)
            alerts.updateSetupWarnings()
        }
        applyLocked()
    }

    /**
     * The heads-up alarm fired. If a banner is really due (not a stale alarm), its doses are
     * marked shown (`preAlertShownFor`, once per due time) and the banner is posted, together
     * with the doses of a banner still showing.
     */
    suspend fun onHeadsUp() = locked {
        val now = clock()
        val zone = zone()
        syncAllLocked(now, zone)
        val global = settings.current()
        val window = global.groupWindowMinutes
        val plan = ScheduleLogic.nextHeadsUp(loadAllInputs(global), now, zone, window)
        if (plan != null && plan.showAt <= now + HEADS_UP_TOLERANCE_MS) {
            plan.doses.forEach { dose -> settings.updateAlertState(dose.medicineId) { it.copy(preAlertShownFor = dose.dueAt) } }
            headsUpBanner(loadAllInputs(global), now, zone, window)?.let { banner ->
                alerts.showHeadsUp(banner, plan.doses.map { it.medicineId }.toSet())
            }
        }
        applyLocked()
    }

    /**
     * The banner's Hide: removes it and marks [doses] shown, so it does not come back for
     * those due times.
     */
    suspend fun hideHeadsUp(doses: List<DueDose>) = locked {
        doses.forEach { dose -> settings.updateAlertState(dose.medicineId) { it.copy(preAlertShownFor = dose.dueAt) } }
        alerts.hideHeadsUp()
        applyLocked()
    }

    /**
     * Re-schedules everything from the stored state (boot, app update, clock or time-zone change,
     * exact-alarm permission granted, app start) and refreshes the fix-it warnings.
     */
    suspend fun reschedule() = locked {
        syncAllLocked(clock(), zone())
        applyLocked()
        // Updates and reboots are when Android tends to revoke the full-screen permission.
        alerts.updateSetupWarnings()
    }

    /** Everything a JSON backup holds, read as one snapshot. */
    suspend fun exportBackup(): Backup = locked {
        val (medicines, doses) = backupDao.snapshot()
        Backup(
            exportedAt = clock(),
            settings = settings.current(),
            medicines = medicines,
            doses = doses,
            recentIntervals = settings.recentIntervals.first(),
        )
    }

    /**
     * Replaces every medicine, rule, dose and setting with [backup]'s, forgets the alert state
     * (snooze, stop for today, last alert), then reschedules everything as after a reboot: doses
     * due since the export are pending or missed under the usual rules, and courses that ended
     * meanwhile are deactivated.
     */
    suspend fun importBackup(backup: Backup) = locked {
        backupDao.replaceAll(backup.medicines, backup.doses)
        val known = backup.medicines.map { it.medicine.id }.toSet()
        settings.restore(backup.settings, backup.recentIntervals.filterKeys { it in known })
        syncAllLocked(clock(), zone())
        applyLocked()
    }

    /** Changes global settings through [change], then reschedules (repeat or group window may change). */
    suspend fun updateSettings(change: suspend (SettingsRepository) -> Unit) = locked {
        change(settings)
        applyLocked()
    }

    /**
     * Brings the stored state up to date with the clock: records missed doses and deactivates
     * medicines whose course ended.
     */
    suspend fun refresh() = locked {
        syncAllLocked(clock(), zone())
        applyLocked()
    }

    /**
     * Ends every state change: schedules the one exact alarm for the earliest trigger over all
     * medicines (or cancels it), updates or dismisses the ringing alarm as its group changes,
     * schedules the next heads-up banner and removes or shrinks a visible one that no longer
     * applies, and redraws the widget.
     */
    private suspend fun applyLocked() {
        val now = clock()
        val zone = zone()
        val global = settings.current()
        val window = global.groupWindowMinutes
        val inputs = loadAllInputs(global)
        val plan = ScheduleLogic.nextAlarm(inputs, now, zone, window)
        if (plan == null) alerts.cancelAlarm() else alerts.scheduleAlarm(plan.triggerAt)
        val ringing = ringingAlarm(inputs, now, zone, window)
        if (ringing == null) alerts.dismissAlarm() else alerts.updateRinging(ringing)
        alerts.scheduleHeadsUp(ScheduleLogic.nextHeadsUp(inputs, now, zone, window))
        alerts.updateHeadsUp(headsUpBanner(inputs, now, zone, window))
        alerts.refreshWidget()
    }

    private suspend fun ringingLocked(now: Long): RingingAlarm? {
        val global = settings.current()
        return ringingAlarm(loadAllInputs(global), now, zone(), global.groupWindowMinutes)
    }

    private suspend fun syncAllLocked(now: Long, zone: ZoneId) {
        medicineDao.all().filter { it.active }.forEach { syncLocked(it.id, now, zone) }
    }

    private suspend fun loadAllInputs(global: GlobalSettings): List<MedicineInput> =
        buildInputs(medicineDao.allWithRules(), doseDao.all(), global, settings.currentAlertStates())

    /**
     * Records [medicineId]'s missed doses at [now] and deactivates it if its course ended.
     * Returns true if it was deactivated.
     */
    private suspend fun syncLocked(medicineId: Long, now: Long, zone: ZoneId): Boolean {
        val input = loadInput(medicineId) ?: return false
        if (!input.medicine.active) return false
        recordMissed(input, ScheduleLogic.evaluate(input, now, zone).missedDueTimes, zone)
        if (!ScheduleLogic.shouldDeactivate(input, now, zone)) return false
        medicineDao.deactivate(medicineId)
        settings.clearAlertState(medicineId)
        return true
    }

    /** Records [dueTimes] of [input]'s medicine as missed, each with the offset it was computed with. */
    private suspend fun recordMissed(input: MedicineInput, dueTimes: List<Long>, zone: ZoneId) {
        if (dueTimes.isEmpty()) return
        doseDao.insertAll(
            dueTimes.map {
                DoseEvent(
                    medicineId = input.medicine.id,
                    status = DoseStatus.MISSED,
                    dueAt = it,
                    shiftMinutes = ScheduleLogic.shiftFor(input, it, zone),
                )
            },
        )
    }

    private suspend fun loadInput(medicineId: Long): MedicineInput? {
        val withRules = medicineDao.getWithRules(medicineId) ?: return null
        val medicine = withRules.medicine
        return MedicineInput(
            medicine = medicine,
            rules = withRules.rules,
            events = doseDao.forMedicine(medicineId),
            alertState = settings.currentAlertStates()[medicineId] ?: MedicineAlertState(),
            alert = resolveAlertSettings(settings.current(), medicine),
        )
    }

    /**
     * Whether saving changes when doses are due. Turning *Follow the time I take it* on or off
     * counts only when it changes the offset (turning it on keeps the usual times until a dose is
     * taken, so an overdue dose stays).
     */
    private suspend fun scheduleChanged(
        old: Medicine,
        oldRules: List<ScheduleRule>,
        new: Medicine,
        newRules: List<ScheduleRule>,
        zone: ZoneId,
    ): Boolean {
        if (old.startDate != new.startDate || oldRules.map { it.normalized() } != newRules.map { it.normalized() }) return true
        if (old.followsDose == new.followsDose) return false
        val events = doseDao.forMedicine(old.id)
        fun shift(medicine: Medicine) = ScheduleLogic.currentShift(MedicineInput(medicine, newRules, events), zone) ?: 0
        return shift(old) != shift(new)
    }

    private fun ScheduleRule.normalized() = copy(id = 0, medicineId = 0)

    private companion object {
        /** An alarm firing this close before a trigger rings for it (else it is stale). */
        const val FIRE_TOLERANCE_MS = 5_000L

        /** A heads-up alarm firing this close before its time shows the banner. */
        const val HEADS_UP_TOLERANCE_MS = 60_000L

        /** The amount taken as stored: trimmed, null when blank. */
        fun cleanAmount(amount: String?): String? = amount?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * The schedule of [medicine] restarts at [now]. "Every N days" counts from the start date,
     * else from the day it became active; that day is kept as the start date so the cycle does
     * not move.
     */
    private fun restartSchedule(medicine: Medicine, rules: List<ScheduleRule>, now: Long, zone: ZoneId): Medicine {
        val countsDays = rules.any { it.kind != RuleKind.AFTER_DOSE && it.days.kind == DayFilterKind.EVERY_N_DAYS }
        val startDate = medicine.startDate
            ?: if (countsDays) Instant.ofEpochMilli(medicine.activeSince).atZone(zone).toLocalDate() else null
        return medicine.copy(activeSince = now, startDate = startDate)
    }
}
