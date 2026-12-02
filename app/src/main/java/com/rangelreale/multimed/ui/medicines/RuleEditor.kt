package com.rangelreale.multimed.ui.medicines

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.DayFilterKind
import com.rangelreale.multimed.data.RuleKind
import com.rangelreale.multimed.ui.TimePickerDialog
import com.rangelreale.multimed.ui.rememberClockFormatter
import java.time.DayOfWeek
import java.time.LocalTime

/** Which time the time picker is changing. */
private sealed interface TimeTarget {
    /** A time of a TimesOfDay rule; null adds one. */
    data class DoseTime(val time: LocalTime?) : TimeTarget

    data object Anchor : TimeTarget

    data object WindowStart : TimeTarget

    data object WindowEnd : TimeTarget
}

/** Dialog to add or edit one schedule rule; [onDone] gets it only when it is valid. */
@Composable
fun RuleEditorDialog(initial: RuleDraft, onDismiss: () -> Unit, onDone: (RuleDraft) -> Unit) {
    var rule by remember { mutableStateOf(initial) }
    var showErrors by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<TimeTarget?>(null) }
    val errors = if (showErrors) rule.errors() else emptyList()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rule)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                KindSelector(rule.kind) { k -> rule = rule.copy(kind = k) }
                when (rule.kind) {
                    RuleKind.TIMES_OF_DAY -> TimesEditor(rule, onPick = { picking = it }, onRemove = { rule = rule.withoutTime(it) })
                    RuleKind.INTERVAL -> IntervalEditor(rule, onChange = { rule = it }, onPick = { picking = it })
                    RuleKind.AFTER_DOSE -> {
                        Text(stringResource(R.string.after_dose_default), style = MaterialTheme.typography.labelLarge)
                        DurationFields(rule) { rule = it }
                        Text(stringResource(R.string.after_dose_hint), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (rule.kind != RuleKind.AFTER_DOSE) DayFilterEditor(rule) { rule = it }
                errors.forEach { Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (rule.errors().isEmpty()) onDone(rule) else showErrors = true }) {
                Text(stringResource(R.string.done))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        // A stray tap outside must not throw the rule away.
        properties = DialogProperties(dismissOnClickOutside = false),
    )

    picking?.let { target ->
        val initialTime = when (target) {
            is TimeTarget.DoseTime -> target.time ?: LocalTime.of(8, 0)
            TimeTarget.Anchor -> rule.anchor
            TimeTarget.WindowStart -> rule.windowStart
            TimeTarget.WindowEnd -> rule.windowEnd
        }
        TimePickerDialog(
            title = stringResource(R.string.pick_time),
            initial = initialTime,
            onDismiss = { picking = null },
            onConfirm = { time ->
                rule = when (target) {
                    is TimeTarget.DoseTime -> rule.withTime(target.time, time)
                    TimeTarget.Anchor -> rule.copy(anchor = time)
                    TimeTarget.WindowStart -> rule.copy(windowStart = time)
                    TimeTarget.WindowEnd -> rule.copy(windowEnd = time)
                }
                picking = null
            },
        )
    }
}

@Composable
private fun KindSelector(kind: RuleKind, onSelect: (RuleKind) -> Unit) {
    val kinds = listOf(
        RuleKind.TIMES_OF_DAY to R.string.rule_kind_times,
        RuleKind.INTERVAL to R.string.rule_kind_interval,
        RuleKind.AFTER_DOSE to R.string.rule_kind_after_dose,
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        kinds.forEachIndexed { i, (k, label) ->
            SegmentedButton(
                selected = k == kind,
                onClick = { onSelect(k) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = kinds.size),
                icon = {},
            ) { Text(stringResource(label), maxLines = 1) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimesEditor(rule: RuleDraft, onPick: (TimeTarget) -> Unit, onRemove: (LocalTime) -> Unit) {
    val clock = rememberClockFormatter()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        rule.times.forEach { time ->
            InputChip(
                selected = false,
                onClick = { onPick(TimeTarget.DoseTime(time)) },
                label = { Text(clock(time)) },
                trailingIcon = {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.remove_time, clock(time)),
                        modifier = Modifier.size(InputChipDefaults.IconSize).clickable(role = Role.Button) { onRemove(time) },
                    )
                },
            )
        }
        AssistChip(
            onClick = { onPick(TimeTarget.DoseTime(null)) },
            label = { Text(stringResource(R.string.add_time)) },
            leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
        )
    }
}

@Composable
private fun IntervalEditor(rule: RuleDraft, onChange: (RuleDraft) -> Unit, onPick: (TimeTarget) -> Unit) {
    val clock = rememberClockFormatter()
    Text(stringResource(R.string.interval_every), style = MaterialTheme.typography.labelLarge)
    DurationFields(rule, onChange)
    OutlinedButton(onClick = { onPick(TimeTarget.Anchor) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.starting_at, clock(rule.anchor)))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.only_between), Modifier.weight(1f))
        Switch(checked = rule.windowEnabled, onCheckedChange = { onChange(rule.copy(windowEnabled = it)) })
    }
    if (rule.windowEnabled) {
        OutlinedButton(onClick = { onPick(TimeTarget.WindowStart) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.window_from, clock(rule.windowStart)))
        }
        OutlinedButton(onClick = { onPick(TimeTarget.WindowEnd) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.window_to, clock(rule.windowEnd)))
        }
    }
}

