package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.AlertSettings
import com.rangelreale.multimed.data.DoseAmount

/** One medicine in a ringing alarm. */
data class RingingDose(val medicineId: Long, val name: String, val dose: DoseAmount?, val dueAt: Long)

/** What is ringing: the group's doses (by due time) and how it rings (the strongest settings). */
data class RingingAlarm(val doses: List<RingingDose>, val alert: AlertSettings) {
    /** The earliest due time of the group. */
    val dueAt: Long get() = doses.minOf { it.dueAt }
}

/** The heads-up banner: the doses (by due time) it announces, with a countdown to the first. */
data class HeadsUpBanner(val doses: List<RingingDose>) {
    /** The earliest due time: the countdown's end. */
    val dueAt: Long get() = doses.minOf { it.dueAt }

    val medicineIds: Set<Long> get() = doses.map { it.medicineId }.toSet()

    companion object {
        /**
         * The banner to post when a heads-up alarm fires: the doses of [newIds] plus those of a
         * banner still [visibleIds], restricted to the doses a banner still applies to
         * ([applicable]). A banner the user hid is not visible, so it does not come back.
         */
        fun merge(applicable: HeadsUpBanner?, visibleIds: Set<Long>, newIds: Set<Long>): HeadsUpBanner? =
            restrict(applicable, visibleIds + newIds)

        /**
         * A visible banner (of [visibleIds]) after a state change: only the doses it still
         * applies to ([applicable]), or null to remove it.
         */
        fun restrict(applicable: HeadsUpBanner?, visibleIds: Set<Long>): HeadsUpBanner? {
            val doses = applicable?.doses.orEmpty().filter { it.medicineId in visibleIds }
            return if (doses.isEmpty()) null else HeadsUpBanner(doses)
        }
    }
}

/**
 * The Android side effects [ReminderController.applyLocked] drives: the one exact alarm, the
 * ringing service with its notification, the heads-up banner and the widget. An interface so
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

    /**
     * Schedules the exact (non alarm-clock) wakeup alarm for the next heads-up banner at
     * [HeadsUpPlan.showAt], replacing the previous one; cancels it for null.
     */
    fun scheduleHeadsUp(plan: HeadsUpPlan?)

    /**
     * Posts the heads-up banner (silent, with a countdown) for the doses of [newIds] plus those
     * of a banner still visible, as [HeadsUpBanner.merge] decides from [applicable].
     */
    fun showHeadsUp(applicable: HeadsUpBanner, newIds: Set<Long>)

    /**
     * Keeps a visible banner to the doses it still applies to ([HeadsUpBanner.restrict]) or
     * removes it; never posts a banner that is not showing.
     */
    fun updateHeadsUp(applicable: HeadsUpBanner?)

    /** Removes the banner (its Hide action). */
    fun hideHeadsUp()

    /** Redraws the home-screen widget after a state change (in the background, never throwing). */
    fun refreshWidget()
}
