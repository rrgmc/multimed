package com.rangelreale.multimed.reminder

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.rangelreale.multimed.appContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** Runs [block] off the main thread while keeping the receiver alive. */
private fun BroadcastReceiver.runAsync(context: Context, block: suspend (ReminderController) -> Unit) {
    val pending = goAsync()
    val controller = context.appContainer.controller
    receiverScope.launch {
        try {
            block(controller)
        } finally {
            pending.finish()
        }
    }
}

/** The exact alarm fired: ring for the doses due now. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runAsync(context) { it.onAlarmFired() }
    }
}

/** The heads-up alarm fired: show the banner for the doses coming up. */
class HeadsUpReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runAsync(context) { it.onHeadsUp() }
    }
}

/** Actions of the alarm notification and the heads-up banner. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_SNOOZE_ALL -> {
                val minutes = intent.getIntExtra(EXTRA_MINUTES, DEFAULT_SNOOZE_MINUTES)
                runAsync(context) { it.snoozeAll(minutes) }
            }
            ACTION_STOP_FOR_TODAY -> {
                val id = intent.getLongExtra(EXTRA_ID, 0)
                if (id != 0L) runAsync(context) { it.stopForToday(id) }
            }
            ACTION_HIDE_HEADS_UP -> {
                val ids = intent.getLongArrayExtra(EXTRA_IDS) ?: LongArray(0)
                val dueTimes = intent.getLongArrayExtra(EXTRA_DUE_TIMES) ?: LongArray(0)
                val doses = ids.zip(dueTimes).map { (id, dueAt) -> DueDose(id, dueAt) }
                runAsync(context) { it.hideHeadsUp(doses) }
            }
        }
    }

    companion object {
        const val ACTION_SNOOZE_ALL = "com.rangelreale.multimed.SNOOZE_ALL"
        const val ACTION_HIDE_HEADS_UP = "com.rangelreale.multimed.HIDE_HEADS_UP"
        const val ACTION_STOP_FOR_TODAY = "com.rangelreale.multimed.STOP_FOR_TODAY"
        const val EXTRA_ID = "id"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_IDS = "ids"
        const val EXTRA_DUE_TIMES = "due_times"
        private const val DEFAULT_SNOOZE_MINUTES = 5
    }
}

/** Restores the alarm after reboot, app update, clock or time-zone changes, or exact-alarm grant. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        runAsync(context) { it.reschedule() }
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}
