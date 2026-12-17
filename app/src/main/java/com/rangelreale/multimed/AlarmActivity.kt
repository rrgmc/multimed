package com.rangelreale.multimed

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.rangelreale.multimed.i18n.AppLocales
import com.rangelreale.multimed.reminder.AlarmService
import com.rangelreale.multimed.ui.Countdown
import com.rangelreale.multimed.ui.SplitRow
import com.rangelreale.multimed.ui.alarm.AlarmRow
import com.rangelreale.multimed.ui.alarm.AlarmUiState
import com.rangelreale.multimed.ui.alarm.AlarmViewModel
import com.rangelreale.multimed.ui.formatTime
import com.rangelreale.multimed.ui.home.MedicineLabel
import com.rangelreale.multimed.ui.theme.MultimedTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Full-screen alarm, also over the lock screen: every medicine ringing now with Take / Skip /
 * Snooze, plus Take all and Snooze all for a group. Closes itself once nothing rings anymore,
 * whether answered here, from the notification or in the app.
 */
class AlarmActivity : ComponentActivity() {
    private val viewModel: AlarmViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        enableEdgeToEdge()
        // Not tied to the started state: also closes while covered (e.g. answered in the app).
        lifecycleScope.launch {
            viewModel.state.first { it.loaded && it.rows.isEmpty() }
            finish()
        }
        setContent {
            MultimedTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                if (state.loaded && state.rows.isNotEmpty()) {
                    AlarmScreen(
                        state = state,
                        onTake = { row -> if (row.opensTakeSheet) openTakeFlow(row.medicine.id) else viewModel.take(row) },
                        onSkip = viewModel::skip,
                        onSnooze = viewModel::snooze,
                        onStopForToday = viewModel::stopForToday,
                        onTakeAll = viewModel::takeAll,
                        onSnoozeAll = viewModel::snoozeAll,
                    )
                }
            }
        }
    }

    /**
     * Take for an AfterDose medicine: stops the sound and opens the take sheet with
     * the next-dose picker (unlocking first if needed). The dose stays due, so the alarm rings
     * again after the repeat interval if nothing is logged.
     */
    @VisibleForTesting
    internal fun openTakeFlow(medicineId: Long) {
        if (AlarmService.isRunning) {
            try {
                startService(AlarmService.silenceIntent(this))
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Could not silence the alarm", e)
            }
        }
        val open = {
            startActivity(MainActivity.takeIntent(this, medicineId))
            finish()
        }
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard.isKeyguardLocked) {
            keyguard.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() = open()
                },
            )
        } else {
            open()
        }
    }

    companion object {
        private const val TAG = "AlarmActivity"

        fun intent(context: Context): Intent = Intent(context, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}

private val SNOOZE_MINUTES = listOf(5, 15, 30)

@Composable
private fun AlarmScreen(
    state: AlarmUiState,
    onTake: (AlarmRow) -> Unit,
    onSkip: (AlarmRow) -> Unit,
    onSnooze: (AlarmRow, Int) -> Unit,
    onStopForToday: (AlarmRow) -> Unit,
    onTakeAll: () -> Unit,
    onSnoozeAll: (Int) -> Unit,
) {
    val group = state.rows.size > 1
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_stat_pill),
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    if (group) {
                        pluralStringResource(R.plurals.alarm_title_many, state.rows.size, state.rows.size)
                    } else {
                        stringResource(R.string.alarm_title_one, state.rows.first().medicine.name)
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.rows, key = { it.medicine.id }) { row ->
                    AlarmCard(
                        row = row,
                        now = state.now,
                        onTake = { onTake(row) },
                        onSkip = { onSkip(row) },
                        onSnooze = { onSnooze(row, it) },
                        onStopForToday = { onStopForToday(row) },
                    )
                }
            }
            if (group) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = onTakeAll, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                        Text(stringResource(R.string.take_all), style = MaterialTheme.typography.titleMedium)
                    }
                    SnoozeRow(label = stringResource(R.string.snooze_all), onSnooze = onSnoozeAll)
                }
            }
        }
    }
}

@Composable
private fun AlarmCard(
    row: AlarmRow,
    now: Long,
    onTake: () -> Unit,
    onSkip: () -> Unit,
    onSnooze: (Int) -> Unit,
    onStopForToday: () -> Unit,
) {
    val context = LocalContext.current
    val remaining = row.dueAt - now
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SplitRow(leading = { MedicineLabel(row.medicine) }) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatTime(context, row.dueAt), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
                    Text(
                        when {
                            remaining >= Countdown.MINUTE_MS ->
                                stringResource(R.string.countdown_in, Countdown.formatRemaining(remaining))
                            -remaining < Countdown.MINUTE_MS -> stringResource(R.string.countdown_due_now)
                            else -> stringResource(R.string.countdown_late, Countdown.formatDuration(-remaining))
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.End,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (row.medicine.notes.isNotBlank()) {
                Text(row.medicine.notes, style = MaterialTheme.typography.bodyLarge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onTake, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.take)) }
                OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.skip)) }
            }
            SnoozeRow(label = stringResource(R.string.snooze), onSnooze = onSnooze)
            OutlinedButton(onClick = onStopForToday, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.stop_for_today))
            }
        }
    }
}

@Composable
private fun SnoozeRow(label: String, onSnooze: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        SNOOZE_MINUTES.forEach { minutes ->
            FilledTonalButton(onClick = { onSnooze(minutes) }) {
                Text(stringResource(R.string.minutes_short, minutes))
            }
        }
    }
}
