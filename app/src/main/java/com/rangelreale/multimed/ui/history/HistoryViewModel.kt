package com.rangelreale.multimed.ui.history

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.DoseAmount
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.RuleKind
import com.rangelreale.multimed.data.resolveAlertSettings
import com.rangelreale.multimed.reminder.MedicineInput
import com.rangelreale.multimed.reminder.ScheduleLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId

data class HistoryState(
    val loaded: Boolean = false,
    /** Every medicine, active first, then by name (filter chips and *Add past dose*). */
    val medicines: List<Medicine> = emptyList(),
    /** Medicines with at least one entry, for the filter chips. */
    val withHistory: List<Medicine> = emptyList(),
    /** The medicine filtered on, or null for all. */
    val filter: Long? = null,
    val days: List<HistoryDay> = emptyList(),
    /** The engine inputs of every medicine (active or not), for [HistoryViewModel.suggestDueAt]. */
    val inputs: Map<Long, MedicineInput> = emptyMap(),
)

/** One-off results the screen shows in its snackbar. */
sealed interface HistoryMessage {
    /** [event] was deleted: offer Undo. */
    data class Deleted(val event: DoseEvent) : HistoryMessage

    /** A correction was refused (e.g. a time in the future, or the entry is gone). */
    data object Failed : HistoryMessage
}

class HistoryViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.appContainer
    private val controller = container.controller
    private val filter = MutableStateFlow<Long?>(null)
    private val _messages = MutableSharedFlow<HistoryMessage>(extraBufferCapacity = 4)
    val messages: SharedFlow<HistoryMessage> = _messages

    val state: StateFlow<HistoryState> = combine(
        container.medicineDao.observeAllWithRules(),
        container.doseEventDao.observeAll(),
        container.settings.settings,
        filter,
    ) { medicines, events, settings, filter ->
        buildState(medicines, events, settings, filter, ZoneId.systemDefault())
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryState())

    init {
        // Records doses that became missed since the app last looked.
        viewModelScope.launch { controller.refresh() }
    }

    fun setFilter(medicineId: Long?) {
        filter.value = medicineId
    }

    /** The due time a past dose of [medicineId] taken at [takenAt] most likely answered. */
    fun suggestDueAt(medicineId: Long, takenAt: Long): Long? =
        state.value.inputs[medicineId]?.let { ScheduleLogic.suggestDueAt(it, takenAt, ZoneId.systemDefault()) }

    fun editTime(event: DoseEvent, takenAt: Long) = correct { controller.editTakenTime(event.id, takenAt) }

    fun changeStatus(event: DoseEvent, status: DoseStatus, takenAt: Long? = null) =
        correct { controller.changeStatus(event.id, status, takenAt) }

    fun editAmount(event: DoseEvent, amount: DoseAmount?) = correct { controller.editAmount(event.id, amount) }

    fun addPastDose(medicineId: Long, takenAt: Long, dueAt: Long?, amount: DoseAmount?) =
        correct { controller.addPastDose(medicineId, takenAt, dueAt, amount) }

    fun delete(event: DoseEvent) = viewModelScope.launch {
        val deleted = controller.deleteDose(event.id)
        _messages.emit(if (deleted != null) HistoryMessage.Deleted(deleted) else HistoryMessage.Failed)
    }

    fun restore(event: DoseEvent) = viewModelScope.launch { controller.restoreDose(event) }

    /** Runs a correction in the view model's scope (it outlives the screen) and reports a refusal. */
    private fun correct(correction: suspend () -> Boolean) = viewModelScope.launch {
        if (!correction()) _messages.emit(HistoryMessage.Failed)
    }

    companion object {
        fun buildState(
            medicines: List<MedicineWithRules>,
            events: List<DoseEvent>,
            settings: GlobalSettings,
            filter: Long?,
            zone: ZoneId,
        ): HistoryState {
            val sorted = medicines.sortedWith(compareBy({ !it.medicine.active }, { it.medicine.name.lowercase() }))
            val byId = sorted.associate { it.medicine.id to it.medicine }
            val eventsByMedicine = events.groupBy { it.medicineId }
            // A filter on a medicine that no longer exists shows everything.
            val effectiveFilter = filter?.takeIf { it in byId }
            val onDemand = sorted.filter { item -> item.rules.all { it.kind == RuleKind.AFTER_DOSE } }.mapTo(HashSet()) { it.medicine.id }
            val entries = HistoryLogic.entries(events, byId, effectiveFilter, onDemand)
            return HistoryState(
                loaded = true,
                medicines = sorted.map { it.medicine },
                withHistory = sorted.map { it.medicine }.filter { it.id in eventsByMedicine },
                filter = effectiveFilter,
                days = HistoryLogic.byDay(entries, zone),
                inputs = sorted.associate {
                    it.medicine.id to MedicineInput(
                        medicine = it.medicine,
                        rules = it.rules,
                        events = eventsByMedicine[it.medicine.id].orEmpty(),
                        alert = resolveAlertSettings(settings, it.medicine),
                    )
                },
            )
        }
    }
}
