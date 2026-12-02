package com.rangelreale.multimed.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** Global settings and the transient per-medicine alert state, kept in DataStore. */
class SettingsRepository(private val context: Context) {
    private object Keys {
        val preAlertMinutes = intPreferencesKey("pre_alert_minutes")
        val repeatMinutes = intPreferencesKey("repeat_minutes")
        val keepRinging = booleanPreferencesKey("keep_ringing")
        val alarmSound = stringPreferencesKey("alarm_sound")
        val vibrate = booleanPreferencesKey("vibrate")
        val raiseVolume = booleanPreferencesKey("raise_volume")
        val earlyWindowMinutes = intPreferencesKey("early_window_minutes")
        val groupWindowMinutes = intPreferencesKey("group_window_minutes")
        val alertStates = stringPreferencesKey("alert_states")
        val recentIntervals = stringPreferencesKey("recent_intervals")
    }

    val settings: Flow<GlobalSettings> = context.dataStore.data.map { it.toSettings() }

    /** Alert state of every medicine that has any (missing = all null). */
    val alertStates: Flow<Map<Long, MedicineAlertState>> =
        context.dataStore.data.map { AlertStateCodec.decode(it[Keys.alertStates]) }

    /** Each medicine's recently chosen AfterDose durations, most recent first (see [RecentIntervals]). */
    val recentIntervals: Flow<Map<Long, List<Int>>> =
        context.dataStore.data.map { RecentIntervals.decode(it[Keys.recentIntervals]) }

    suspend fun current(): GlobalSettings = settings.first()

    suspend fun currentAlertStates(): Map<Long, MedicineAlertState> = alertStates.first()

    private fun Preferences.toSettings(): GlobalSettings {
        val defaults = GlobalSettings()
        return GlobalSettings(
            preAlertMinutes = this[Keys.preAlertMinutes] ?: defaults.preAlertMinutes,
            repeatMinutes = this[Keys.repeatMinutes] ?: defaults.repeatMinutes,
            keepRinging = this[Keys.keepRinging] ?: defaults.keepRinging,
            alarmSound = this[Keys.alarmSound],
            vibrate = this[Keys.vibrate] ?: defaults.vibrate,
            raiseVolume = this[Keys.raiseVolume] ?: defaults.raiseVolume,
            earlyWindowMinutes = this[Keys.earlyWindowMinutes] ?: defaults.earlyWindowMinutes,
            groupWindowMinutes = this[Keys.groupWindowMinutes] ?: defaults.groupWindowMinutes,
        )
    }

    /** Tests only: DataStore instances outlive Robolectric's per-test application. */
    @VisibleForTesting
    suspend fun clear() {
        context.dataStore.edit { it.clear() }
    }

    suspend fun setPreAlertMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.preAlertMinutes] = minutes }
    }

    suspend fun setRepeatMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.repeatMinutes] = minutes }
    }

    suspend fun setKeepRinging(value: Boolean) {
        context.dataStore.edit { it[Keys.keepRinging] = value }
    }

    suspend fun setAlarmSound(uri: String?) {
        context.dataStore.edit {
            if (uri == null) it.remove(Keys.alarmSound) else it[Keys.alarmSound] = uri
        }
    }

    suspend fun setVibrate(value: Boolean) {
        context.dataStore.edit { it[Keys.vibrate] = value }
    }

    suspend fun setRaiseVolume(value: Boolean) {
        context.dataStore.edit { it[Keys.raiseVolume] = value }
    }

    suspend fun setEarlyWindowMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.earlyWindowMinutes] = minutes }
    }

    suspend fun setGroupWindowMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.groupWindowMinutes] = minutes }
    }

    /** Atomically changes the alert state of one medicine. */
    suspend fun updateAlertState(medicineId: Long, change: (MedicineAlertState) -> MedicineAlertState) {
        context.dataStore.edit { prefs ->
            val states = AlertStateCodec.decode(prefs[Keys.alertStates]).toMutableMap()
            states[medicineId] = change(states[medicineId] ?: MedicineAlertState())
            prefs[Keys.alertStates] = AlertStateCodec.encode(states)
        }
    }

    suspend fun currentRecentIntervals(medicineId: Long): List<Int> = recentIntervals.first()[medicineId].orEmpty()

    /** Makes [minutes] the most recent AfterDose duration of [medicineId]. */
    suspend fun rememberInterval(medicineId: Long, minutes: Int) {
        context.dataStore.edit { prefs ->
            val all = RecentIntervals.decode(prefs[Keys.recentIntervals]).toMutableMap()
            all[medicineId] = RecentIntervals.remember(all[medicineId].orEmpty(), minutes)
            prefs[Keys.recentIntervals] = RecentIntervals.encode(all)
        }
    }

    /** Forgets a deleted medicine's recent durations. */
    suspend fun forgetIntervals(medicineId: Long) {
        context.dataStore.edit { prefs ->
            val all = RecentIntervals.decode(prefs[Keys.recentIntervals]) - medicineId
            prefs[Keys.recentIntervals] = RecentIntervals.encode(all)
        }
    }

    /**
     * Restores a backup's settings and recent durations in one edit, and forgets every alert state
     * (snooze, stop for today, last alert): it belonged to the replaced medicines.
     */
    suspend fun restore(settings: GlobalSettings, recentIntervals: Map<Long, List<Int>>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.preAlertMinutes] = settings.preAlertMinutes
            prefs[Keys.repeatMinutes] = settings.repeatMinutes
            prefs[Keys.keepRinging] = settings.keepRinging
            if (settings.alarmSound == null) prefs.remove(Keys.alarmSound) else prefs[Keys.alarmSound] = settings.alarmSound
            prefs[Keys.vibrate] = settings.vibrate
            prefs[Keys.raiseVolume] = settings.raiseVolume
            prefs[Keys.earlyWindowMinutes] = settings.earlyWindowMinutes
            prefs[Keys.groupWindowMinutes] = settings.groupWindowMinutes
            prefs.remove(Keys.alertStates)
            prefs[Keys.recentIntervals] = RecentIntervals.encode(recentIntervals)
        }
    }

    /** Forgets the alert state of a medicine (deleted, or deactivated). */
    suspend fun clearAlertState(medicineId: Long) {
        updateAlertState(medicineId) { MedicineAlertState() }
    }
}
