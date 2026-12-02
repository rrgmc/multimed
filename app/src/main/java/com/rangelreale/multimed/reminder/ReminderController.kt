package com.rangelreale.multimed.reminder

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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val settings: SettingsRepository,
    private val alerts: AlertEffects,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val mutex = Mutex()

    /**
     * Logs a dose of [medicineId] taken at [takenAt]. It answers the pending dose, satisfies the
     * next fixed one when early enough, or is recorded as an extra dose ([ScheduleLogic.matchDose]);
     * occurrences it supersedes are recorded as missed. For an AfterDose medicine [next] sets the
     * next reminder (default: the rule's interval after [takenAt]). Returns null if the medicine
     * no longer exists.
     */
    suspend fun takeDose(medicineId: Long, takenAt: Long, next: NextDose? = null): TakeResult? = mutex.withLock {
        val result = takeLocked(medicineId, takenAt, next)
        applyLocked()
        result
    }

    /** Takes every dose ringing now, at now (AfterDose: the rule's default next interval). */
    suspend fun takeAll() = mutex.withLock {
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
    private suspend fun takeLocked(medicineId: Long, takenAt: Long, next: NextDose?): TakeResult? {
        val now = clock()
        val zone = zone()
        val input = loadInput(medicineId) ?: return null
        val match = ScheduleLogic.matchDose(input, takenAt, zone)
        recordMissed(medicineId, match.missedDueTimes)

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
                nextDueAt = nextDueAt,
                intervalMinutes = if (nextDueAt != null) (chosen as? NextDose.After)?.minutes else null,
                // The first dose after "stop for today": the gap since the previous one is meaningless.
                startsSession = stopped && afterDose != null,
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
     * duration becomes the most recent one; a snooze is dropped and a stop for today cleared, as
     * in tdtt. Returns the new due time, or null if no dose planned one yet.
     */
    suspend fun editNextReminder(medicineId: Long, next: NextDose): Long? = mutex.withLock {
        val now = clock()
        val zone = zone()
        val input = loadInput(medicineId) ?: return@withLock null
        if (input.rules.none { it.kind == RuleKind.AFTER_DOSE }) return@withLock null
        val planned = ScheduleLogic.plannedDose(input.events) ?: return@withLock null
        val takenAt = planned.takenAt ?: return@withLock null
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
    suspend fun stopForToday(medicineId: Long) = mutex.withLock {
        val now = clock()
        val zone = zone()
        // Doses already superseded before the stop are missed, as they would be without it.
        syncLocked(medicineId, now, zone)
        if (medicineDao.get(medicineId)?.active != true) return@withLock
        settings.updateAlertState(medicineId) { it.copy(stoppedAt = now, snoozedDueAt = null, snoozedUntil = null) }
        applyLocked()
    }

    /**
     * Ends *stop for today* now (Home's Resume). The fixed doses it hid until now are recorded as
     * skipped, so they neither ring nor count as missed; later ones ring as usual. An AfterDose
     * dose planned before the stop is due again (overdue if its time passed).
     */
    suspend fun resume(medicineId: Long) = mutex.withLock {
        val now = clock()
        val zone = zone()
        val input = loadInput(medicineId) ?: return@withLock
        resumeLocked(input, now, zone)
        applyLocked()
    }

    private suspend fun resumeLocked(input: MedicineInput, now: Long, zone: ZoneId) {
        if (input.alertState.stoppedAt == null) return
        val id = input.medicine.id
        if (ScheduleLogic.evaluate(input, now, zone).stopped) {
            val skipped = ScheduleLogic.stoppedFixedDueTimes(input, now, zone)
            if (skipped.isNotEmpty()) {
                doseDao.insertAll(skipped.map { DoseEvent(medicineId = id, status = DoseStatus.SKIPPED, dueAt = it) })
            }
        }
        settings.updateAlertState(id) { it.copy(stoppedAt = null) }
    }

    /** Skips the occurrence of [medicineId] due at [dueAt]; earlier unanswered ones become missed. */
    suspend fun skipDose(medicineId: Long, dueAt: Long) = mutex.withLock {
        val now = clock()
        val zone = zone()
        val input = loadInput(medicineId) ?: return@withLock
        val status = ScheduleLogic.evaluate(input, now, zone)
        recordMissed(medicineId, status.missedDueTimes.filter { it < dueAt })
        doseDao.insert(DoseEvent(medicineId = medicineId, status = DoseStatus.SKIPPED, dueAt = dueAt))
        syncLocked(medicineId, now, zone)
        applyLocked()
    }

    /**
     * Inserts ([Medicine.id] 0) or updates a medicine and replaces its rules. A new medicine is
     * active from now. When the schedule of an active medicine changes, its unanswered doses so
     * far are recorded as missed first, and the new schedule applies from now on, so a time
     * added before now does not show as overdue. Returns the medicine's id.
     */
    suspend fun saveMedicine(medicine: Medicine, rules: List<ScheduleRule>): Long = mutex.withLock {
        val now = clock()
        val zone = zone()
        val id = if (medicine.id == 0L) {
            medicineDao.insert(medicine.copy(active = true, activeSince = now))
        } else {
            val old = medicineDao.getWithRules(medicine.id) ?: return@withLock 0L
            var updated = medicine.copy(active = old.medicine.active, activeSince = old.medicine.activeSince)
            if (updated.active && scheduleChanged(old.medicine, old.rules, updated, rules)) {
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
    suspend fun setActive(medicineId: Long, active: Boolean): Boolean = mutex.withLock {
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
    suspend fun deleteMedicine(medicineId: Long) = mutex.withLock {
        medicineDao.delete(medicineId)
        settings.clearAlertState(medicineId)
        settings.forgetIntervals(medicineId)
        applyLocked()
    }

    /**
     * Snoozes [medicineId]'s ringing dose (the pending one, or the next one when it rang early
     * with its group) for [minutes]; it rings again then, unless answered first.
     */
    suspend fun snooze(medicineId: Long, minutes: Int) = mutex.withLock {
        val now = clock()
        val input = loadInput(medicineId) ?: return@withLock
        val status = ScheduleLogic.evaluate(input, now, zone())
        val dueAt = status.pendingDueAt ?: status.nextDueAt ?: return@withLock
        snoozeLocked(medicineId, dueAt, now, minutes)
        applyLocked()
    }

    /** Snoozes every dose ringing now for [minutes]. */
    suspend fun snoozeAll(minutes: Int) = mutex.withLock {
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
    suspend fun onAlarmFired() = mutex.withLock {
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
    suspend fun onHeadsUp() = mutex.withLock {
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
    suspend fun hideHeadsUp(doses: List<DueDose>) = mutex.withLock {
        doses.forEach { dose -> settings.updateAlertState(dose.medicineId) { it.copy(preAlertShownFor = dose.dueAt) } }
        alerts.hideHeadsUp()
        applyLocked()
    }

    /**
     * Re-schedules everything from the stored state (boot, app update, clock or time-zone change,
     * exact-alarm permission granted, app start) and refreshes the fix-it warnings.
     */
    suspend fun reschedule() = mutex.withLock {
        syncAllLocked(clock(), zone())
        applyLocked()
        // Updates and reboots are when Android tends to revoke the full-screen permission.
        alerts.updateSetupWarnings()
    }

    /** Changes global settings through [change], then reschedules (repeat or group window may change). */
    suspend fun updateSettings(change: suspend (SettingsRepository) -> Unit) = mutex.withLock {
        change(settings)
        applyLocked()
    }

    /**
     * Brings the stored state up to date with the clock: records missed doses and deactivates
     * medicines whose course ended.
     */
    suspend fun refresh() = mutex.withLock {
        syncAllLocked(clock(), zone())
        applyLocked()
    }

    /**
     * Ends every state change: schedules the one exact alarm for the earliest trigger over all
     * medicines (or cancels it), updates or dismisses the ringing alarm as its group changes,
     * schedules the next heads-up banner and removes or shrinks a visible one that no longer
     * applies, and calls the widget (M7) hook.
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
        recordMissed(medicineId, ScheduleLogic.evaluate(input, now, zone).missedDueTimes)
        if (!ScheduleLogic.shouldDeactivate(input, now, zone)) return false
        medicineDao.deactivate(medicineId)
        settings.clearAlertState(medicineId)
        return true
    }

    private suspend fun recordMissed(medicineId: Long, dueTimes: List<Long>) {
        if (dueTimes.isEmpty()) return
        doseDao.insertAll(dueTimes.map { DoseEvent(medicineId = medicineId, status = DoseStatus.MISSED, dueAt = it) })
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

    private fun scheduleChanged(old: Medicine, oldRules: List<ScheduleRule>, new: Medicine, newRules: List<ScheduleRule>) =
        old.startDate != new.startDate || oldRules.map { it.normalized() } != newRules.map { it.normalized() }

    private fun ScheduleRule.normalized() = copy(id = 0, medicineId = 0)

    private companion object {
        /** An alarm firing this close before a trigger rings for it (else it is stale). */
        const val FIRE_TOLERANCE_MS = 5_000L

        /** A heads-up alarm firing this close before its time shows the banner (as in tdtt). */
        const val HEADS_UP_TOLERANCE_MS = 60_000L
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
