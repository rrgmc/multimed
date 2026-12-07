package com.rangelreale.multimed.ui.medicines

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rangelreale.multimed.R
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineWithRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * The medicine being edited; errors show only after the first attempt to save. [initial] is the
 * draft as opened, to tell whether leaving would discard changes.
 */
data class EditorState(
    val draft: MedicineDraft,
    val showErrors: Boolean = false,
    val saving: Boolean = false,
    val initial: MedicineDraft = draft,
) {
    fun errors(today: LocalDate = LocalDate.now()): List<DraftError> = draft.errors(today)

    /** True when the draft differs from what was opened. */
    val changed: Boolean get() = draft != initial
}

class MedicinesViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.appContainer
    private val controller = container.controller

    /** Every medicine, active first, then by name. */
    val medicines: StateFlow<List<MedicineWithRules>?> = container.medicineDao.observeAllWithRules()
        .map { list -> list.sortedBy { !it.medicine.active } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The global alert defaults the editor shows next to each override. */
    val settings: StateFlow<GlobalSettings> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GlobalSettings())

    private val _editor = MutableStateFlow<EditorState?>(null)

    /** The open editor, or null when the list shows. */
    val editor: StateFlow<EditorState?> = _editor.asStateFlow()

    fun add() {
        _editor.value = EditorState(MedicineDraft())
    }

    fun edit(id: Long) = viewModelScope.launch {
        val item = container.medicineDao.getWithRules(id) ?: return@launch
        _editor.value = EditorState(MedicineDraft.from(item))
    }

    fun updateDraft(change: (MedicineDraft) -> MedicineDraft) {
        _editor.update { it?.copy(draft = change(it.draft)) }
    }

    fun closeEditor() {
        _editor.value = null
    }

    /**
     * Saves the draft through the controller, or shows its errors. A changed *Active* switch is
     * applied after the save, so a new end date or dose count can let an ended course reactivate.
     */
    fun save() {
        val state = _editor.value ?: return
        if (state.saving) return
        if (state.errors().isNotEmpty()) {
            _editor.value = state.copy(showErrors = true)
            return
        }
        _editor.value = state.copy(saving = true)
        viewModelScope.launch {
            val draft = state.draft
            val medicine = draft.toMedicine(System.currentTimeMillis())
            val id = controller.saveMedicine(medicine, draft.toRules())
            if (draft.activeChanged && id != 0L && !controller.setActive(id, draft.active)) showReactivateFailed(medicine.name)
            _editor.value = null
        }
    }

    fun setActive(medicine: Medicine, active: Boolean) = viewModelScope.launch {
        if (!controller.setActive(medicine.id, active)) showReactivateFailed(medicine.name)
    }

    private fun showReactivateFailed(name: String) {
        val app = getApplication<Application>()
        Toast.makeText(app, app.getString(R.string.reactivate_failed, name), Toast.LENGTH_LONG).show()
    }

    fun delete(medicine: Medicine) = viewModelScope.launch { controller.deleteMedicine(medicine.id) }
}
