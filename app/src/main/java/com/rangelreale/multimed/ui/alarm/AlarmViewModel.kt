package com.rangelreale.multimed.ui.alarm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.RuleKind
import com.rangelreale.multimed.reminder.ScheduleLogic
import com.rangelreale.multimed.reminder.buildInputs
import com.rangelreale.multimed.ui.Countdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * One medicine on the alarm screen. Take opens the take sheet ([opensTakeSheet]) for an
 * [afterDose] medicine (to choose the next dose) and one whose dose varies (to say how much).
 */
data class AlarmRow(val medicine: Medicine, val dueAt: Long, val afterDose: Boolean = false) {
    val opensTakeSheet: Boolean get() = afterDose || medicine.variableDose
}

data class AlarmUiState(val loaded: Boolean = false, val now: Long = 0, val rows: List<AlarmRow> = emptyList())

/** The alarm screen: the doses ringing now (the alarm's group), and their actions. */
class AlarmViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.appContainer
    private val controller = container.controller

    /** Emits the current time now and at every whole minute (a snooze may end, a dose come due). */
    private val minutes: Flow<Long> = flow {
        while (true) {
            val now = System.currentTimeMillis()
            emit(now)
            delay(Countdown.untilNextMinute(now))
        }
    }

    val state: StateFlow<AlarmUiState> = combine(
        container.medicineDao.observeAllWithRules(),
        container.doseEventDao.observeAll(),
        container.settings.settings,
        container.settings.alertStates,
        minutes,
    ) { medicines, events, settings, alertStates, _ ->
        // The clock is read here, not taken from the ticker, so a change is judged at its time.
        val now = System.currentTimeMillis()
        val inputs = buildInputs(medicines, events, settings, alertStates)
        val byId = inputs.associateBy { it.medicine.id }
        val rows = ScheduleLogic.ringing(inputs, now, ZoneId.systemDefault(), settings.groupWindowMinutes)
            .mapNotNull { dose ->
                byId[dose.medicineId]?.let { input ->
                    AlarmRow(input.medicine, dose.dueAt, afterDose = input.rules.any { it.kind == RuleKind.AFTER_DOSE })
                }
            }
        AlarmUiState(loaded = true, now = now, rows = rows)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlarmUiState())

    /** Logs the dose taken now (rows that [AlarmRow.opensTakeSheet] go through the take sheet). */
    fun take(row: AlarmRow) = viewModelScope.launch { controller.takeDose(row.medicine.id, System.currentTimeMillis()) }

    fun stopForToday(row: AlarmRow) = viewModelScope.launch { controller.stopForToday(row.medicine.id) }

    fun skip(row: AlarmRow) = viewModelScope.launch { controller.skipDose(row.medicine.id, row.dueAt) }

    fun snooze(row: AlarmRow, minutes: Int) = viewModelScope.launch { controller.snooze(row.medicine.id, minutes) }

    fun takeAll() = viewModelScope.launch { controller.takeAll() }

    fun snoozeAll(minutes: Int) = viewModelScope.launch { controller.snoozeAll(minutes) }
}
