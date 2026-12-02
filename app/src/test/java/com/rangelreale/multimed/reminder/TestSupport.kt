package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.AlertSettings
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.ScheduleRule
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** New York: DST starts 2026-03-08 02:00 and ends 2026-11-01 02:00. */
val NY: ZoneId = ZoneId.of("America/New_York")

/** Berlin: DST starts 2026-03-29 02:00 and ends 2026-10-25 03:00. */
val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")

const val MIN = 60_000L
const val HOUR = 60 * MIN

/** Epoch millis of a wall-clock time in 2026. */
fun at(month: Int, day: Int, hour: Int, minute: Int = 0, zone: ZoneId = NY): Long =
    LocalDateTime.of(2026, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

fun t(hour: Int, minute: Int = 0): LocalTime = LocalTime.of(hour, minute)

fun show(millis: Long, zone: ZoneId = NY): String = Instant.ofEpochMilli(millis).atZone(zone).toString()

fun medicine(
    id: Long = 1,
    activeSince: Long = at(3, 1, 0),
    active: Boolean = true,
) = Medicine(id = id, name = "Medicine $id", activeSince = activeSince, active = active)

fun input(
    medicine: Medicine,
    vararg rules: ScheduleRule,
    events: List<DoseEvent> = emptyList(),
    state: MedicineAlertState = MedicineAlertState(),
    alert: AlertSettings = AlertSettings(),
) = MedicineInput(medicine, rules.toList(), events, state, alert)

fun taken(dueAt: Long?, takenAt: Long, medicineId: Long = 1, nextDueAt: Long? = null) =
    DoseEvent(medicineId = medicineId, status = DoseStatus.TAKEN, dueAt = dueAt, takenAt = takenAt, nextDueAt = nextDueAt)

fun missed(dueAt: Long, medicineId: Long = 1) =
    DoseEvent(medicineId = medicineId, status = DoseStatus.MISSED, dueAt = dueAt)

fun skipped(dueAt: Long, medicineId: Long = 1) =
    DoseEvent(medicineId = medicineId, status = DoseStatus.SKIPPED, dueAt = dueAt)

/** 08:00, 14:00 and 20:00 every day. */
fun threeTimesADay(medicineId: Long = 1) = ScheduleRule.timesOfDay(medicineId, listOf(t(8), t(14), t(20)))

/** Records what the controller asked the device to do. */
class FakeAlerts : AlertEffects {
    /** The scheduled alarm's trigger, or null when cancelled. */
    var alarmAt: Long? = null
    val rings = mutableListOf<RingingAlarm>()
    var updated: RingingAlarm? = null
    var dismissals = 0
    var headsUp: HeadsUpPlan? = null

    /** The heads-up banner showing (as the device would keep it), or null. */
    var banner: HeadsUpBanner? = null

    /** How many times a banner was posted (alerting). */
    var bannerPosts = 0

    override fun scheduleAlarm(triggerAt: Long) {
        alarmAt = triggerAt
    }

    override fun cancelAlarm() {
        alarmAt = null
    }

    override fun ring(alarm: RingingAlarm) {
        rings += alarm
    }

    override fun updateRinging(alarm: RingingAlarm) {
        updated = alarm
    }

    override fun dismissAlarm() {
        dismissals++
    }

    override fun updateSetupWarnings() = Unit

    override fun scheduleHeadsUp(plan: HeadsUpPlan?) {
        headsUp = plan
    }

    override fun showHeadsUp(applicable: HeadsUpBanner, newIds: Set<Long>) {
        banner = HeadsUpBanner.merge(applicable, banner?.medicineIds.orEmpty(), newIds)
        bannerPosts++
    }

    override fun updateHeadsUp(applicable: HeadsUpBanner?) {
        banner?.let { banner = HeadsUpBanner.restrict(applicable, it.medicineIds) }
    }

    override fun hideHeadsUp() {
        banner = null
    }

    override fun refreshWidget() = Unit
}
