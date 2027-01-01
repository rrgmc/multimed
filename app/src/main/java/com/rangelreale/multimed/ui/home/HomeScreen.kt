package com.rangelreale.multimed.ui.home

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.DoseAmount
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.reminder.ActiveDose
import com.rangelreale.multimed.reminder.NextDose
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.SplitRow
import com.rangelreale.multimed.ui.formatDue
import com.rangelreale.multimed.ui.formatDueInSentence
import com.rangelreale.multimed.ui.formatTime
import com.rangelreale.multimed.ui.settings.rememberPermissionStatus

@Composable
fun HomeScreen(
    onOpenMedicines: () -> Unit,
    onOpenSettings: () -> Unit,
    onEditMedicine: (Medicine) -> Unit,
    modifier: Modifier = Modifier,
    takeRequest: Long? = null,
    onTakeRequestHandled: () -> Unit = {},
    viewModel: HomeViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var takeFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var editNextFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var postponeRow by remember { mutableStateOf<HomeRow?>(null) }
    // The item whose popup is open: a medicine, and the due time when it is a dose row.
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var selectedDueAt by rememberSaveable { mutableStateOf<Long?>(null) }
    val permissions = rememberPermissionStatus()

    // Take from the alarm, the heads-up banner or an overdue widget row: open the take flow for
    // that medicine once Home's state lists it; say so if it cannot be taken.
    val context = LocalContext.current
    LaunchedEffect(takeRequest) {
        val id = takeRequest ?: return@LaunchedEffect
        if (TakeRequest.await(viewModel.state, id) != null) {
            takeFor = id
        } else {
            Toast.makeText(context, R.string.take_request_unavailable, Toast.LENGTH_SHORT).show()
        }
        onTakeRequestHandled()
    }

    Column(modifier.fillMaxSize()) {
        if (permissions.hasCriticalIssue) PermissionWarning(onOpenSettings)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !state.loaded -> Unit
                !state.hasMedicines -> EmptyHome(onOpenMedicines, Modifier.align(Alignment.Center))
                else -> HomeList(
                    state,
                    onTake = { takeFor = it.medicine.id },
                    onSkip = viewModel::skip,
                    onSnooze = viewModel::snooze,
                    onSelect = { medicine, dueAt ->
                        selectedId = medicine.id
                        selectedDueAt = dueAt
                    },
                )
            }
        }
    }

    selectedId?.let { id ->
        val selection = state.findSelection(id, selectedDueAt)
        if (selection == null) {
            // Taken, skipped or otherwise gone from the list: nothing left to act on.
            LaunchedEffect(id, selectedDueAt) { selectedId = null }
        } else {
            DoseActionsDialog(
                selection = selection,
                state = state,
                actions = DoseActions(
                    onTake = { takeFor = it.id },
                    onSkip = viewModel::skip,
                    onSnooze = viewModel::snooze,
                    onPostpone = viewModel::postpone,
                    onPostponeTo = { postponeRow = it },
                    onEditNext = { editNextFor = it.id },
                    onStopForToday = viewModel::stopForToday,
                    onResume = viewModel::resume,
                    onEditMedicine = onEditMedicine,
                ),
                onDismiss = { selectedId = null },
            )
        }
    }

    postponeRow?.let { row ->
        // The row as it is now: gone (taken, skipped, due) or no longer the next dose closes the sheet.
        val current = state.upcoming.firstOrNull { it.medicine.id == row.medicine.id && it.dueAt == row.dueAt && it.isNext }
        if (current == null) {
            LaunchedEffect(row) { postponeRow = null }
        } else {
            PostponeSheet(
                row = current,
                onDismiss = { postponeRow = null },
                onConfirm = { until ->
                    viewModel.postponeUntil(current, until)
                    postponeRow = null
                },
            )
        }
    }

    editNextFor?.let { id ->
        val info = state.nextReminders[id]
        if (info == null) {
            LaunchedEffect(id) { editNextFor = null }
        } else {
            EditNextReminderSheet(
                info = info,
                onDismiss = { editNextFor = null },
                onConfirm = { next ->
                    viewModel.editNextReminder(info.choice.medicine, next)
                    editNextFor = null
                },
            )
        }
    }

    // Take from a row, its popup, the alarm, the heads-up banner or the widget: that medicine.
    if (takeFor != null) {
        val dismiss = { takeFor = null }
        TakeDoseSheet(
            choices = state.choices,
            initialMedicineId = takeFor,
            onDismiss = dismiss,
            onConfirm = { medicine: Medicine, takenAt: Long, next: NextDose?, stop: Boolean, amount: DoseAmount? ->
                viewModel.take(medicine, takenAt, next, stop, amount)
                dismiss()
            },
            onStopForToday = { medicine ->
                viewModel.stopWithoutDose(medicine)
                dismiss()
            },
        )
    }
}

