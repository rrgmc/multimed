package com.rangelreale.multimed.ui.home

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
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
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.formatDue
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
    val permissions = rememberPermissionStatus()

    // Take from the alarm notification: open the take flow for that medicine.
    LaunchedEffect(takeRequest, state.loaded) {
        if (takeRequest != null && state.loaded) {
            if (state.choices.any { it.medicine.id == takeRequest }) takeFor = takeRequest
            onTakeRequestHandled()
        }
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
                )
            }
            HomeFab(state, onClick = { takeAny = true })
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
            onConfirm = { medicine: Medicine, takenAt: Long ->
                viewModel.take(medicine, takenAt)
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

@Composable
private fun HomeList(
    state: HomeState,
    onTake: (HomeRow) -> Unit,
    onSkip: (HomeRow) -> Unit,
    onSnooze: (HomeRow, Int) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.overdue.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.section_overdue)) }
            items(state.overdue, key = { "o${it.medicine.id}-${it.dueAt}" }) { row ->
                OverdueCard(row, state.now, onTake = { onTake(row) }, onSkip = { onSkip(row) }, onSnooze = { onSnooze(row, it) })
            }
        }
        item { SectionTitle(stringResource(R.string.section_upcoming)) }
        if (state.upcoming.isEmpty()) {
            item { Text(stringResource(R.string.home_nothing_due), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(state.upcoming, key = { "u${it.medicine.id}-${it.dueAt}" }) { row -> UpcomingRow(row, state.now) }
        if (state.notScheduled.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.section_not_scheduled)) }
            items(state.notScheduled, key = { "n${it.id}" }) { MedicineLabel(it, Modifier.padding(vertical = 4.dp)) }
            item {
                Text(
                    stringResource(R.string.not_scheduled_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
private fun OverdueCard(row: HomeRow, now: Long, onTake: () -> Unit, onSkip: () -> Unit, onSnooze: (Int) -> Unit) {
    val context = LocalContext.current
    Card(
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
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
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
private fun UpcomingRow(row: HomeRow, now: Long) {
    Card(Modifier.fillMaxWidth()) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            DoseLine(row, now, contentColor = MaterialTheme.colorScheme.onSurface)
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
