package com.rangelreale.multimed.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.rangelreale.multimed.MainActivity

/**
 * The one exact alarm for the earliest trigger over all medicines. `setAlarmClock` is exact,
 * wakes the device from Doze and lets the receiver start the ringing foreground service.
 */
class AlarmScheduler(private val context: Context) {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, AlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun canScheduleExact(): Boolean = alarmManager.canScheduleExactAlarms()

    fun schedule(triggerAt: Long) {
        val operation = alarmIntent()
        if (canScheduleExact()) {
            // Shown by the system as the next alarm clock; tapping it opens the app.
            val show = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, show), operation)
        } else {
            // Without the exact alarm permission: the best inexact alarm (Home warns about it).
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
        }
    }

    fun cancel() {
        alarmManager.cancel(alarmIntent())
    }

    private fun headsUpIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_HEADS_UP,
        Intent(context, HeadsUpReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * The heads-up banner's alarm: exact and waking from Doze, but not `setAlarmClock`, so the
     * status bar keeps showing the dose's alarm as the next alarm clock (as in tdtt).
     */
    fun scheduleHeadsUp(triggerAt: Long) {
        if (canScheduleExact()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, headsUpIntent())
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, headsUpIntent())
        }
    }

    fun cancelHeadsUp() {
        alarmManager.cancel(headsUpIntent())
    }

    private companion object {
        const val REQUEST_HEADS_UP = 1
    }
}
