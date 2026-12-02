package com.rangelreale.multimed.ui.home

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.reminder.NextDose
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.formatDue
import com.rangelreale.multimed.ui.formatDueInSentence
import com.rangelreale.multimed.ui.formatTime
import com.rangelreale.multimed.ui.settings.rememberPermissionStatus

@Composable
fun HomeScreen(
    onOpenMedicines: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    takeRequest: Long? = null,
    onTakeRequestHandled: () -> Unit = {},
    viewModel: HomeViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var takeFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var takeAny by rememberSaveable { mutableStateOf(false) }
    var editNextFor by rememberSaveable { mutableStateOf<Long?>(null) }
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
                    actions = MedicineActions(
                        onEditNext = { editNextFor = it.id },
                        onStopForToday = viewModel::stopForToday,
                        onResume = viewModel::resume,
                    ),
                )
            }
            HomeFab(state, onClick = { takeAny = true })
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

    // Take now: any medicine; Take on an overdue row: that medicine.
    if (takeFor != null || takeAny) {
        val dismiss = {
            takeFor = null
            takeAny = false
        }
        TakeDoseSheet(
            choices = state.choices,
            initialMedicineId = takeFor,
            onDismiss = dismiss,
            onConfirm = { medicine: Medicine, takenAt: Long, next: NextDose? ->
                viewModel.take(medicine, takenAt, next)
                dismiss()
            },
        )
    }
}

@Composable
private fun BoxScope.HomeFab(state: HomeState, onClick: () -> Unit) {
    if (state.choices.isEmpty()) return
    ExtendedFloatingActionButton(
        onClick = onClick,
        icon = { Icon(Icons.Filled.Check, contentDescription = null) },
        text = { Text(stringResource(R.string.take_now)) },
        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
    )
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
    }
}

/** The per-medicine actions of a Home row's menu and of the stopped section. */
private class MedicineActions(
    val onEditNext: (Medicine) -> Unit,
    val onStopForToday: (Medicine) -> Unit,
    val onResume: (Medicine) -> Unit,
)

@Composable
private fun HomeList(
    state: HomeState,
    onTake: (HomeRow) -> Unit,
    onSkip: (HomeRow) -> Unit,
    onSnooze: (HomeRow, Int) -> Unit,
    actions: MedicineActions,
) {
    val menu: @Composable (Medicine, Color) -> Unit = { medicine, color ->
        RowMenu(medicine, canEditNext = medicine.id in state.nextReminders, actions, color)
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.overdue.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.section_overdue)) }
            items(state.overdue, key = { "o${it.medicine.id}-${it.dueAt}" }) { row ->
                OverdueCard(row, state.now, onTake = { onTake(row) }, onSkip = { onSkip(row) }, onSnooze = { onSnooze(row, it) }, menu = menu)
            }
        }
        item { SectionTitle(stringResource(R.string.section_upcoming)) }
        if (state.upcoming.isEmpty()) {
            item { Text(stringResource(R.string.home_nothing_due), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(state.upcoming, key = { "u${it.medicine.id}-${it.dueAt}" }) { row -> UpcomingRow(row, state.now, menu) }
        if (state.notScheduled.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.section_not_scheduled)) }
            items(state.notScheduled, key = { "n${it.id}" }) { medicine ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MedicineLabel(medicine, Modifier.weight(1f).padding(vertical = 4.dp))
                    menu(medicine, MaterialTheme.colorScheme.onSurfaceVariant)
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
                StoppedCard(row, state.now, onResume = { actions.onResume(row.medicine) })
            }
        }
    }
}

/** The ⋮ menu of a medicine's row: Edit next reminder (AfterDose with a dose logged), Stop for today. */
@Composable
private fun RowMenu(medicine: Medicine, canEditNext: Boolean, actions: MedicineActions, color: Color) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options), tint = color)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (canEditNext) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.edit_next_reminder)) },
                    onClick = {
                        open = false
                        actions.onEditNext(medicine)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.stop_for_today)) },
                onClick = {
                    open = false
                    actions.onStopForToday(medicine)
                },
            )
        }
    }
}

/**
 * A medicine stopped for today with Resume. AfterDose: "Effect ends at" its planned next dose
 * with a countdown (red when close, as in tdtt); fixed rules: when it resumes.
 */
@Composable
private fun StoppedCard(row: StoppedRow, now: Long, onResume: () -> Unit) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MedicineLabel(row.medicine, Modifier.weight(1f))
                val endsAt = row.effectEndsAt
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 8.dp)) {
                    when {
                        endsAt != null -> {
                            Text(
                                stringResource(R.string.effect_ends_at, formatDueInSentence(context, endsAt, now)),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            val remaining = endsAt - now
                            Text(
                                if (remaining > 0) {
                                    stringResource(R.string.countdown_in, Countdown.formatRemaining(remaining))
                                } else {
                                    stringResource(R.string.effect_ended_ago, Countdown.formatDuration(-remaining))
                                },
                                style = MaterialTheme.typography.bodyLarge,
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
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        row.nextDueAt != null -> Text(
                            stringResource(R.string.resumes_at, formatDueInSentence(context, row.nextDueAt, now)),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
            TextButton(onClick = onResume, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.resume)) }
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

@Composable
private fun OverdueCard(
    row: HomeRow,
    now: Long,
    onTake: () -> Unit,
    onSkip: () -> Unit,
    onSnooze: (Int) -> Unit,
    menu: @Composable (Medicine, Color) -> Unit,
) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 16.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { DoseLine(row, now, contentColor = MaterialTheme.colorScheme.onErrorContainer) }
                menu(row.medicine, MaterialTheme.colorScheme.onErrorContainer)
            }
            row.snoozedUntil?.let {
                Text(
                    stringResource(R.string.snoozed_until, formatTime(context, it)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End).padding(end = 12.dp)) {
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
private fun UpcomingRow(row: HomeRow, now: Long, menu: @Composable (Medicine, Color) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { DoseLine(row, now, contentColor = MaterialTheme.colorScheme.onSurface) }
            menu(row.medicine, MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Medicine on the left; due time and countdown on the right (red when urgent or late). */
@Composable
private fun DoseLine(row: HomeRow, now: Long, contentColor: Color) {
    val context = LocalContext.current
    val remaining = row.dueAt - now
    val urgent = Countdown.isUrgent(remaining, row.preAlertMinutes)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MedicineLabel(row.medicine, Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(formatDue(context, row.dueAt, now), style = MaterialTheme.typography.titleMedium, color = contentColor)
            Text(
                when {
                    remaining > 0 -> stringResource(R.string.countdown_in, Countdown.formatRemaining(remaining))
                    -remaining < Countdown.MINUTE_MS -> stringResource(R.string.countdown_due_now)
                    else -> stringResource(R.string.countdown_late, Countdown.formatDuration(-remaining))
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
    }
}
