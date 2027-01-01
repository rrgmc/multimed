package com.rangelreale.multimed.ui.medicines

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.DoseUnit
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.ui.AmountField
import com.rangelreale.multimed.ui.ColorDot
import com.rangelreale.multimed.ui.DatePickerModal
import com.rangelreale.multimed.ui.formatDate
import com.rangelreale.multimed.ui.label
import com.rangelreale.multimed.ui.rememberClockFormatter
import java.time.LocalDate

/** The message for each validation error. */
fun DraftError.message(): Int = when (this) {
    DraftError.NAME_MISSING -> R.string.error_name_missing
    DraftError.DOSE_QUANTITY_INVALID -> R.string.error_dose_quantity
    DraftError.NO_RULES -> R.string.error_no_rules
    DraftError.MORE_THAN_ONE_AFTER_DOSE -> R.string.error_more_than_one_after_dose
    DraftError.END_BEFORE_START -> R.string.error_end_before_start
    DraftError.END_IN_PAST -> R.string.error_end_in_past
    DraftError.TOTAL_DOSES_INVALID -> R.string.error_total_doses_invalid
    DraftError.NO_TIMES -> R.string.error_no_times
    DraftError.INTERVAL_INVALID -> R.string.error_interval_invalid
    DraftError.INTERVAL_TOO_LONG -> R.string.error_interval_too_long
    DraftError.NO_WEEKDAYS -> R.string.error_no_weekdays
    DraftError.EVERY_N_DAYS_INVALID -> R.string.error_every_n_days_invalid
    DraftError.PRE_ALERT_INVALID -> R.string.error_pre_alert_invalid
    DraftError.EARLY_WINDOW_INVALID -> R.string.error_early_window_invalid
}

