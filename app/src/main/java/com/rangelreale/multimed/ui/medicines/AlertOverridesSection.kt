package com.rangelreale.multimed.ui.medicines

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.rememberAlarmSoundPicker
import com.rangelreale.multimed.ui.soundTitle

/** Which override a dialog edits. */
private enum class OverrideField { PRE_ALERT, REPEAT, KEEP_RINGING, SOUND, VIBRATE, RAISE_VOLUME, EARLY_WINDOW }

/**
 * The medicine's alert overrides: each row shows *Use default (global value)* or the chosen
 * value, opens a dialog to choose, and offers *Use default* to reset it.
 */
@Composable
fun AlertOverridesSection(
    overrides: AlertOverrides,
    global: GlobalSettings,
    errors: List<DraftError>,
    onChange: (AlertOverrides) -> Unit,
) {
    var editing by remember { mutableStateOf<OverrideField?>(null) }
    val pickSound = rememberAlarmSoundPicker { uri -> onChange(overrides.copy(alarmSound = uri ?: Medicine.SYSTEM_DEFAULT_SOUND)) }

    Text(
        stringResource(R.string.alerts_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column {
        OverrideRow(
            label = stringResource(R.string.pre_alert),
            value = overrides.preAlertMinutes?.let { preAlertText(it) },
            default = preAlertText(global.preAlertMinutes),
            error = DraftError.PRE_ALERT_INVALID in errors,
            onEdit = { editing = OverrideField.PRE_ALERT },
            onReset = { onChange(overrides.copy(preAlertMinutes = null)) },
        )
        OverrideRow(
            label = stringResource(R.string.repeat_every),
            value = overrides.repeatMinutes?.let { minutesText(it) },
            default = minutesText(global.repeatMinutes),
            error = DraftError.REPEAT_INVALID in errors,
            onEdit = { editing = OverrideField.REPEAT },
            onReset = { onChange(overrides.copy(repeatMinutes = null)) },
        )
        OverrideRow(
            label = stringResource(R.string.keep_ringing),
            value = overrides.keepRinging?.let { onOffText(it) },
            default = onOffText(global.keepRinging),
            onEdit = { editing = OverrideField.KEEP_RINGING },
            onReset = { onChange(overrides.copy(keepRinging = null)) },
        )
        OverrideRow(
            label = stringResource(R.string.alarm_sound),
            value = overrides.alarmSound?.let { soundTitle(it.ifEmpty { null }) },
            default = soundTitle(global.alarmSound),
            onEdit = { editing = OverrideField.SOUND },
            onReset = { onChange(overrides.copy(alarmSound = null)) },
        )
        OverrideRow(
            label = stringResource(R.string.vibrate),
            value = overrides.vibrate?.let { onOffText(it) },
            default = onOffText(global.vibrate),
            onEdit = { editing = OverrideField.VIBRATE },
            onReset = { onChange(overrides.copy(vibrate = null)) },
        )
        OverrideRow(
            label = stringResource(R.string.raise_volume),
            value = overrides.raiseVolume?.let { onOffText(it) },
            default = onOffText(global.raiseVolume),
            onEdit = { editing = OverrideField.RAISE_VOLUME },
            onReset = { onChange(overrides.copy(raiseVolume = null)) },
        )
        OverrideRow(
            label = stringResource(R.string.early_window),
            value = overrides.earlyWindowMinutes?.let { earlyWindowText(it) },
            default = earlyWindowText(global.earlyWindowMinutes),
            error = DraftError.EARLY_WINDOW_INVALID in errors,
            onEdit = { editing = OverrideField.EARLY_WINDOW },
            onReset = { onChange(overrides.copy(earlyWindowMinutes = null)) },
        )
    }

    val close = { editing = null }
    when (editing) {
        OverrideField.PRE_ALERT -> MinutesDialog(
            title = stringResource(R.string.pre_alert),
            default = preAlertText(global.preAlertMinutes),
            current = overrides.preAlertMinutes,
            initial = global.preAlertMinutes,
            range = GlobalSettings.PRE_ALERT_RANGE,
            hint = stringResource(R.string.error_pre_alert_invalid),
            onDismiss = close,
            onConfirm = { onChange(overrides.copy(preAlertMinutes = it)); close() },
        )
        OverrideField.REPEAT -> MinutesDialog(
            title = stringResource(R.string.repeat_every),
            default = minutesText(global.repeatMinutes),
            current = overrides.repeatMinutes,
            initial = global.repeatMinutes,
            range = GlobalSettings.REPEAT_RANGE,
            hint = stringResource(R.string.error_repeat_invalid),
            onDismiss = close,
            onConfirm = { onChange(overrides.copy(repeatMinutes = it)); close() },
        )
        OverrideField.EARLY_WINDOW -> MinutesDialog(
            title = stringResource(R.string.early_window),
            default = earlyWindowText(global.earlyWindowMinutes),
            current = overrides.earlyWindowMinutes,
            initial = global.earlyWindowMinutes,
            range = GlobalSettings.EARLY_WINDOW_RANGE,
            hint = stringResource(R.string.error_early_window_invalid),
            onDismiss = close,
            onConfirm = { onChange(overrides.copy(earlyWindowMinutes = it)); close() },
        )
        OverrideField.KEEP_RINGING -> OnOffDialog(
            title = stringResource(R.string.keep_ringing),
            default = onOffText(global.keepRinging),
            current = overrides.keepRinging,
            onDismiss = close,
            onConfirm = { onChange(overrides.copy(keepRinging = it)); close() },
        )
        OverrideField.VIBRATE -> OnOffDialog(
            title = stringResource(R.string.vibrate),
            default = onOffText(global.vibrate),
            current = overrides.vibrate,
            onDismiss = close,
            onConfirm = { onChange(overrides.copy(vibrate = it)); close() },
        )
        OverrideField.RAISE_VOLUME -> OnOffDialog(
            title = stringResource(R.string.raise_volume),
            default = onOffText(global.raiseVolume),
            current = overrides.raiseVolume,
            onDismiss = close,
            onConfirm = { onChange(overrides.copy(raiseVolume = it)); close() },
        )
        OverrideField.SOUND -> {
            val sound = overrides.alarmSound
            ChoiceDialog(
                title = stringResource(R.string.alarm_sound),
                options = listOf(
                    stringResource(R.string.use_default_value, soundTitle(global.alarmSound)),
                    stringResource(R.string.system_default_sound),
                    if (sound.isNullOrEmpty()) stringResource(R.string.choose_sound) else soundTitle(sound),
                ),
                selected = when (sound) {
                    null -> 0
                    Medicine.SYSTEM_DEFAULT_SOUND -> 1
                    else -> 2
                },
                onDismiss = close,
                onSelect = { option ->
                    when (option) {
                        0 -> onChange(overrides.copy(alarmSound = null))
                        1 -> onChange(overrides.copy(alarmSound = Medicine.SYSTEM_DEFAULT_SOUND))
                        else -> pickSound(sound?.ifEmpty { null } ?: global.alarmSound)
                    }
                    close()
                },
            )
        }
        null -> Unit
    }
}

@Composable
private fun OverrideRow(
    label: String,
    value: String?,
    default: String,
    onEdit: () -> Unit,
    onReset: () -> Unit,
    error: Boolean = false,
) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = {
            Text(
                value ?: stringResource(R.string.use_default_value, default),
                color = when {
                    error -> MaterialTheme.colorScheme.error
                    value != null -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
        trailingContent = if (value != null) {
            { TextButton(onClick = onReset) { Text(stringResource(R.string.use_default)) } }
        } else {
            null
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth().selectable(selected = false, role = Role.Button, onClick = onEdit),
    )
}

/** *Use default* or a number of minutes in [range]; [initial] fills the field. */
@Composable
private fun MinutesDialog(
    title: String,
    default: String,
    current: Int?,
    initial: Int,
    range: IntRange,
    hint: String,
    onDismiss: () -> Unit,
    onConfirm: (Int?) -> Unit,
) {
    var useDefault by remember { mutableStateOf(current == null) }
    var text by remember { mutableStateOf((current ?: initial).toString()) }
    val parsed = AlertOverrides.parseMinutes(text, range)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                RadioRow(stringResource(R.string.use_default_value, default), useDefault) { useDefault = true }
                RadioRow(stringResource(R.string.custom_value), !useDefault) { useDefault = false }
                OutlinedTextField(
                    value = text,
                    onValueChange = { v ->
                        text = v.filter(Char::isDigit).take(4)
                        useDefault = false
                    },
                    label = { Text(stringResource(R.string.minutes)) },
                    supportingText = { Text(hint) },
                    isError = !useDefault && parsed == null,
                    enabled = !useDefault,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().padding(start = 48.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(if (useDefault) null else parsed) }, enabled = useDefault || parsed != null) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** *Use default*, On or Off. */
@Composable
private fun OnOffDialog(title: String, default: String, current: Boolean?, onDismiss: () -> Unit, onConfirm: (Boolean?) -> Unit) {
    ChoiceDialog(
        title = title,
        options = listOf(stringResource(R.string.use_default_value, default), stringResource(R.string.on), stringResource(R.string.off)),
        selected = when (current) {
            null -> 0
            true -> 1
            false -> 2
        },
        onDismiss = onDismiss,
        onSelect = { onConfirm(listOf(null, true, false)[it]) },
    )
}

/** One choice out of [options]; choosing closes the dialog. */
@Composable
private fun ChoiceDialog(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column { options.forEachIndexed { i, option -> RadioRow(option, i == selected) { onSelect(i) } } } },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 16.dp, start = 8.dp))
        Text(label)
    }
}

@Composable
private fun minutesText(value: Int): String = stringResource(R.string.minutes_short, value)

@Composable
private fun preAlertText(value: Int): String = if (value == 0) stringResource(R.string.off) else minutesText(value)

@Composable
private fun earlyWindowText(value: Int): String = if (value == 0) stringResource(R.string.off) else Countdown.formatMinutes(value)

@Composable
private fun onOffText(value: Boolean): String = stringResource(if (value) R.string.on else R.string.off)
