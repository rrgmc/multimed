package com.rangelreale.multimed.reminder

/** [AlertEffects] on the device: AlarmManager, the ringing service and notifications. */
class AndroidAlerts(
    private val scheduler: AlarmScheduler,
    private val notifications: Notifications,
) : AlertEffects {
    override fun scheduleAlarm(triggerAt: Long) = scheduler.schedule(triggerAt)

    override fun cancelAlarm() = scheduler.cancel()

    override fun ring(alarm: RingingAlarm) = notifications.ring(alarm)

    override fun updateRinging(alarm: RingingAlarm) = notifications.updateAlarm(alarm)

    override fun dismissAlarm() = notifications.dismissAlarm()

    override fun updateSetupWarnings() = notifications.updateSetupWarnings(scheduler.canScheduleExact())

    override fun scheduleHeadsUp(plan: HeadsUpPlan?) {
        if (plan == null) scheduler.cancelHeadsUp() else scheduler.scheduleHeadsUp(plan.showAt)
    }

    override fun showHeadsUp(applicable: HeadsUpBanner, newIds: Set<Long>) = notifications.showHeadsUp(applicable, newIds)

    override fun updateHeadsUp(applicable: HeadsUpBanner?) = notifications.updateHeadsUp(applicable)

    override fun hideHeadsUp() = notifications.cancelHeadsUp()

    override fun refreshWidget() {
        // M7: refresh the home-screen widget.
    }
}
