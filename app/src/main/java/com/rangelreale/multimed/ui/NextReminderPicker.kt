package com.rangelreale.multimed.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rangelreale.multimed.R
import com.rangelreale.multimed.reminder.NextDose
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.ZoneId

/** The current time, refreshed at every whole minute. */
@Composable
fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(Countdown.untilNextMinute(System.currentTimeMillis()))
            now = System.currentTimeMillis()
        }
    }
    return now
}

/** What the next-reminder picker chose: a duration after the dose, or a clock time. */
@Stable
class NextReminderState(initialMinutes: Int, initialAt: LocalTime? = null) {
    var useTime by mutableStateOf(initialAt != null)
    var minutes by mutableIntStateOf(initialMinutes)
    var at by mutableStateOf(initialAt)

    fun toNextDose(): NextDose? = if (useTime) at?.let { NextDose.At(it) } else NextDose.After(minutes)
}

@Composable
fun rememberNextReminderState(key: Any?, initialMinutes: Int, initialAt: LocalTime? = null) =
    remember(key) { NextReminderState(initialMinutes, initialAt) }

/**
 * tdtt's next-reminder picker: a duration (quick choices, ±15 min) or a clock time, the
 * resulting next dose time, and one tap to round it down or up to :00 / :30 (which switches to
 * that clock time).
 *
 * @param quickChoices the rule's default duration first, then the recently used ones.
 * @param takenAt when the dose was taken: durations count from it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NextReminderPicker(
    state: NextReminderState,
    quickChoices: List<Int>,
    takenAt: Long,
    now: Long,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    var pickTime by remember { mutableStateOf(false) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = !state.useTime,
                onClick = { state.useTime = false },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            ) { Text(stringResource(R.string.mode_duration)) }
            SegmentedButton(
                selected = state.useTime,
                onClick = {
                    state.useTime = true
                    if (state.at == null) pickTime = true
                },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            ) { Text(stringResource(R.string.mode_at_time)) }
        }

        if (!state.useTime) {
            // Equal-width buttons with one-line labels, so a large font never makes them wrap or grow.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    onClick = { state.minutes = NextReminderMath.step(state.minutes, -1) },
                    modifier = Modifier.weight(1f),
                ) {
                    FitText(stringResource(R.string.step_minus_15))
                }
                Text(
                    Countdown.formatMinutes(state.minutes),
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.widthIn(min = 96.dp),
                )
                FilledTonalButton(
                    onClick = { state.minutes = NextReminderMath.step(state.minutes, 1) },
                    modifier = Modifier.weight(1f),
                ) {
                    FitText(stringResource(R.string.step_plus_15))
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                quickChoices.forEach { minutes ->
                    FilterChip(
                        selected = state.minutes == minutes,
                        onClick = { state.minutes = minutes },
                        label = { Text(Countdown.formatMinutes(minutes)) },
                    )
                }
            }
        } else {
            OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.fillMaxWidth()) {
                Text(
                    state.at?.let { formatDue(context, NextReminderMath.resolve(takenAt, NextDose.At(it), now, zone), now) }
                        ?: stringResource(R.string.pick_time),
                )
            }
        }

        state.toNextDose()?.let { next ->
            val due = NextReminderMath.resolve(takenAt, next, now, zone)
            Text(
                if (due > now) {
                    stringResource(R.string.next_dose_at, formatDueInSentence(context, due, now), Countdown.formatRemaining(due - now))
                } else {
                    stringResource(R.string.next_dose_at_past, formatDueInSentence(context, due, now))
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (due > now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            val rounded = NextReminderMath.roundChoices(due, now, zone)
            if (rounded.isNotEmpty()) {
                // Rounding switches to the clock time so the reminder lands exactly on :00 / :30.
                // FlowRow: with a large font the buttons move to the next line instead of being squeezed.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(R.string.round_to),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                    rounded.forEach { time ->
                        OutlinedButton(onClick = {
                            state.at = time.toLocalTime(zone)
                            state.useTime = true
                        }) {
                            val arrow = if (time < due) R.string.round_down else R.string.round_up
                            Text(stringResource(arrow, formatTime(context, time)), maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }

    if (pickTime) {
        TimePickerDialog(
            title = stringResource(R.string.next_reminder_at),
            initial = state.at ?: (takenAt + state.minutes * Countdown.MINUTE_MS).toLocalTime(zone),
            onDismiss = {
                pickTime = false
                if (state.at == null) state.useTime = false
            },
            onConfirm = {
                state.at = it
                pickTime = false
            },
        )
    }
}