/** Exact alarms, notifications or the alarm screen are not allowed: reminders may not ring. */
@Composable
private fun PermissionWarning(onOpenSettings: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.permissions_warning),
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.fix)) }
        }
    }
}

@Composable
private fun EmptyHome(onOpenMedicines: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.home_empty_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.home_empty_text), textAlign = TextAlign.Center)
        Button(onClick = onOpenMedicines) { Text(stringResource(R.string.home_go_to_medicines)) }
        Text(
            stringResource(R.string.medical_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun HomeList(
    state: HomeState,
    onTake: (HomeRow) -> Unit,
    onSkip: (HomeRow) -> Unit,
    onSnooze: (HomeRow, Int) -> Unit,
    onSelect: (Medicine, Long?) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.overdue.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.section_overdue)) }
            items(state.overdue, key = { "o${it.medicine.id}-${it.dueAt}" }) { row ->
                OverdueCard(
                    row,
                    state.now,
                    overlapping = state.overlapping[row.medicine.id].orEmpty(),
                    onClick = { onSelect(row.medicine, row.dueAt) },
                    onTake = { onTake(row) },
                    onSkip = { onSkip(row) },
                    onSnooze = { onSnooze(row, it) },
                )
            }
        }
        item { SectionTitle(stringResource(R.string.section_upcoming)) }
        if (state.upcoming.isEmpty()) {
            item { Text(stringResource(R.string.home_nothing_due), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(state.upcoming, key = { "u${it.medicine.id}-${it.dueAt}" }) { row ->
            UpcomingRow(
                row,
                state.now,
                // Once per medicine: on its next dose (an overdue dose's card has them otherwise).
                overlapping = if (row.isNext) state.overlapping[row.medicine.id].orEmpty() else emptyList(),
                onClick = { onSelect(row.medicine, row.dueAt) },
            )
        }
        if (state.notScheduled.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.section_not_scheduled)) }
            items(state.notScheduled, key = { "n${it.id}" }) { medicine ->
                Card(onClick = { onSelect(medicine, null) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        MedicineLabel(medicine)
                        OverlappingDoses(state.overlapping[medicine.id].orEmpty(), state.now, Modifier.padding(top = 8.dp))
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.not_scheduled_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.stopped.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.section_stopped)) }
            items(state.stopped, key = { "s${it.medicine.id}" }) { row ->
                StoppedCard(row, state.now, state.overlapping[row.medicine.id].orEmpty(), onClick = { onSelect(row.medicine, null) })
            }
        }
    }
}

/**
 * A medicine stopped for today (Resume is in its popup). AfterDose: its planned next dose as "end of effect"
 * with a countdown (red when close); fixed rules: when it resumes.
 */
