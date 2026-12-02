package com.rangelreale.multimed.ui.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.Backup
import com.rangelreale.multimed.data.BackupCodec
import com.rangelreale.multimed.data.BackupFormatException
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** What a backup action ended in, shown as a short message. */
enum class BackupMessage { EXPORTED, EXPORT_FAILED, IMPORTED, IMPORT_INVALID, IMPORT_FAILED }

/**
 * Global alert settings and the JSON backup; every change goes through the controller, which
 * reschedules.
 */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app.appContainer

    val settings: StateFlow<GlobalSettings?> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A backup read from a file, waiting for the user to confirm the import. */
    private val _pendingImport = MutableStateFlow<Backup?>(null)
    val pendingImport: StateFlow<Backup?> = _pendingImport

    private val _messages = MutableSharedFlow<BackupMessage>(extraBufferCapacity = 4)
    val messages: SharedFlow<BackupMessage> = _messages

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

    /** Writes a backup of everything to [uri] (from the system file picker). */
    fun export(uri: Uri) = viewModelScope.launch {
        val ok = try {
            val text = BackupCodec.encode(container.controller.exportBackup())
            withContext(Dispatchers.IO) {
                val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                    ?: throw IOException("cannot open $uri")
                out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }
            true
        } catch (e: IOException) {
            false
        } catch (e: SecurityException) {
            false
        }
        _messages.emit(if (ok) BackupMessage.EXPORTED else BackupMessage.EXPORT_FAILED)
    }

    /** Reads a backup from [uri]; a valid one waits in [pendingImport] for confirmation. */
    fun readImport(uri: Uri) = viewModelScope.launch {
        try {
            val text = withContext(Dispatchers.IO) {
                val input = getApplication<Application>().contentResolver.openInputStream(uri)
                    ?: throw IOException("cannot open $uri")
                input.use { it.readBytes().toString(Charsets.UTF_8) }
            }
            _pendingImport.value = withContext(Dispatchers.Default) { BackupCodec.decode(text) }
        } catch (e: BackupFormatException) {
            _messages.emit(BackupMessage.IMPORT_INVALID)
        } catch (e: IOException) {
            _messages.emit(BackupMessage.IMPORT_FAILED)
        } catch (e: SecurityException) {
            _messages.emit(BackupMessage.IMPORT_FAILED)
        }
    }

    /** Replaces everything with the confirmed backup. */
    fun confirmImport() = viewModelScope.launch {
        val backup = _pendingImport.value ?: return@launch
        _pendingImport.value = null
        container.controller.importBackup(backup)
        _messages.emit(BackupMessage.IMPORTED)
    }

    fun cancelImport() {
        _pendingImport.value = null
    }
}
