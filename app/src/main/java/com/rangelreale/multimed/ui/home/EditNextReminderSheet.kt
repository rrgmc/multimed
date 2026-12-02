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
import com.rangelreale.multimed.reminder.NextDose
import com.rangelreale.multimed.ui.NextReminderPicker
import com.rangelreale.multimed.ui.formatDueInSentence
import com.rangelreale.multimed.ui.rememberNextReminderState
import com.rangelreale.multimed.ui.rememberNow
import com.rangelreale.multimed.ui.toLocalTime

/**
 * *Edit next reminder* of an AfterDose medicine (tdtt's `EditNextReminderSheet`): a new
 * duration from the last dose, or a clock time, with the same picker as taking a dose.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditNextReminderSheet(
    info: NextReminderInfo,
    onDismiss: () -> Unit,
    onConfirm: (NextDose) -> Unit,
) {
    val context = LocalContext.current
    val now = rememberNow()
    val next = rememberNextReminderState(
        key = info.choice.medicine.id,
        initialMinutes = info.plannedMinutes ?: info.choice.defaultMinutes,
        initialAt = if (info.plannedMinutes == null) info.plannedAt.toLocalTime() else null,
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.edit_next_reminder), style = MaterialTheme.typography.headlineSmall)
            MedicineLabel(info.choice.medicine)
            Text(
                stringResource(R.string.last_taken_at, formatDueInSentence(context, info.lastTakenAt, now)),
                style = MaterialTheme.typography.bodyMedium,
            )
            NextReminderPicker(next, info.choice.quickChoices, info.lastTakenAt, now)
            Button(
                onClick = { next.toNextDose()?.let(onConfirm) },
                enabled = next.toNextDose() != null,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.save)) }
        }
    }
}