/** Hours and minutes text fields for an interval. */
@Composable
private fun DurationFields(rule: RuleDraft, onChange: (RuleDraft) -> Unit) {
    val number = KeyboardOptions(keyboardType = KeyboardType.Number)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = rule.hoursText,
            onValueChange = { v -> onChange(rule.copy(hoursText = v.filter(Char::isDigit).take(2))) },
            label = { Text(stringResource(R.string.hours)) },
            singleLine = true,
            keyboardOptions = number,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = rule.minutesText,
            onValueChange = { v -> onChange(rule.copy(minutesText = v.filter(Char::isDigit).take(2))) },
            label = { Text(stringResource(R.string.minutes)) },
            singleLine = true,
            keyboardOptions = number,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayFilterEditor(rule: RuleDraft, onChange: (RuleDraft) -> Unit) {
    val res = LocalContext.current.resources
    val kinds = listOf(
        DayFilterKind.EVERY_DAY to R.string.days_every_day,
        DayFilterKind.WEEKDAYS to R.string.days_weekdays,
        DayFilterKind.EVERY_N_DAYS to R.string.days_every_n,
    )
    Text(stringResource(R.string.days), style = MaterialTheme.typography.labelLarge)
    Column(Modifier.selectableGroup()) {
        kinds.forEach { (kind, label) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = rule.dayKind == kind, role = Role.RadioButton) { onChange(rule.copy(dayKind = kind)) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = rule.dayKind == kind, onClick = null)
                Text(stringResource(label), Modifier.padding(start = 8.dp))
            }
        }
    }
    when (rule.dayKind) {
        DayFilterKind.EVERY_DAY -> Unit
        DayFilterKind.WEEKDAYS -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DayOfWeek.entries.forEach { day ->
                val on = day in rule.weekdays
                FilterChip(
                    selected = on,
                    onClick = { onChange(rule.copy(weekdays = if (on) rule.weekdays - day else rule.weekdays + day)) },
                    label = { Text(RuleSummary.weekdayName(day, res)) },
                )
            }
        }
        DayFilterKind.EVERY_N_DAYS -> OutlinedTextField(
            value = rule.everyNDaysText,
            onValueChange = { v -> onChange(rule.copy(everyNDaysText = v.filter(Char::isDigit).take(3))) },
            label = { Text(stringResource(R.string.every_n_days_label)) },
            supportingText = { Text(stringResource(R.string.every_n_days_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
