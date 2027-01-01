package com.rangelreale.multimed.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.DoseAmount
import com.rangelreale.multimed.data.DoseInput
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.ui.ColorDot
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.DatePickerModal
import com.rangelreale.multimed.ui.TimePickerDialog
import com.rangelreale.multimed.ui.format
import com.rangelreale.multimed.ui.formatDue
import com.rangelreale.multimed.ui.formatTime
import com.rangelreale.multimed.ui.home.DoseTakenField
import com.rangelreale.multimed.ui.home.MedicineLabel
import com.rangelreale.multimed.ui.rememberNow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What the date-and-time picker is choosing a time for. */
private sealed interface TimeTarget {
    /** A taken dose's new time. */
    data class Edit(val entry: HistoryEntry) : TimeTarget

    /** A skipped or missed dose marked taken. */
    data class MarkTaken(val entry: HistoryEntry) : TimeTarget
}

/**
 * Every dose by day, newest first, filterable by medicine. Tapping an entry offers its
 * corrections; *Add past dose* logs a forgotten one. Every change goes through the controller.
 */
@Composable
fun HistoryScreen(modifier: Modifier = Modifier, viewModel: HistoryViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var selected by remember { mutableStateOf<HistoryEntry?>(null) }
    var amountTarget by remember { mutableStateOf<HistoryEntry?>(null) }
    var timeTarget by remember { mutableStateOf<TimeTarget?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val now = rememberNow()

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            when (message) {
                is HistoryMessage.Deleted -> {
                    val result = snackbar.showSnackbar(
                        context.getString(R.string.history_deleted),
                        actionLabel = context.getString(R.string.undo),
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) viewModel.restore(message.event)
                }
                HistoryMessage.Failed -> snackbar.showSnackbar(context.getString(R.string.history_failed))
            }
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (state.medicines.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { adding = true },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.add_past_dose)) },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.withHistory.size > 1) {
                FilterChips(state.withHistory, state.filter, viewModel::setFilter)
            }
            if (state.loaded && state.days.isEmpty()) {
                EmptyHistory(Modifier.fillMaxSize())
            } else {
                HistoryList(state.days, now, onSelect = { selected = it })
            }
        }
    }

    selected?.let { entry ->
        EntryActionsDialog(
            entry = entry,
            actions = HistoryLogic.actions(entry.event, now, entry.medicine.variableDose),
            onDismiss = { selected = null },
            onAction = { action ->
                selected = null
                when (action) {
                    EntryAction.CHANGE_TIME -> timeTarget = TimeTarget.Edit(entry)
                    EntryAction.CHANGE_DOSE -> amountTarget = entry
                    EntryAction.MARK_TAKEN -> timeTarget = TimeTarget.MarkTaken(entry)
                    EntryAction.MARK_SKIPPED -> viewModel.changeStatus(entry.event, DoseStatus.SKIPPED)
                    EntryAction.MARK_MISSED -> viewModel.changeStatus(entry.event, DoseStatus.MISSED)
                    EntryAction.DELETE -> viewModel.delete(entry.event)
                }
            },
        )
    }

    timeTarget?.let { target ->
        val initial = when (target) {
            is TimeTarget.Edit -> target.entry.time
            // A missed or skipped dose was most likely taken around its due time.
            is TimeTarget.MarkTaken -> minOf(target.entry.time, System.currentTimeMillis())
        }
        DateTimePicker(
            initial = initial,
            onDismiss = { timeTarget = null },
            onConfirm = { at ->
                timeTarget = null
                when (target) {
                    is TimeTarget.Edit -> viewModel.editTime(target.entry.event, at)
                    is TimeTarget.MarkTaken -> viewModel.changeStatus(target.entry.event, DoseStatus.TAKEN, at)
                }
            },
        )
    }

    if (adding) {
        AddPastDoseDialog(
            medicines = state.medicines,
            initialMedicineId = state.filter,
            suggest = viewModel::suggestDueAt,
            onDismiss = { adding = false },
            onConfirm = { medicineId, takenAt, dueAt, amount ->
                adding = false
                viewModel.addPastDose(medicineId, takenAt, dueAt, amount)
            },
        )
    }

    amountTarget?.let { entry ->
        EditAmountDialog(
            entry = entry,
            onDismiss = { amountTarget = null },
            onConfirm = { amount ->
                amountTarget = null
                viewModel.editAmount(entry.event, amount)
            },
        )
    }
}