/**
 * Full-screen editor of a medicine, its rules and its alert overrides (shown against the
 * [global] defaults); [onClose] discards the changes, after asking when there are any.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicineEditorScreen(
    state: EditorState,
    global: GlobalSettings,
    onChange: ((MedicineDraft) -> MedicineDraft) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    // Leaving with unsaved changes asks first.
    var confirmingDiscard by remember { mutableStateOf(false) }
    val leave = { if (state.changed) confirmingDiscard = true else onClose() }
    BackHandler(onBack = leave)
    val draft = state.draft
    val errors = if (state.showErrors) state.errors() else emptyList()
    // Index of the rule being edited; -1 adds a new one.
    var editingRule by remember { mutableStateOf<Int?>(null) }
    // A dialog or picker takes the window focus: drop the text focus here, or the field that had
    // it is brought back into view (scrolling the editor to it) when the dialog's keyboard closes.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val focusManager = LocalFocusManager.current
    LaunchedEffect(windowFocused) {
        if (!windowFocused) focusManager.clearFocus()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (draft.isNew) R.string.new_medicine else R.string.edit_medicine)) },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = { TextButton(onClick = onSave, enabled = !state.saving) { Text(stringResource(R.string.save)) } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!draft.isNew) ActiveSwitch(draft.active) { v -> onChange { it.copy(active = v) } }
            BasicsSection(draft, errors, onChange)
            // Errors show next to what they are about; rule errors on the rule itself.
            SectionTitle(stringResource(R.string.schedule))
            ErrorLines(errors, setOf(DraftError.NO_RULES, DraftError.MORE_THAN_ONE_AFTER_DOSE))
            RulesSection(draft, onEdit = { editingRule = it }, onDelete = { i -> onChange { d -> d.copy(rules = d.rules.filterIndexed { j, _ -> j != i }) } })
            if (draft.canFollowDose) FollowDoseSwitch(draft.followsDose) { v -> onChange { it.copy(followsDose = v) } }
            SectionTitle(stringResource(R.string.course))
            ErrorLines(errors, setOf(DraftError.END_BEFORE_START, DraftError.END_IN_PAST))
            CourseSection(draft, errors, onChange)
            SectionTitle(stringResource(R.string.memo))
            OutlinedTextField(
                value = draft.memo,
                onValueChange = { v -> onChange { it.copy(memo = v) } },
                label = { Text(stringResource(R.string.memo)) },
                supportingText = { Text(stringResource(R.string.memo_hint)) },
                minLines = 4,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            SectionTitle(stringResource(R.string.alerts))
            AlertOverridesSection(draft.alerts, global, errors) { alerts -> onChange { it.copy(alerts = alerts) } }
        }
    }

    if (confirmingDiscard) {
        AlertDialog(
            onDismissRequest = { confirmingDiscard = false },
            title = { Text(stringResource(R.string.discard_changes_title)) },
            text = { Text(stringResource(R.string.discard_changes_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDiscard = false
                    onClose()
                }) { Text(stringResource(R.string.discard)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDiscard = false }) { Text(stringResource(R.string.keep_editing)) }
            },
        )
    }

    editingRule?.let { index ->
        RuleEditorDialog(
            initial = draft.rules.getOrNull(index) ?: RuleDraft(),
            onDismiss = { editingRule = null },
            onDone = { rule ->
                onChange { d ->
                    d.copy(rules = if (index in d.rules.indices) d.rules.toMutableList().also { it[index] = rule } else d.rules + rule)
                }
                editingRule = null
            },
        )
    }
}

@Composable
private fun ErrorLines(errors: List<DraftError>, shown: Set<DraftError>) {
    errors.filter { it in shown }.forEach { Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun BasicsSection(draft: MedicineDraft, errors: List<DraftError>, onChange: ((MedicineDraft) -> MedicineDraft) -> Unit) {
    val nameError = DraftError.NAME_MISSING in errors
    OutlinedTextField(
        value = draft.name,
        onValueChange = { v -> onChange { it.copy(name = v) } },
        label = { Text(stringResource(R.string.name)) },
        isError = nameError,
        supportingText = if (nameError) ({ Text(stringResource(R.string.error_name_missing)) }) else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
    DoseFields(draft, onChange)
    LabeledSwitch(stringResource(R.string.variable_dose), stringResource(R.string.variable_dose_hint), draft.variableDose) { v ->
        onChange { it.copy(variableDose = v) }
    }
    OutlinedTextField(
        value = draft.notes,
        onValueChange = { v -> onChange { it.copy(notes = v) } },
        label = { Text(stringResource(R.string.notes)) },
        minLines = 2,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
    Text(stringResource(R.string.color), style = MaterialTheme.typography.labelLarge)
    ColorPicker(draft.color) { c -> onChange { it.copy(color = c) } }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = draft.showInWidget, onValueChange = { v -> onChange { it.copy(showInWidget = v) } }, role = Role.Checkbox),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = draft.showInWidget, onCheckedChange = null)
        Text(stringResource(R.string.show_in_widget), modifier = Modifier.padding(start = 12.dp))
    }
}

/** The dose type, then the usual dose: a quantity of it, or free text. */
@Composable
private fun DoseFields(draft: MedicineDraft, onChange: ((MedicineDraft) -> MedicineDraft) -> Unit) {
    DoseTypePicker(draft.doseUnit) { unit -> onChange { it.withDoseUnit(unit) } }
    val unit = draft.doseUnit
    if (unit == null) {
        AmountField(stringResource(R.string.dose_text), draft.doseText, draft.doseInput, stringResource(R.string.dose_text_hint)) { v ->
            onChange { it.copy(doseText = v) }
        }
        return
    }
    AmountField(stringResource(R.string.usual_dose), draft.doseQuantityText, draft.doseInput, draft.doseText) { v ->
        onChange { it.copy(doseQuantityText = v) }
    }
    if (unit.counted) {
        LabeledSwitch(stringResource(R.string.allow_fractions), stringResource(R.string.allow_fractions_hint), draft.allowFractions) { v ->
            onChange { it.copy(allowFractions = v) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DoseTypePicker(selected: DoseUnit?, onSelect: (DoseUnit?) -> Unit) {
    val resources = LocalContext.current.resources
    val name = { unit: DoseUnit? -> unit?.label(resources) ?: resources.getString(R.string.dose_type_text) }
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = name(selected),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(stringResource(R.string.dose_type)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            (listOf(null) + DoseUnit.entries).forEach { unit ->
                DropdownMenuItem(
                    text = { Text(name(unit)) },
                    onClick = {
                        onSelect(unit)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorPicker(selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MEDICINE_COLORS.forEachIndexed { i, color ->
            val isSelected = color == selected
            val description = stringResource(R.string.color_option, i + 1)
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .border(BorderStroke(3.dp, if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent), CircleShape)
                    .clickable(role = Role.RadioButton) { onSelect(color) }
                    .semantics {
                        contentDescription = description
                        this.selected = isSelected
                    },
                contentAlignment = Alignment.Center,
            ) { ColorDot(color, size = if (isSelected) 24.dp else 36.dp) }
        }
    }
}

@Composable
private fun RulesSection(draft: MedicineDraft, onEdit: (Int) -> Unit, onDelete: (Int) -> Unit) {
    val context = LocalContext.current
    val clock = rememberClockFormatter()
    draft.rules.forEachIndexed { i, rule ->
        val errors = rule.errors()
        OutlinedCard(Modifier.fillMaxWidth().clickable { onEdit(i) }) {
            Row(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (errors.isEmpty()) {
                        RuleSummary.describe(rule.toRule(0), context.resources, clock)
                    } else {
                        stringResource(errors.first().message())
                    },
                    color = if (errors.isEmpty()) Color.Unspecified else MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onDelete(i) }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete_rule))
                }
            }
        }
    }
    OutlinedButton(onClick = { onEdit(-1) }) {
        Icon(Icons.Filled.Add, contentDescription = null)
        Text(stringResource(R.string.add_rule), Modifier.padding(start = 8.dp))
    }
}

/** *Active*: off deactivates the medicine when saved (the same as *Deactivate* in its menu). */
@Composable
private fun ActiveSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    LabeledSwitch(stringResource(R.string.medicine_active), stringResource(R.string.medicine_active_hint), checked, onChange)
}

/** *Follow the time I take it*, with what it does. */
@Composable
private fun FollowDoseSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    LabeledSwitch(stringResource(R.string.follow_dose_time), stringResource(R.string.follow_dose_time_hint), checked, onChange)
}

/** A switch row with its [label] and a [hint] under it. */
@Composable
private fun LabeledSwitch(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, onValueChange = onChange, role = Role.Switch),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label)
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun CourseSection(draft: MedicineDraft, errors: List<DraftError>, onChange: ((MedicineDraft) -> MedicineDraft) -> Unit) {
    DateRow(stringResource(R.string.start_date), draft.startDate) { d -> onChange { it.copy(startDate = d) } }
    DateRow(stringResource(R.string.end_date), draft.endDate) { d -> onChange { it.copy(endDate = d) } }
    val totalError = DraftError.TOTAL_DOSES_INVALID in errors
    OutlinedTextField(
        value = draft.totalDosesText,
        onValueChange = { v -> onChange { it.copy(totalDosesText = v.filter(Char::isDigit).take(5)) } },
        label = { Text(stringResource(R.string.total_doses)) },
        supportingText = { Text(stringResource(if (totalError) R.string.error_total_doses_invalid else R.string.total_doses_hint)) },
        isError = totalError,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** A label with the chosen date (or "Not set"), tap to pick, and Clear. */
@Composable
private fun DateRow(label: String, date: LocalDate?, onChange: (LocalDate?) -> Unit) {
    val context = LocalContext.current
    var picking by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable { picking = true }.padding(vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(date?.let { formatDate(context, it) } ?: stringResource(R.string.date_not_set))
        }
        TextButton(onClick = { picking = true }) { Text(stringResource(R.string.change)) }
        if (date != null) TextButton(onClick = { onChange(null) }) { Text(stringResource(R.string.clear)) }
    }
    if (picking) {
        DatePickerModal(
            initial = date,
            onDismiss = { picking = false },
            onConfirm = {
                onChange(it)
                picking = false
            },
        )
    }
}
