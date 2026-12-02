package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.DayFilterKind
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseEventDao
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.MedicineDao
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

/**
 * The single entry point for every state change: the UI (and, from M3, receivers and the alarm
 * screen) never write the database or the alert state directly. Each change runs under one
 * mutex, asks [ScheduleLogic] what to record, writes it, and ends in [applyLocked].
 *
 * @param clock current epoch millis.
 * @param zone the current time zone (read on every change, so a time-zone change applies).
 */
class ReminderController(
    private val medicineDao: MedicineDao,
    private val ruleDao: ScheduleRuleDao,
    private val doseDao: DoseEventDao,
    private val settings: SettingsRepository,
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
        val now = clock()
        val zone = zone()
        val input = loadInput(medicineId) ?: return@withLock null
        val match = ScheduleLogic.matchDose(input, takenAt, zone)
        recordMissed(medicineId, match.missedDueTimes)

        val afterDose = input.rules.firstOrNull { it.kind == RuleKind.AFTER_DOSE }
        val chosen = next ?: afterDose?.intervalMinutes?.let { NextDose.After(it) }
        val nextDueAt = if (afterDose != null && chosen != null) {
            ScheduleLogic.resolveNextDue(takenAt, chosen, now, zone)
        } else {
            null
        }
        doseDao.insert(
            DoseEvent(
                medicineId = medicineId,
                status = DoseStatus.TAKEN,
                dueAt = match.dueAt,
                takenAt = takenAt,
                nextDueAt = nextDueAt,
                intervalMinutes = if (nextDueAt != null) (chosen as? NextDose.After)?.minutes else null,
            ),
        )
        val ended = syncLocked(medicineId, now, zone)
        applyLocked()
        TakeResult(match.kind, match.dueAt, nextDueAt, ended)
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
        applyLocked()
    }

    /**
     * Brings the stored state up to date with the clock: records missed doses and deactivates
     * medicines whose course ended.
     */
    suspend fun refresh() = mutex.withLock {
        val now = clock()
        val zone = zone()
        medicineDao.all().filter { it.active }.forEach { syncLocked(it.id, now, zone) }
        applyLocked()
    }

    /**
     * Ends every state change. M3 fills it in: reschedule the one exact alarm for the earliest
     * trigger, the heads-up alarm, dismiss alerts that no longer apply, refresh the widget.
     */
    private suspend fun applyLocked() {
        // M3: AlarmScheduler / heads-up / widget refresh go here.
    }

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
