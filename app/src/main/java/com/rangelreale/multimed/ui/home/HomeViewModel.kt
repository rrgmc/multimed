package com.rangelreale.multimed.ui.home

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rangelreale.multimed.R
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.DoseAmount
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.RecentIntervals
import com.rangelreale.multimed.data.RuleKind
import com.rangelreale.multimed.reminder.ActiveDose
import com.rangelreale.multimed.reminder.NextDose
import com.rangelreale.multimed.reminder.ScheduleLogic
import com.rangelreale.multimed.reminder.buildInputs
import com.rangelreale.multimed.ui.Countdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.time.ZoneId

/** A row of the Home list. */
data class HomeRow(
    val medicine: Medicine,
    val dueAt: Long,
    val overdue: Boolean,
    /** The medicine's heads-up minutes: the countdown turns red this long (+5 min) before. */
    val preAlertMinutes: Int,
    /** An overdue dose that was snoozed, or the next dose postponed: when it rings. */
    val snoozedUntil: Long? = null,
    /** The medicine's next dose (not due yet, nothing overdue): it can be skipped or postponed. */
    val isNext: Boolean = false,
    /** The usual due time when following the time taken moved [dueAt], else null. */
    val usualAt: Long? = null,
)

/**
 * A medicine that can be taken now. An [afterDose] medicine chooses its next dose when taken:
 * [defaultMinutes] (its rule's interval) preselected, [quickChoices] offered. [canStop]: it has a dose
 * scheduled and is not stopped for today yet, so *stop for today* would change something.
 */
data class TakeChoice(
    val medicine: Medicine,
    val afterDose: Boolean = false,
    val defaultMinutes: Int = 0,
    val quickChoices: List<Int> = emptyList(),
    val canStop: Boolean = false,
)

/**
 * An AfterDose medicine's planned next dose, for *Edit next reminder*: the last dose
 * ([lastTakenAt]) planned [plannedAt], as [plannedMinutes] after it or (null) a clock time.
 */
data class NextReminderInfo(
    val choice: TakeChoice,
    val lastTakenAt: Long,
    val plannedAt: Long,
    val plannedMinutes: Int?,
)

/**
 * A medicine stopped for today. AfterDose: [effectEndsAt] is its planned next dose (null if it
 * has none), and it stays stopped until a dose is logged. Fixed rules: [nextDueAt] is when it
 * resumes.
 */
data class StoppedRow(
    val medicine: Medicine,
    val afterDose: Boolean,
    val effectEndsAt: Long?,
    val nextDueAt: Long?,
    val preAlertMinutes: Int,
)