@Composable
private fun StoppedCard(row: StoppedRow, now: Long, overlapping: List<ActiveDose>, onClick: () -> Unit) {
    val context = LocalContext.current
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            val endsAt = row.effectEndsAt
            SplitRow(leading = { MedicineLabel(row.medicine) }) {
                Column(horizontalAlignment = Alignment.End) {
                    when {
                        endsAt != null -> {
                            // Laid out like DoseLine (time, small label, countdown): a sentence
                            // here wraps over several lines in this narrow column.
                            Text(formatDue(context, endsAt, now), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
                            Text(
                                stringResource(R.string.effect_end_label),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.End,
                            )
                            val remaining = endsAt - now
                            Text(
                                if (remaining > 0) {
                                    stringResource(R.string.countdown_in, Countdown.formatRemaining(remaining))
                                } else {
                                    stringResource(R.string.countdown_ago, Countdown.formatDuration(-remaining))
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                textAlign = TextAlign.End,
                                fontWeight = FontWeight.Bold,
                                color = if (remaining > 0 && Countdown.isUrgent(remaining, row.preAlertMinutes)) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                        }
                        row.afterDose && row.nextDueAt == null -> Text(
                            stringResource(R.string.stopped_until_next_dose),
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.End,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        row.nextDueAt != null -> {
                            Text(formatDue(context, row.nextDueAt, now), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
                            Text(
                                stringResource(R.string.resumes_label),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.End,
                            )
                        }
                    }
                }
            }
            OverlappingDoses(overlapping, now, Modifier.padding(top = 8.dp))
        }
    }
}

/**
 * The doses still in effect of a medicine whose doses overlap, one line each: when it was taken,
 * when it ends and how long is left. Nothing when there are none.
 */
@Composable
internal fun OverlappingDoses(
    doses: List<ActiveDose>,
    now: Long,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    if (doses.isEmpty()) return
    val context = LocalContext.current
    Column(modifier) {
        Text(stringResource(R.string.active_doses), style = MaterialTheme.typography.labelLarge, color = color)
        doses.forEach { dose ->
            Text(
                stringResource(
                    R.string.active_dose_left,
                    formatDue(context, dose.takenAt, now),
                    formatDue(context, dose.endsAt, now),
                    Countdown.formatRemaining(dose.endsAt - now),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = color,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverdueCard(
    row: HomeRow,
    now: Long,
    overlapping: List<ActiveDose>,
    onClick: () -> Unit,
    onTake: () -> Unit,
    onSkip: () -> Unit,
    onSnooze: (Int) -> Unit,
) {
    val context = LocalContext.current
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            DoseLine(row, now, contentColor = MaterialTheme.colorScheme.onErrorContainer)
            row.snoozedUntil?.let {
                Text(
                    stringResource(R.string.snoozed_until, formatTime(context, it)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            OverlappingDoses(overlapping, now, Modifier.padding(top = 8.dp), MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.height(12.dp))
            // Wraps onto a second line when large fonts make the buttons wider than the card.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SnoozeButton(onSnooze)
                OutlinedButton(onClick = onSkip) { Text(stringResource(R.string.skip)) }
                Button(onClick = onTake) { Text(stringResource(R.string.take)) }
            }
        }
    }
}

/** Snooze with a menu of 5 / 15 / 30 minutes. */
@Composable
private fun SnoozeButton(onSnooze: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text(stringResource(R.string.snooze)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(5, 15, 30).forEach { minutes ->
                DropdownMenuItem(
                    text = { Text(pluralStringResource(R.plurals.snooze_for_minutes, minutes, minutes)) },
                    onClick = {
                        open = false
                        onSnooze(minutes)
                    },
                )
            }
        }
    }
}

@Composable
private fun UpcomingRow(row: HomeRow, now: Long, overlapping: List<ActiveDose>, onClick: () -> Unit) {
    val context = LocalContext.current
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            DoseLine(row, now, contentColor = MaterialTheme.colorScheme.onSurface)
            row.snoozedUntil?.let {
                Text(
                    stringResource(R.string.postponed_until, formatDueInSentence(context, it, now)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OverlappingDoses(overlapping, now, Modifier.padding(top = 8.dp))
        }
    }
}

/** Medicine on the left; due time and countdown on the right (red when urgent or late). */
@Composable
private fun DoseLine(row: HomeRow, now: Long, contentColor: Color) {
    val context = LocalContext.current
    val remaining = row.dueAt - now
    val urgent = Countdown.isUrgent(remaining, row.preAlertMinutes)
    SplitRow(
        modifier = Modifier.fillMaxWidth(),
        leading = { MedicineLabel(row.medicine) },
    ) {
        Column(horizontalAlignment = Alignment.End) {
            Text(formatDue(context, row.dueAt, now), style = MaterialTheme.typography.titleMedium, color = contentColor, textAlign = TextAlign.End)
            row.usualAt?.let {
                Text(
                    stringResource(R.string.usual_time, formatTime(context, it)),
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
                    textAlign = TextAlign.End,
                )
            }
            Text(
                when {
                    remaining > 0 -> stringResource(R.string.countdown_in, Countdown.formatRemaining(remaining))
                    -remaining < Countdown.MINUTE_MS -> stringResource(R.string.countdown_due_now)
                    else -> stringResource(R.string.countdown_late, Countdown.formatDuration(-remaining))
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
                color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
    }
}
