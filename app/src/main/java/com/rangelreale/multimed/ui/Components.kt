package com.rangelreale.multimed.ui

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rangelreale.multimed.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date

/** A clock time in the user's 12 / 24-hour format. */
fun formatTime(context: Context, millis: Long): String = DateFormat.getTimeFormat(context).format(Date(millis))

/** Formats wall-clock times in the user's 12 / 24-hour format. */
fun clockFormatter(context: Context): (LocalTime) -> String {
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    val formatter = DateTimeFormatter.ofPattern(pattern, context.resources.configuration.locales[0])
    return { formatter.format(it) }
}

@Composable
fun rememberClockFormatter(): (LocalTime) -> String {
    val context = LocalContext.current
    return remember(context) { clockFormatter(context) }
}

/** A due time with its day when not today: "08:00", "Tomorrow 08:00", "Wed, Mar 4 08:00". */
fun formatDue(context: Context, dueAt: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val time = formatTime(context, dueAt)
    return when (Countdown.daysFromToday(dueAt, now, zone)) {
        0L -> time
        1L -> context.getString(R.string.due_tomorrow, time)
        -1L -> context.getString(R.string.due_yesterday, time)
        else -> {
            val flags = DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
            context.getString(R.string.due_on_day, DateUtils.formatDateTime(context, dueAt, flags), time)
        }
    }
}

/**
 * A due time inside a sentence, after a verb: "at 08:00", "tomorrow at 08:00",
 * "on Wed, Mar 4 at 08:00" (so "Resumes tomorrow at 3:35 AM" reads naturally).
 */
fun formatDueInSentence(context: Context, dueAt: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val time = formatTime(context, dueAt)
    return when (Countdown.daysFromToday(dueAt, now, zone)) {
        0L -> context.getString(R.string.due_at_today, time)
        1L -> context.getString(R.string.due_at_tomorrow, time)
        -1L -> context.getString(R.string.due_at_yesterday, time)
        else -> {
            val flags = DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
            context.getString(R.string.due_at_day, DateUtils.formatDateTime(context, dueAt, flags), time)
        }
    }
}

/** A local date in the user's medium date format. */
fun formatDate(context: Context, date: LocalDate): String =
    DateFormat.getMediumDateFormat(context).format(Date.from(date.atStartOfDay(ZoneId.systemDefault()).toInstant()))

fun Long.toLocalTime(zone: ZoneId = ZoneId.systemDefault()): LocalTime =
    Instant.ofEpochMilli(this).atZone(zone).toLocalTime()

/** The medicine's color as a small filled circle. */
@Composable
fun ColorDot(color: Int, modifier: Modifier = Modifier, size: Dp = 12.dp) {
    Box(modifier.size(size).background(Color(color), CircleShape))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerDialog(
    title: String,
    initial: LocalTime,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit,
) {
    val context = LocalContext.current
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = DateFormat.is24HourFormat(context),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Dates up to [latest] (any date when null). */
@OptIn(ExperimentalMaterial3Api::class)
private fun latestDate(latest: LocalDate?): SelectableDates = object : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean =
        latest == null || !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isAfter(latest)

    override fun isSelectableYear(year: Int): Boolean = latest == null || year <= latest.year
}

/** Picks a date; [latest] is the last selectable one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerModal(
    initial: LocalDate?,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
    latest: LocalDate? = null,
) {
    // The date picker works in UTC midnights.
    val state = rememberDatePickerState(
        initialSelectedDateMillis = (initial ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = latestDate(latest),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let {
                        onConfirm(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                    } ?: onDismiss()
                },
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DatePicker(state = state)
    }
}

/** One choice out of [options]; choosing closes the dialog. */
@Composable
fun ChoiceDialog(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column { options.forEachIndexed { i, option -> RadioRow(option, i == selected) { onSelect(i) } } } },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 16.dp, start = 8.dp))
        Text(label)
    }
}
