package com.rangelreale.multimed.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rangelreale.multimed.R
import com.rangelreale.multimed.ui.NextReminderMath
import com.rangelreale.multimed.ui.NextReminderPicker
import com.rangelreale.multimed.ui.formatDueInSentence
import com.rangelreale.multimed.ui.rememberNextReminderState
import com.rangelreale.multimed.ui.rememberNow
import java.time.ZoneId

/** Durations offered to postpone a dose by, from its due time. */
private val POSTPONE_CHOICES = listOf(30, 60, 120, 180)

/**
 * *Postpone to…* the next dose of a medicine, before it is due: a duration after its due time or
 * a clock time, with the same picker as taking a dose. Only this dose moves.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostponeSheet(
    row: HomeRow,
    onDismiss: () -> Unit,
    onConfirm: (until: Long) -> Unit,
) {
    val context = LocalContext.current
    val now = rememberNow()
    val next = rememberNextReminderState(key = row.medicine.id to row.dueAt, initialMinutes = 60)
    val until = next.toNextDose()?.let { NextReminderMath.resolve(row.dueAt, it, now, ZoneId.systemDefault()) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.postpone), style = MaterialTheme.typography.headlineSmall)
            MedicineLabel(row.medicine)
            Text(stringResource(R.string.dose_due, formatDueInSentence(context, row.dueAt, now)), style = MaterialTheme.typography.bodyMedium)
            NextReminderPicker(next, POSTPONE_CHOICES, row.dueAt, now)
            Button(
                onClick = { until?.let(onConfirm) },
                enabled = until != null && until > row.dueAt,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.postpone)) }
        }
    }
}
