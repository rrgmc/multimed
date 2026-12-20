package com.rangelreale.multimed.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.formatDueInSentence
import com.rangelreale.multimed.ui.formatTime

/** What a tap on a Home item selected: a dose, a medicine with nothing scheduled, or a stopped one. */
sealed interface HomeSelection {
    val medicine: Medicine

    data class Dose(val row: HomeRow) : HomeSelection {
        override val medicine get() = row.medicine
    }

    data class Unscheduled(override val medicine: Medicine) : HomeSelection

    data class Stopped(val row: StoppedRow) : HomeSelection {
        override val medicine get() = row.medicine
    }
}

/** Finds the selection for [medicineId] (and the dose due at [dueAt], if any) in the current state. */
fun HomeState.findSelection(medicineId: Long, dueAt: Long?): HomeSelection? {
    if (dueAt != null) {
        return (overdue + upcoming).firstOrNull { it.medicine.id == medicineId && it.dueAt == dueAt }?.let { HomeSelection.Dose(it) }
    }
    stopped.firstOrNull { it.medicine.id == medicineId }?.let { return HomeSelection.Stopped(it) }
    return notScheduled.firstOrNull { it.id == medicineId }?.let { HomeSelection.Unscheduled(it) }
}

/** The actions a Home item's popup offers; each closes the popup. */
class DoseActions(
    val onTake: (Medicine) -> Unit,
    val onSkip: (HomeRow) -> Unit,
    val onSnooze: (HomeRow, Int) -> Unit,
    val onPostpone: (HomeRow, Int) -> Unit,
    /** Opens the picker to postpone the next dose by any duration or to a clock time. */
    val onPostponeTo: (HomeRow) -> Unit,
    val onEditNext: (Medicine) -> Unit,
    val onStopForToday: (Medicine) -> Unit,
    val onResume: (Medicine) -> Unit,
    val onEditMedicine: (Medicine) -> Unit,
)

private val SNOOZE_MINUTES = listOf(5, 15, 30)
private val POSTPONE_MINUTES = listOf(15, 30, 60)

/**
 * The popup of a Home item, laid out like the alarm screen's card: the medicine, when its dose is
 * due (or why nothing is), its last dose, overlapping doses and notes, then only the actions that apply to it.
 */
@Composable
fun DoseActionsDialog(
    selection: HomeSelection,
    state: HomeState,
    actions: DoseActions,
    onDismiss: () -> Unit,
) {
    val medicine = selection.medicine
    val dose = (selection as? HomeSelection.Dose)?.row
    val stopped = selection is HomeSelection.Stopped
    // Nothing scheduled (AfterDose not started, or its dose skipped): Start logs the dose the
    // reminders count from; stopping it for today would change nothing.
    val unscheduled = selection is HomeSelection.Unscheduled
    fun run(action: () -> Unit) {
        onDismiss()
        action()
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Details(selection, state)
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { run { actions.onTake(medicine) } }, modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(
                                when {
                                    unscheduled -> R.string.start
                                    dose?.overdue == true -> R.string.take
                                    else -> R.string.take_now
                                },
                            ),
                        )
                    }
                    if (dose != null && (dose.overdue || dose.isNext)) {
                        OutlinedButton(onClick = { run { actions.onSkip(dose) } }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(if (dose.overdue) R.string.skip else R.string.skip_this_dose))
                        }
                    }
                }
                when {
                    dose == null -> Unit
                    dose.overdue -> MinutesRow(stringResource(R.string.snooze), SNOOZE_MINUTES) { m -> run { actions.onSnooze(dose, m) } }
                    dose.isNext -> {
                        MinutesRow(stringResource(R.string.postpone), POSTPONE_MINUTES) { m -> run { actions.onPostpone(dose, m) } }
                        OutlinedButton(onClick = { run { actions.onPostponeTo(dose) } }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.postpone_to))
                        }
                    }
                }
                if (medicine.id in state.nextReminders) {
                    OutlinedButton(onClick = { run { actions.onEditNext(medicine) } }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.edit_next_reminder))
                    }
                }
                if (stopped) {
                    OutlinedButton(onClick = { run { actions.onResume(medicine) } }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.resume))
                    }
                } else if (!unscheduled) {
                    OutlinedButton(onClick = { run { actions.onStopForToday(medicine) } }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.stop_for_today))
                    }
                }
                OutlinedButton(onClick = { run { actions.onEditMedicine(medicine) } }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.edit_medicine))
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.close))
                }
            }
        }
    }
}

/** The medicine, its dose's due time and countdown (or its state), last dose and notes. */
@Composable
private fun Details(selection: HomeSelection, state: HomeState) {
    val context = LocalContext.current
    val now = state.now
    val medicine = selection.medicine
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    MedicineLabel(medicine)
    when (selection) {
        is HomeSelection.Dose -> {
            val row = selection.row
            val remaining = row.dueAt - now
            Text(stringResource(R.string.dose_due, formatDueInSentence(context, row.dueAt, now)), style = MaterialTheme.typography.titleMedium)
            row.usualAt?.let {
                Text(stringResource(R.string.usual_time, formatTime(context, it)), style = MaterialTheme.typography.bodyMedium, color = secondary)
            }
            Text(
                when {
                    remaining > 0 -> stringResource(R.string.countdown_in, Countdown.formatRemaining(remaining))
                    -remaining < Countdown.MINUTE_MS -> stringResource(R.string.countdown_due_now)
                    else -> stringResource(R.string.countdown_late, Countdown.formatDuration(-remaining))
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = if (Countdown.isUrgent(remaining, row.preAlertMinutes)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            row.snoozedUntil?.let {
                Text(
                    if (row.overdue) {
                        stringResource(R.string.snoozed_until, formatTime(context, it))
                    } else {
                        stringResource(R.string.postponed_until, formatDueInSentence(context, it, now))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        is HomeSelection.Unscheduled -> {
            Text(stringResource(R.string.section_not_scheduled), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.start_hint), style = MaterialTheme.typography.bodyMedium, color = secondary)
        }
        is HomeSelection.Stopped -> {
            val row = selection.row
            Text(stringResource(R.string.section_stopped), style = MaterialTheme.typography.titleMedium)
            when {
                row.effectEndsAt != null -> stringResource(
                    if (row.effectEndsAt > now) R.string.effect_ends_at else R.string.effect_ended_at,
                    formatDueInSentence(context, row.effectEndsAt, now),
                )
                row.afterDose && row.nextDueAt == null -> stringResource(R.string.stopped_until_next_dose)
                row.nextDueAt != null -> stringResource(R.string.resumes_at, formatDueInSentence(context, row.nextDueAt, now))
                else -> null
            }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = secondary) }
        }
    }
    state.lastTakenAt[medicine.id]?.let {
        Text(stringResource(R.string.last_taken_at, formatDueInSentence(context, it, now)), style = MaterialTheme.typography.bodyMedium, color = secondary)
    }
    OverlappingDoses(state.overlapping[medicine.id].orEmpty(), now)
    if (medicine.notes.isNotBlank()) {
        Text(medicine.notes, style = MaterialTheme.typography.bodyMedium, color = secondary)
    }
}

/** A label over a button per duration. */
@Composable
private fun MinutesRow(label: String, minutes: List<Int>, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            minutes.forEach { m ->
                FilledTonalButton(onClick = { onPick(m) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.minutes_short, m), maxLines = 1)
                }
            }
        }
    }
}
