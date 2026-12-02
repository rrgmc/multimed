package com.rangelreale.multimed.ui.settings

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.ui.Countdown

/** Global alert defaults (each medicine can override them) and the permissions alarms need. */
@Composable
fun SettingsScreen(
    settings: GlobalSettings,
    viewModel: SettingsViewModel,
    onRequestNotifications: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val permissions = rememberPermissionStatus()
    val soundPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.let {
                IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            }
            // The "Default" entry (or nothing) means the system default alarm sound.
            viewModel.setAlarmSound(uri?.takeUnless { it == RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) }?.toString())
        }
    }
    val soundUri = settings.alarmSound?.toUri()
    val soundTitle = remember(soundUri) {
        soundUri?.let { RingtoneManager.getRingtone(context, it)?.getTitle(context) }
    } ?: stringResource(R.string.default_sound)

    Column(modifier.verticalScroll(rememberScrollState())) {
        SectionTitle(stringResource(R.string.section_alarms))
        Text(
            stringResource(R.string.settings_defaults_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Stepper(
            label = stringResource(R.string.repeat_every),
            value = minutesText(settings.repeatMinutes),
            onMinus = { viewModel.setRepeatMinutes((settings.repeatMinutes - 1).coerceAtLeast(1)) },
            onPlus = { viewModel.setRepeatMinutes((settings.repeatMinutes + 1).coerceAtMost(60)) },
        )
        SwitchRow(
            label = stringResource(R.string.keep_ringing),
            hint = stringResource(R.string.keep_ringing_hint),
            checked = settings.keepRinging,
            onChange = viewModel::setKeepRinging,
        )
        ListItem(
            headlineContent = { Text(stringResource(R.string.alarm_sound)) },
            supportingContent = { Text(soundTitle) },
            modifier = Modifier.clickable {
                soundPicker.launch(
                    Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        .putExtra(
                            RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                            soundUri ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                        ),
                )
            },
        )
        SwitchRow(label = stringResource(R.string.vibrate), checked = settings.vibrate, onChange = viewModel::setVibrate)
        SwitchRow(
            label = stringResource(R.string.raise_volume),
            hint = stringResource(R.string.raise_volume_hint),
            checked = settings.raiseVolume,
            onChange = viewModel::setRaiseVolume,
        )
        Stepper(
            label = stringResource(R.string.pre_alert),
            hint = stringResource(R.string.pre_alert_hint),
            value = if (settings.preAlertMinutes == 0) stringResource(R.string.off) else minutesText(settings.preAlertMinutes),
            onMinus = { viewModel.setPreAlertMinutes((settings.preAlertMinutes - 5).coerceAtLeast(0)) },
            onPlus = { viewModel.setPreAlertMinutes((settings.preAlertMinutes + 5).coerceAtMost(60)) },
        )
        Stepper(
            label = stringResource(R.string.early_window),
            hint = stringResource(R.string.early_window_hint),
            value = if (settings.earlyWindowMinutes == 0) stringResource(R.string.off) else Countdown.formatMinutes(settings.earlyWindowMinutes),
            onMinus = { viewModel.setEarlyWindowMinutes((settings.earlyWindowMinutes - 15).coerceAtLeast(0)) },
            onPlus = { viewModel.setEarlyWindowMinutes((settings.earlyWindowMinutes + 15).coerceAtMost(6 * 60)) },
        )
        Stepper(
            label = stringResource(R.string.group_window),
            hint = stringResource(R.string.group_window_hint),
            value = minutesText(settings.groupWindowMinutes),
            onMinus = { viewModel.setGroupWindowMinutes((settings.groupWindowMinutes - 1).coerceAtLeast(0)) },
            onPlus = { viewModel.setGroupWindowMinutes((settings.groupWindowMinutes + 1).coerceAtMost(30)) },
        )

        HorizontalDivider(Modifier.padding(top = 8.dp))
        SectionTitle(stringResource(R.string.section_permissions))
        PermissionRow(
            label = stringResource(R.string.perm_notifications),
            granted = permissions.notifications,
            onFix = onRequestNotifications,
        )
        PermissionRow(
            label = stringResource(R.string.perm_exact_alarms),
            granted = permissions.exactAlarms,
            onFix = { context.openExactAlarmSettings() },
        )
        PermissionRow(
            label = stringResource(R.string.perm_full_screen),
            granted = permissions.fullScreen,
            onFix = { context.openFullScreenSettings() },
            hint = stringResource(R.string.perm_full_screen_hint),
            // Android resets this on every update of a sideloaded app; the overlay permission
            // opens the alarm screen anyway, so it is not needed then.
            coveredText = if (permissions.overlay) stringResource(R.string.perm_full_screen_covered) else null,
        )
        PermissionRow(
            label = stringResource(R.string.perm_overlay),
            granted = permissions.overlay,
            onFix = { context.openOverlaySettings() },
            hint = stringResource(R.string.perm_overlay_hint),
        )
        PermissionRow(
            label = stringResource(R.string.perm_battery),
            granted = permissions.batteryUnrestricted,
            onFix = { context.requestBatteryUnrestricted() },
            hint = stringResource(R.string.perm_battery_hint),
        )
        PermissionRow(
            label = stringResource(R.string.perm_dnd),
            granted = permissions.bypassDnd,
            onFix = { context.openAlarmChannelSettings() },
            hint = stringResource(R.string.perm_dnd_hint),
        )
    }
}

@Composable
private fun minutesText(value: Int): String = stringResource(R.string.minutes_short, value)

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, hint: String? = null) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = hint?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit, hint: String? = null) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = hint?.let { { Text(it) } },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton(onClick = onMinus) { Text(stringResource(R.string.minus)) }
                Text(value, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 56.dp))
                FilledTonalButton(onClick = onPlus) { Text(stringResource(R.string.plus)) }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    onFix: () -> Unit,
    hint: String? = null,
    coveredText: String? = null,
) {
    val covered = !granted && coveredText != null
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = {
            Column {
                when {
                    granted -> Text(stringResource(R.string.perm_granted), color = MaterialTheme.colorScheme.primary)
                    coveredText != null -> Text(coveredText, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> {
                        Text(stringResource(R.string.perm_missing), color = MaterialTheme.colorScheme.error)
                        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        trailingContent = if (granted || covered) {
            null
        } else {
            { TextButton(onClick = onFix) { Text(stringResource(R.string.grant)) } }
        },
    )
}
