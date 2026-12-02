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
}
