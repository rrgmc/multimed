package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.AlertSettings

/** One medicine in a ringing alarm. */
data class RingingDose(val medicineId: Long, val name: String, val doseText: String, val dueAt: Long)

/** What is ringing: the group's doses (by due time) and how it rings (the strongest settings). */
data class RingingAlarm(val doses: List<RingingDose>, val alert: AlertSettings) {
    /** The earliest due time of the group. */
    val dueAt: Long get() = doses.minOf { it.dueAt }
}

/**
 * The Android side effects [ReminderController.applyLocked] drives: the one exact alarm, the
 * ringing service with its notification, and the hooks later milestones fill in. An interface so
 * the controller stays testable without a device.
 */
interface AlertEffects {
    /** Schedules the one exact alarm (`setAlarmClock`), replacing the previous one. */
    fun scheduleAlarm(triggerAt: Long)

    fun cancelAlarm()

    /** Starts ringing for [alarm] (foreground service + alarm notification, or the fallback). */
    fun ring(alarm: RingingAlarm)

    /** The group changed while ringing (a dose answered): updates a visible alarm notification. */
    fun updateRinging(alarm: RingingAlarm)

    /** Nothing is ringing anymore: stops the service and removes the alarm notification. */
    fun dismissAlarm()

    /** Posts or clears the fix-it notifications (alarm screen cannot show, no exact alarms). */
    fun updateSetupWarnings()

    /** M5 hook: schedule (or cancel, for null) the heads-up banner. Not implemented in M3. */
    fun scheduleHeadsUp(plan: HeadsUpPlan?)

    /** M7 hook: refresh the home-screen widget after a state change. Not implemented in M3. */
    fun refreshWidget()
}