data class HomeState(
    val loaded: Boolean = false,
    /** The time the rows were computed for (refreshed each minute). */
    val now: Long = 0,
    val hasMedicines: Boolean = false,
    val overdue: List<HomeRow> = emptyList(),
    val upcoming: List<HomeRow> = emptyList(),
    /** Active medicines with nothing scheduled (AfterDose not started yet, or skipped). */
    val notScheduled: List<Medicine> = emptyList(),
    /** Medicines stopped for today (not listed under upcoming or not scheduled). */
    val stopped: List<StoppedRow> = emptyList(),
    val choices: List<TakeChoice> = emptyList(),
    /** AfterDose medicines whose next dose can be edited, by medicine id. */
    val nextReminders: Map<Long, NextReminderInfo> = emptyMap(),
    /** When each medicine's last dose was taken, by medicine id. */
    val lastTakenAt: Map<Long, Long> = emptyMap(),
    /** The doses still in effect of each AfterDose medicine whose doses overlap, by medicine id. */
    val overlapping: Map<Long, List<ActiveDose>> = emptyMap(),
)

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.appContainer
    private val controller = container.controller

    /** Emits the current time now and at every whole minute. */
    private val minutes: Flow<Long> = flow {
        while (true) {
            val now = System.currentTimeMillis()
            emit(now)
            delay(Countdown.untilNextMinute(now))
        }
    }

    private val settingsAndState = combine(
        container.settings.settings,
        container.settings.alertStates,
        container.settings.recentIntervals,
    ) { settings, alertStates, recent -> Triple(settings, alertStates, recent) }

    val state: StateFlow<HomeState> = combine(
        container.medicineDao.observeAllWithRules(),
        container.doseEventDao.observeAll(),
        settingsAndState,
        // Each minute also records doses that became missed (history only; Home derives them).
        minutes.onEach { controller.refresh() },
    ) { medicines, events, (settings, alertStates, recent), now ->
        buildState(medicines, events, settings, alertStates, recent, now, ZoneId.systemDefault())
    }.flowOn(Dispatchers.Default)
        .homeStateIn(viewModelScope)

    fun take(medicine: Medicine, takenAt: Long, next: NextDose?, stopForToday: Boolean = false, amount: DoseAmount? = null) = viewModelScope.launch {
        val result = controller.takeDose(medicine.id, takenAt, next, stopForToday, amount) ?: return@launch
        val app = getApplication<Application>()
        val text = when {
            result.courseEnded -> R.string.dose_logged_course_ended
            stopForToday -> R.string.dose_logged_stopped
            else -> R.string.dose_logged
        }
        Toast.makeText(app, app.getString(text, medicine.name), Toast.LENGTH_SHORT).show()
    }

    fun skip(row: HomeRow) = viewModelScope.launch { controller.skipDose(row.medicine.id, row.dueAt) }

    fun snooze(row: HomeRow, minutes: Int) = viewModelScope.launch { controller.snooze(row.medicine.id, minutes) }

    fun postpone(row: HomeRow, minutes: Int) = viewModelScope.launch {
        controller.postpone(row.medicine.id, row.dueAt, minutes)
    }

    fun postponeUntil(row: HomeRow, until: Long) = viewModelScope.launch {
        controller.postponeUntil(row.medicine.id, row.dueAt, until)
    }

    fun editNextReminder(medicine: Medicine, next: NextDose) = viewModelScope.launch {
        controller.editNextReminder(medicine.id, next)
    }

    fun stopForToday(medicine: Medicine) = viewModelScope.launch { controller.stopForToday(medicine.id) }

    /** The take sheet's *Stop for today without a dose*: says so, as logging a dose does. */
    fun stopWithoutDose(medicine: Medicine) = viewModelScope.launch {
        controller.stopForToday(medicine.id)
        val app = getApplication<Application>()
        Toast.makeText(app, app.getString(R.string.stopped_for_today, medicine.name), Toast.LENGTH_SHORT).show()
    }

    fun resume(medicine: Medicine) = viewModelScope.launch { controller.resume(medicine.id) }

    companion object {
        /** Default duration offered for an AfterDose rule without one. */
        private const val FALLBACK_MINUTES = 60

        fun buildState(
            medicines: List<MedicineWithRules>,
            events: List<DoseEvent>,
            settings: GlobalSettings,
            alertStates: Map<Long, MedicineAlertState>,
            recentIntervals: Map<Long, List<Int>>,
            now: Long,
            zone: ZoneId,
        ): HomeState {
            val active = medicines.filter { it.medicine.active }
            val inputs = buildInputs(active, events, settings, alertStates)
            val byId = inputs.associateBy { it.medicine.id }
            val statuses = inputs.associate { it.medicine.id to ScheduleLogic.evaluate(it, now, zone) }
            val stoppedIds = statuses.filterValues { it.stopped }.keys
            val rows = ScheduleLogic.upcoming(inputs, now, zone).mapNotNull { dose ->
                val input = byId[dose.medicineId] ?: return@mapNotNull null
                val status = statuses.getValue(dose.medicineId)
                val isNext = !dose.overdue && status.pendingDueAt == null && !status.stopped && status.nextDueAt == dose.dueAt
                val snoozedUntil = if (dose.overdue) dose.snoozedUntil else status.snoozedUntil.takeIf { isNext }
                HomeRow(
                    input.medicine,
                    dose.dueAt,
                    dose.overdue,
                    input.alert.preAlertMinutes,
                    snoozedUntil?.takeIf { it > now },
                    isNext,
                    dose.usualAt,
                )
            }
            val scheduled = rows.map { it.medicine.id }.toSet()
            val choices = active.map { item ->
                val rule = item.rules.firstOrNull { it.kind == RuleKind.AFTER_DOSE }
                val canStop = item.medicine.id in scheduled && item.medicine.id !in stoppedIds
                if (rule == null) {
                    TakeChoice(item.medicine, canStop = canStop)
                } else {
                    val default = rule.intervalMinutes?.takeIf { it > 0 } ?: FALLBACK_MINUTES
                    val recent = recentIntervals[item.medicine.id].orEmpty()
                    TakeChoice(item.medicine, afterDose = true, default, RecentIntervals.quickChoices(default, recent), canStop)
                }
            }
            val nextReminders = choices.filter { it.afterDose }.mapNotNull { choice ->
                val planned = ScheduleLogic.plannedDose(byId[choice.medicine.id]?.events.orEmpty()) ?: return@mapNotNull null
                val takenAt = planned.takenAt ?: return@mapNotNull null
                val plannedAt = planned.nextDueAt ?: return@mapNotNull null
                choice.medicine.id to NextReminderInfo(choice, takenAt, plannedAt, planned.intervalMinutes)
            }.toMap()
            return HomeState(
                loaded = true,
                now = now,
                hasMedicines = medicines.isNotEmpty(),
                overdue = rows.filter { it.overdue },
                upcoming = rows.filter { !it.overdue && it.medicine.id !in stoppedIds },
                notScheduled = active.map { it.medicine }.filter { it.id !in scheduled && it.id !in stoppedIds },
                stopped = inputs.filter { it.medicine.id in stoppedIds }.map { input ->
                    val status = statuses.getValue(input.medicine.id)
                    val afterDose = input.rules.any { it.kind == RuleKind.AFTER_DOSE }
                    StoppedRow(input.medicine, afterDose, status.effectEndsAt, status.nextDueAt, input.alert.preAlertMinutes)
                },
                choices = choices,
                nextReminders = nextReminders,
                lastTakenAt = events.filter { it.status == DoseStatus.TAKEN }
                    .mapNotNull { event -> event.takenAt?.let { event.medicineId to it } }
                    .groupBy({ it.first }, { it.second })
                    .mapValues { (_, times) -> times.max() },
                overlapping = inputs.associate { it.medicine.id to ScheduleLogic.overlappingDoses(it, now) }
                    .filterValues { it.isNotEmpty() },
            )
        }
    }
}
