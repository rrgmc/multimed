package com.rangelreale.multimed.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Global alert settings; every change goes through the controller, which reschedules. */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.appContainer

    val settings: StateFlow<GlobalSettings?> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun update(change: suspend SettingsRepository.() -> Unit) = viewModelScope.launch {
        container.controller.updateSettings { it.change() }
    }

    fun setPreAlertMinutes(value: Int) = update { setPreAlertMinutes(value) }
    fun setRepeatMinutes(value: Int) = update { setRepeatMinutes(value) }
    fun setKeepRinging(value: Boolean) = update { setKeepRinging(value) }
    fun setAlarmSound(value: String?) = update { setAlarmSound(value) }
    fun setVibrate(value: Boolean) = update { setVibrate(value) }
    fun setRaiseVolume(value: Boolean) = update { setRaiseVolume(value) }
    fun setEarlyWindowMinutes(value: Int) = update { setEarlyWindowMinutes(value) }
    fun setGroupWindowMinutes(value: Int) = update { setGroupWindowMinutes(value) }
}
