package com.rangelreale.multimed.ui.home

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rangelreale.multimed.R
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.RuleKind
import com.rangelreale.multimed.data.resolveAlertSettings
import com.rangelreale.multimed.reminder.MedicineInput
import com.rangelreale.multimed.reminder.ScheduleLogic
import com.rangelreale.multimed.ui.Countdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId

/** A row of the Home list. */
data class HomeRow(
    val medicine: Medicine,
    val dueAt: Long,
    val overdue: Boolean,
    /** The medicine's heads-up minutes: the countdown turns red this long (+5 min) before. */
    val preAlertMinutes: Int,
)

/** A medicine that can be taken now; [afterDoseMinutes] is its AfterDose default, if any. */
data class TakeChoice(val medicine: Medicine, val afterDoseMinutes: Int?)

data class HomeState(
    val loaded: Boolean = false,
    /** The time the rows were computed for (refreshed each minute). */
    val now: Long = 0,
    val hasMedicines: Boolean = false,
    val overdue: List<HomeRow> = emptyList(),
    val upcoming: List<HomeRow> = emptyList(),
    /** Active medicines with nothing scheduled (AfterDose not started yet, or skipped). */
    val notScheduled: List<Medicine> = emptyList(),
    val choices: List<TakeChoice> = emptyList(),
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

    val state: StateFlow<HomeState> = combine(
        container.medicineDao.observeAllWithRules(),
        container.doseEventDao.observeAll(),
        container.settings.settings,
        container.settings.alertStates,
        // Each minute also records doses that became missed (history only; Home derives them).
        minutes.onEach { controller.refresh() },
    ) { medicines, events, settings, alertStates, now ->
        buildState(medicines, events, settings, alertStates, now, ZoneId.systemDefault())
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun take(medicine: Medicine, takenAt: Long) = viewModelScope.launch {
        val result = controller.takeDose(medicine.id, takenAt) ?: return@launch
        val app = getApplication<Application>()
        val text = if (result.courseEnded) R.string.dose_logged_course_ended else R.string.dose_logged
        Toast.makeText(app, app.getString(text, medicine.name), Toast.LENGTH_SHORT).show()
    }

    fun skip(row: HomeRow) = viewModelScope.launch { controller.skipDose(row.medicine.id, row.dueAt) }

    companion object {
        fun buildState(
            medicines: List<MedicineWithRules>,
            events: List<DoseEvent>,
            settings: GlobalSettings,
            alertStates: Map<Long, MedicineAlertState>,
            now: Long,
            zone: ZoneId,
        ): HomeState {
            val byMedicine = events.groupBy { it.medicineId }
            val active = medicines.filter { it.medicine.active }
            val inputs = active.map {
                MedicineInput(
                    medicine = it.medicine,
                    rules = it.rules,
                    events = byMedicine[it.medicine.id].orEmpty(),
                    alertState = alertStates[it.medicine.id] ?: MedicineAlertState(),
                    alert = resolveAlertSettings(settings, it.medicine),
                )
            }
            val byId = inputs.associateBy { it.medicine.id }
            val rows = ScheduleLogic.upcoming(inputs, now, zone).mapNotNull { dose ->
                val input = byId[dose.medicineId] ?: return@mapNotNull null
                HomeRow(input.medicine, dose.dueAt, dose.overdue, input.alert.preAlertMinutes)
            }
            val scheduled = rows.map { it.medicine.id }.toSet()
            return HomeState(
                loaded = true,
                now = now,
                hasMedicines = medicines.isNotEmpty(),
                overdue = rows.filter { it.overdue },
                upcoming = rows.filter { !it.overdue },
                notScheduled = active.map { it.medicine }.filter { it.id !in scheduled },
                choices = active.map { item ->
                    TakeChoice(item.medicine, item.rules.firstOrNull { it.kind == RuleKind.AFTER_DOSE }?.intervalMinutes)
                },
            )
        }
    }
}