/** *Change dose*: the amount taken of a taken dose (blank clears it). */
@Composable
private fun EditAmountDialog(entry: HistoryEntry, onDismiss: () -> Unit, onConfirm: (DoseAmount?) -> Unit) {
    val event = entry.event
    val input = DoseInput.of(event, entry.medicine)
    var amount by rememberSaveable(event.id) { mutableStateOf(event.amount ?: event.quantity?.let(input::write).orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { MedicineLabel(entry.medicine) },
        text = { DoseTakenField(amount, entry.medicine, input) { amount = it } },
        confirmButton = {
            TextButton(onClick = { onConfirm(input.read(amount)) }, enabled = input.accepts(amount)) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun FilterChips(medicines: List<Medicine>, filter: Long?, onFilter: (Long?) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            FilterChip(selected = filter == null, onClick = { onFilter(null) }, label = { Text(stringResource(R.string.history_all)) })
        }
        items(medicines, key = { it.id }) { medicine ->
            FilterChip(
                selected = filter == medicine.id,
                onClick = { onFilter(if (filter == medicine.id) null else medicine.id) },
                label = { Text(medicine.name) },
                leadingIcon = { ColorDot(medicine.color) },
            )
        }
    }
}

@Composable
private fun EmptyHistory(modifier: Modifier = Modifier) {
    Box(modifier.padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.history_empty), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.history_empty_text), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun HistoryList(days: List<HistoryDay>, now: Long, onSelect: (HistoryEntry) -> Unit) {
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL) }
    // Room for the floating button below the last entry.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        days.forEach { day ->
            item(key = "day-${day.date}", contentType = "day") {
                Text(
                    dayLabel(day.date, today, dateFormat),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            items(day.entries, key = { it.event.id }, contentType = { "entry" }) { entry ->
                EntryRow(entry, Modifier.clickable { onSelect(entry) })
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun dayLabel(date: LocalDate, today: LocalDate, format: DateTimeFormatter): String =
    when (HistoryLogic.dayLabel(date, today)) {
        DayLabel.TODAY -> stringResource(R.string.history_today)
        DayLabel.YESTERDAY -> stringResource(R.string.history_yesterday)
        DayLabel.DATE -> date.format(format)
    }

@Composable
private fun EntryRow(entry: HistoryEntry, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val medicine = entry.medicine
    val status = stringResource(entry.kind.label())
    val due = entry.plannedDueAt?.let { stringResource(R.string.history_due, formatDue(context, it, entry.time)) }
    // A plain row rather than ListItem: ListItem keeps a three-line height once a row loses its
    // third line (e.g. the time since previous after a correction).
    Row(
        modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ColorDot(medicine.color, size = 16.dp)
        Column(Modifier.weight(1f)) {
            Text(
                listOfNotNull(medicine.name, entry.dose?.format(context.resources)).joinToString(" · "),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                listOfNotNull(status, due).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = entry.kind.color(),
            )
            entry.sincePrevious?.let {
                Text(
                    stringResource(R.string.history_since_previous, Countdown.formatDuration(it)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(formatTime(context, entry.time), style = MaterialTheme.typography.titleMedium)
    }
}

private fun EntryKind.label(): Int = when (this) {
    EntryKind.TAKEN -> R.string.status_taken
    EntryKind.SKIPPED -> R.string.status_skipped
    EntryKind.MISSED -> R.string.status_missed
    EntryKind.EXTRA -> R.string.status_extra
}

@Composable
private fun EntryKind.color(): Color = when (this) {
    EntryKind.MISSED -> MaterialTheme.colorScheme.error
    EntryKind.SKIPPED -> MaterialTheme.colorScheme.onSurfaceVariant
    EntryKind.TAKEN, EntryKind.EXTRA -> MaterialTheme.colorScheme.primary
}

private fun EntryAction.label(): Int = when (this) {
    EntryAction.CHANGE_TIME -> R.string.history_change_time
    EntryAction.CHANGE_DOSE -> R.string.history_change_dose
    EntryAction.MARK_TAKEN -> R.string.history_mark_taken
    EntryAction.MARK_SKIPPED -> R.string.history_mark_skipped
    EntryAction.MARK_MISSED -> R.string.history_mark_missed
    EntryAction.DELETE -> R.string.delete
}

@Composable
private fun EntryActionsDialog(
    entry: HistoryEntry,
    actions: List<EntryAction>,
    onDismiss: () -> Unit,
    onAction: (EntryAction) -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { MedicineLabel(entry.medicine) },
        text = {
            Column {
                Text(
                    "${stringResource(entry.kind.label())} · ${formatDue(context, entry.time, System.currentTimeMillis())}",
                    color = entry.kind.color(),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                actions.forEach { action ->
                    TextButton(onClick = { onAction(action) }, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(action.label()),
                            color = if (action == EntryAction.DELETE) MaterialTheme.colorScheme.error else Color.Unspecified,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Picks a date (up to today), then a time; [onConfirm] gets the moment in the local zone. */
@Composable
private fun DateTimePicker(initial: Long, onDismiss: () -> Unit, onConfirm: (Long) -> Unit) {
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(initial).atZone(zone)
    var date by remember { mutableStateOf<LocalDate?>(null) }
    val picked = date
    if (picked == null) {
        DatePickerModal(
            initial = start.toLocalDate(),
            onDismiss = onDismiss,
            onConfirm = { date = it },
            latest = LocalDate.now(zone),
        )
    } else {
        TimePickerDialog(
            title = stringResource(R.string.taken_at_title),
            initial = start.toLocalTime(),
            onDismiss = onDismiss,
            onConfirm = { time -> onConfirm(picked.atTime(time).atZone(zone).toInstant().toEpochMilli()) },
        )
    }
}

/**
 * *Add past dose*: medicine, date and time, and whether it answered the scheduled dose
 * [suggest] finds for that moment (checked by default when there is one).
 */
@Composable
private fun AddPastDoseDialog(
    medicines: List<Medicine>,
    initialMedicineId: Long?,
    suggest: (medicineId: Long, takenAt: Long) -> Long?,
    onDismiss: () -> Unit,
    onConfirm: (medicineId: Long, takenAt: Long, dueAt: Long?, amount: DoseAmount?) -> Unit,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    var medicineId by rememberSaveable { mutableStateOf(initialMedicineId ?: medicines.singleOrNull()?.id) }
    var takenAt by rememberSaveable { mutableLongStateOf(System.currentTimeMillis() / Countdown.MINUTE_MS * Countdown.MINUTE_MS) }
    var linked by rememberSaveable { mutableStateOf(true) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    val id = medicineId
    val variable = medicines.firstOrNull { it.id == id }?.takeIf { it.variableDose }
    val input = variable?.let(DoseInput::of)
    var amount by rememberSaveable(medicineId) { mutableStateOf(input?.initial().orEmpty()) }
    val suggestion = id?.let { suggest(it, takenAt) }
    val future = takenAt > System.currentTimeMillis()
    val taken = Instant.ofEpochMilli(takenAt).atZone(zone)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_past_dose)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.past_dose_medicine), style = MaterialTheme.typography.titleSmall)
                Column(Modifier.selectableGroup()) {
                    medicines.forEach { medicine ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(selected = medicine.id == id, onClick = { medicineId = medicine.id }, role = Role.RadioButton),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = medicine.id == id, onClick = null)
                            MedicineLabel(medicine, Modifier.padding(start = 12.dp))
                        }
                    }
                }
                HorizontalDivider()
                PickerRow(
                    stringResource(R.string.past_dose_date, taken.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))),
                ) { pickDate = true }
                PickerRow(stringResource(R.string.past_dose_time, formatTime(context, takenAt))) { pickTime = true }
                if (future) Text(stringResource(R.string.past_dose_future), color = MaterialTheme.colorScheme.error)
                if (variable != null && input != null) DoseTakenField(amount, variable, input) { amount = it }
                if (suggestion != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(value = linked, onValueChange = { linked = it }, role = Role.Checkbox),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = linked, onCheckedChange = null)
                        Text(
                            stringResource(R.string.past_dose_answers, formatDue(context, suggestion, takenAt)),
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { id?.let { onConfirm(it, takenAt, suggestion?.takeIf { linked }, input?.read(amount)) } },
                enabled = id != null && !future && input?.accepts(amount) != false,
            ) { Text(stringResource(R.string.add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )

    if (pickDate) {
        DatePickerModal(
            initial = taken.toLocalDate(),
            onDismiss = { pickDate = false },
            onConfirm = { date ->
                takenAt = taken.with(date).toInstant().toEpochMilli()
                pickDate = false
            },
            latest = LocalDate.now(zone),
        )
    }
    if (pickTime) {
        TimePickerDialog(
            title = stringResource(R.string.taken_at_title),
            initial = taken.toLocalTime(),
            onDismiss = { pickTime = false },
            onConfirm = { time ->
                takenAt = taken.with(time).toInstant().toEpochMilli()
                pickTime = false
            },
        )
    }
}

@Composable
private fun PickerRow(text: String, onChange: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        TextButton(onClick = onChange) { Text(stringResource(R.string.change)) }
    }
}
