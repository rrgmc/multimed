package com.rangelreale.multimed.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.DoseAmount
import com.rangelreale.multimed.data.DoseInput
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.usualDose
import com.rangelreale.multimed.reminder.NextDose
import com.rangelreale.multimed.ui.AmountField
import com.rangelreale.multimed.ui.ColorDot
import com.rangelreale.multimed.ui.NextReminderMath
import com.rangelreale.multimed.ui.NextReminderPicker
import com.rangelreale.multimed.ui.TimePickerDialog
import com.rangelreale.multimed.ui.format
import com.rangelreale.multimed.ui.formatTime
import com.rangelreale.multimed.ui.rememberNextReminderState
import com.rangelreale.multimed.ui.rememberNow
import com.rangelreale.multimed.ui.toLocalTime
import java.time.ZoneId

/**
 * Bottom sheet to log a dose: which medicine (fixed when [initialMedicineId] comes from an
 * overdue row, the notification or the alarm screen) and when it was taken (default now). An
 * AfterDose medicine also chooses its next dose with the [NextReminderPicker], and can be logged
 * and stopped for today at once (for a dose taken once a day: the next one only marks when the
 * effect ends). A medicine whose dose varies asks for the amount taken (optional), starting at its
 * usual dose. One that can be stopped ([TakeChoice.canStop]) can also be stopped for today without
 * logging a dose: this sheet is where Take on the alarm screen leads.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TakeDoseSheet(
    choices: List<TakeChoice>,
    initialMedicineId: Long?,
    onDismiss: () -> Unit,
    onConfirm: (Medicine, takenAt: Long, next: NextDose?, stopForToday: Boolean, amount: DoseAmount?) -> Unit,
    onStopForToday: (Medicine) -> Unit,
) {
    val context = LocalContext.current
    val now = rememberNow()
    var selectedId by rememberSaveable { mutableStateOf(initialMedicineId ?: choices.singleOrNull()?.medicine?.id) }
    var takenAt by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var takenAtEdited by rememberSaveable { mutableStateOf(false) }
    var pickTakenAt by remember { mutableStateOf(false) }
    val selected = choices.firstOrNull { it.medicine.id == selectedId }
    // Not edited: taken now, whenever the sheet is confirmed.
    val effectiveTakenAt = if (takenAtEdited) takenAt else now
    val next = rememberNextReminderState(selectedId, selected?.defaultMinutes ?: 0)
    val doseInput = selected?.medicine?.takeIf { it.variableDose }?.let(DoseInput::of)
    var amount by rememberSaveable(selectedId) { mutableStateOf(doseInput?.initial().orEmpty()) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.log_dose_title), style = MaterialTheme.typography.headlineSmall)
            if (initialMedicineId != null) {
                selected?.let { MedicineLabel(it.medicine) }
            } else {
                MedicineChoices(choices, selectedId) { selectedId = it }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.taken_at, if (takenAtEdited) formatTime(context, takenAt) else stringResource(R.string.now)),
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = { pickTakenAt = true }) { Text(stringResource(R.string.change)) }
            }
            if (selected != null && doseInput != null) {
                DoseTakenField(amount, selected.medicine, doseInput) { amount = it }
            }
            if (selected?.afterDose == true) {
                HorizontalDivider()
                Text(stringResource(R.string.next_reminder), style = MaterialTheme.typography.titleMedium)
                NextReminderPicker(next, selected.quickChoices, effectiveTakenAt, now)
            }
            val canLog = selected != null && (!selected.afterDose || next.toNextDose() != null) && doseInput?.accepts(amount) != false
            val confirm = { stop: Boolean ->
                selected?.let { choice ->
                    val at = if (takenAtEdited) takenAt else System.currentTimeMillis()
                    onConfirm(choice.medicine, at, if (choice.afterDose) next.toNextDose() else null, stop, doseInput?.read(amount))
                }
                Unit
            }
            Button(
                onClick = { confirm(false) },
                enabled = canLog,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.log_dose)) }
            if (selected?.afterDose == true) {
                OutlinedButton(
                    onClick = { confirm(true) },
                    enabled = canLog,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text(stringResource(R.string.log_dose_and_stop)) }
                Text(
                    stringResource(R.string.log_dose_and_stop_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selected?.canStop == true) {
                OutlinedButton(
                    onClick = { onStopForToday(selected.medicine) },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text(stringResource(R.string.stop_without_dose)) }
            }
        }
    }

    if (pickTakenAt) {
        TimePickerDialog(
            title = stringResource(R.string.taken_at_title),
            initial = effectiveTakenAt.toLocalTime(),
            onDismiss = { pickTakenAt = false },
            onConfirm = { time ->
                takenAt = NextReminderMath.takenAtFromClock(time, System.currentTimeMillis(), ZoneId.systemDefault())
                takenAtEdited = true
                pickTakenAt = false
            },
        )
    }
}

/**
 * The amount taken (optional) of [medicine], whose dose varies, entered as [input] says; its usual
 * dose is the placeholder.
 */
@Composable
fun DoseTakenField(amount: String, medicine: Medicine, input: DoseInput, onChange: (String) -> Unit) {
    val usual = medicine.usualDose?.format(LocalContext.current.resources)
    AmountField(stringResource(R.string.dose_taken), amount, input, usual ?: stringResource(R.string.dose_text_hint), onChange)
}

@Composable
private fun MedicineChoices(choices: List<TakeChoice>, selectedId: Long?, onSelect: (Long) -> Unit) {
    Column(Modifier.selectableGroup()) {
        choices.forEach { choice ->
            val id = choice.medicine.id
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = id == selectedId, onClick = { onSelect(id) }, role = Role.RadioButton)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = id == selectedId, onClick = null)
                MedicineLabel(choice.medicine, Modifier.padding(start = 12.dp))
            }
        }
    }
}

/** Color dot, name and dose text of a medicine. */
@Composable
fun MedicineLabel(medicine: Medicine, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ColorDot(medicine.color)
        Column {
            Text(medicine.name, style = MaterialTheme.typography.titleMedium)
            medicine.usualDose?.let {
                Text(it.format(LocalContext.current.resources), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
