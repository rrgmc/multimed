package com.rangelreale.multimed.ui.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.i18n.AppLanguage
import com.rangelreale.multimed.i18n.AppLocales
import com.rangelreale.multimed.ui.ChoiceDialog
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.rememberAlarmSoundPicker
import com.rangelreale.multimed.ui.soundTitle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Global alert defaults (each medicine can override them), the permissions alarms need, backup, language and about. */
@Composable
fun SettingsScreen(
    settings: GlobalSettings,
    viewModel: SettingsViewModel,
    onRequestNotifications: () -> Unit,
    onOpenLicenses: () -> Unit,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val permissions = rememberPermissionStatus()
    val soundPicker = rememberAlarmSoundPicker(viewModel::setAlarmSound)
    val soundTitle = soundTitle(settings.alarmSound)

    Column(modifier.verticalScroll(scrollState)) {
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
            onMinus = { viewModel.setRepeatMinutes((settings.repeatMinutes - 1).coerceIn(GlobalSettings.REPEAT_RANGE)) },
            onPlus = { viewModel.setRepeatMinutes((settings.repeatMinutes + 1).coerceIn(GlobalSettings.REPEAT_RANGE)) },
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
            modifier = Modifier.clickable { soundPicker(settings.alarmSound) },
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
            onMinus = { viewModel.setPreAlertMinutes((settings.preAlertMinutes - 5).coerceIn(GlobalSettings.PRE_ALERT_RANGE)) },
            onPlus = { viewModel.setPreAlertMinutes((settings.preAlertMinutes + 5).coerceIn(GlobalSettings.PRE_ALERT_RANGE)) },
        )
        Stepper(
            label = stringResource(R.string.early_window),
            hint = stringResource(R.string.early_window_hint),
            value = if (settings.earlyWindowMinutes == 0) stringResource(R.string.off) else Countdown.formatMinutes(settings.earlyWindowMinutes),
            onMinus = { viewModel.setEarlyWindowMinutes((settings.earlyWindowMinutes - 15).coerceIn(GlobalSettings.EARLY_WINDOW_RANGE)) },
            onPlus = { viewModel.setEarlyWindowMinutes((settings.earlyWindowMinutes + 15).coerceIn(GlobalSettings.EARLY_WINDOW_RANGE)) },
        )
        Stepper(
            label = stringResource(R.string.group_window),
            hint = stringResource(R.string.group_window_hint),
            value = minutesText(settings.groupWindowMinutes),
            onMinus = { viewModel.setGroupWindowMinutes((settings.groupWindowMinutes - 1).coerceIn(GlobalSettings.GROUP_WINDOW_RANGE)) },
            onPlus = { viewModel.setGroupWindowMinutes((settings.groupWindowMinutes + 1).coerceIn(GlobalSettings.GROUP_WINDOW_RANGE)) },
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
            onFix = { context.openBatterySettings() },
            hint = stringResource(R.string.perm_battery_hint),
        )
        PermissionRow(
            label = stringResource(R.string.perm_dnd),
            granted = permissions.bypassDnd,
            onFix = { context.fixDndOverride() },
            hint = stringResource(R.string.perm_dnd_hint),
        )

        HorizontalDivider(Modifier.padding(top = 8.dp))
        SectionTitle(stringResource(R.string.section_backup))
        BackupRows(viewModel)

        HorizontalDivider(Modifier.padding(top = 8.dp))
        SectionTitle(stringResource(R.string.section_language))
        LanguageRow()

        HorizontalDivider(Modifier.padding(top = 8.dp))
        SectionTitle(stringResource(R.string.section_about))
        AboutRows(onOpenLicenses)
    }
}

/** The medical note, the privacy policy (a page of the project site) and the libraries' licenses. */
@Composable
private fun AboutRows(onOpenLicenses: () -> Unit) {
    val context = LocalContext.current
    val policyUrl = stringResource(R.string.privacy_policy_url)
    Text(
        stringResource(R.string.medical_note),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    ListItem(
        headlineContent = { Text(stringResource(R.string.privacy_policy)) },
        supportingContent = { Text(stringResource(R.string.privacy_policy_hint)) },
        modifier = Modifier.clickable { context.openPage(policyUrl) },
    )
    ListItem(
        headlineContent = { Text(stringResource(R.string.licenses)) },
        supportingContent = { Text(stringResource(R.string.licenses_hint)) },
        modifier = Modifier.clickable(onClick = onOpenLicenses),
    )
}

/** Opens [url] in the browser; without one, shows the address. */
private fun Context.openPage(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, url, Toast.LENGTH_LONG).show()
    }
}

/**
 * Export to and import from a JSON file through the system file picker. An import shows what the
 * file holds and asks before it replaces everything.
 */
@Composable
private fun BackupRows(viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val pending by viewModel.pendingImport.collectAsStateWithLifecycle()
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(viewModel::export)
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::readImport)
    }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val text = when (message) {
                BackupMessage.EXPORTED -> R.string.backup_exported
                BackupMessage.EXPORT_FAILED -> R.string.backup_export_failed
                BackupMessage.IMPORTED -> R.string.backup_imported
                BackupMessage.IMPORT_INVALID -> R.string.backup_import_invalid
                BackupMessage.IMPORT_FAILED -> R.string.backup_import_failed
            }
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }
    ListItem(
        headlineContent = { Text(stringResource(R.string.backup_export)) },
        supportingContent = { Text(stringResource(R.string.backup_export_hint)) },
        modifier = Modifier.clickable { exporter.launch("multimed-backup-${LocalDate.now()}.json") },
    )
    ListItem(
        headlineContent = { Text(stringResource(R.string.backup_import)) },
        supportingContent = { Text(stringResource(R.string.backup_import_hint)) },
        // Some file managers label .json files as text or binary.
        modifier = Modifier.clickable { importer.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
    )
    pending?.let { backup ->
        val exportedAt = Instant.ofEpochMilli(backup.exportedAt).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
        AlertDialog(
            onDismissRequest = viewModel::cancelImport,
            title = { Text(stringResource(R.string.backup_import_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.backup_import_summary, exportedAt, backup.medicines.size, backup.doses.size))
                    Text(stringResource(R.string.backup_import_warning))
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmImport) {
                    Text(stringResource(R.string.backup_import_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelImport) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The app's language: the phone's, or one of the app's own (see [AppLocales]). */
@Composable
private fun LanguageRow() {
    val context = LocalContext.current
    // Read again whenever the screen is recreated, which every language change does.
    val current = remember(context) { AppLocales.current(context) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val options = AppLanguage.entries
    val names = options.map { stringResource(it.label()) }
    ListItem(
        headlineContent = { Text(stringResource(R.string.app_language)) },
        supportingContent = { Text(names[options.indexOf(current)]) },
        modifier = Modifier.clickable { picking = true },
    )
    if (picking) {
        ChoiceDialog(
            title = stringResource(R.string.app_language),
            options = names,
            selected = options.indexOf(current),
            onDismiss = { picking = false },
            onSelect = {
                picking = false
                val chosen = options[it]
                if (chosen != current) context.findActivity()?.let { activity -> AppLocales.set(activity, chosen) }
            },
        )
    }
}

private fun AppLanguage.label(): Int = when (this) {
    AppLanguage.SYSTEM -> R.string.language_system
    AppLanguage.ENGLISH -> R.string.language_english
    AppLanguage.PORTUGUESE_BRAZIL -> R.string.language_portuguese_brazil
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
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
