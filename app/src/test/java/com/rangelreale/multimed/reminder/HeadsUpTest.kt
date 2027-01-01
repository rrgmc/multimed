package com.rangelreale.multimed.reminder

import com.rangelreale.multimed.data.AlertSettings
import com.rangelreale.multimed.data.GlobalSettings
import com.rangelreale.multimed.data.MedicineAlertState
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.data.resolveAlertSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The heads-up banner with per-medicine minutes, grouping, and when a shown banner still applies. */
class HeadsUpTest {
    private val group = 5

    /** A medicine due daily at [hour]:[minute] with yesterday's dose answered. */
    private fun daily(
        id: Long,
        hour: Int,
        minute: Int = 0,
        preAlert: Int = 10,
        state: MedicineAlertState = MedicineAlertState(),
    ) = input(
        medicine(id),
        ScheduleRule.timesOfDay(id, listOf(t(hour, minute))),
        events = listOf(taken(at(3, 9, hour, minute), at(3, 9, hour, minute), medicineId = id)),
        state = state,
        alert = AlertSettings(preAlertMinutes = preAlert),
    )

    private fun headsUp(vararg inputs: MedicineInput, now: Long, window: Int = group) =
        ScheduleLogic.nextHeadsUp(inputs.toList(), now, NY, window)

    private fun shown(vararg inputs: MedicineInput, now: Long) = ScheduleLogic.headsUpShown(inputs.toList(), now, NY, group)

    private fun shownFor(dueAt: Long) = MedicineAlertState(preAlertShownFor = dueAt)

    @Test
    fun eachMedicineUsesItsOwnMinutes() {
        val a = daily(1, 8, preAlert = 2)
        val b = daily(2, 8, preAlert = 4)
        // Outside each other's group window: separate banners, B's first.
        assertEquals(HeadsUpPlan(at(3, 10, 7, 56), listOf(DueDose(2, at(3, 10, 8)))), headsUp(a, b, now = at(3, 10, 7), window = 1))
        val bShown = daily(2, 8, preAlert = 4, state = shownFor(at(3, 10, 8)))
        assertEquals(HeadsUpPlan(at(3, 10, 7, 58), listOf(DueDose(1, at(3, 10, 8)))), headsUp(a, bShown, now = at(3, 10, 7, 56), window = 1))
    }

    @Test
    fun bannersFallingWithinTheGroupWindowShowTogether() {
        val a = daily(1, 8, preAlert = 2)
        val b = daily(2, 8, 5, preAlert = 4)
        // B at 08:01, A at 07:58: one banner at 07:58 for both.
        val plan = headsUp(a, b, now = at(3, 10, 7))!!
        assertEquals(at(3, 10, 7, 58), plan.showAt)
        assertEquals(listOf(DueDose(1, at(3, 10, 8)), DueDose(2, at(3, 10, 8, 5))), plan.doses)
    }

    @Test
    fun overrideOfZeroTurnsItOffForThatMedicineOnly() {
        val global = GlobalSettings(preAlertMinutes = 10)
        val off = medicine(1).copy(preAlertMinutes = 0)
        val a = input(off, ScheduleRule.timesOfDay(1, listOf(t(8))), alert = resolveAlertSettings(global, off))
        val b = input(medicine(2), ScheduleRule.timesOfDay(2, listOf(t(9))), alert = resolveAlertSettings(global, medicine(2)))
        assertEquals(listOf(DueDose(2, at(3, 10, 9))), headsUp(a, b, now = at(3, 10, 7))!!.doses)
        assertNull(headsUp(a, now = at(3, 10, 7)))
    }

    @Test
    fun overrideCanTurnItOnWhenTheGlobalIsOff() {
        val global = GlobalSettings(preAlertMinutes = 0)
        val on = medicine(1).copy(preAlertMinutes = 15)
        val a = input(on, ScheduleRule.timesOfDay(1, listOf(t(8))), alert = resolveAlertSettings(global, on))
        assertEquals(at(3, 10, 7, 45), headsUp(a, now = at(3, 10, 7))!!.showAt)
    }

    @Test
    fun noBannerForADoseThatAlreadyRangEarlyWithItsGroup() {
        val rang = daily(1, 8, 3, state = MedicineAlertState(lastAlertAt = at(3, 10, 8)))
        assertNull(headsUp(rang, now = at(3, 10, 8, 1)))
    }

    @Test
    fun noBannerForADoseSnoozedBeforeItWasDue() {
        val snoozed = daily(1, 8, 3, state = MedicineAlertState(snoozedDueAt = at(3, 10, 8, 3), snoozedUntil = at(3, 10, 8, 15)))
        assertNull(headsUp(snoozed, now = at(3, 10, 8, 1)))
    }

    @Test
    fun shownBannerAppliesUntilTheDoseIsDue() {
        val a = daily(1, 8, state = shownFor(at(3, 10, 8)))
        assertEquals(listOf(DueDose(1, at(3, 10, 8))), shown(a, now = at(3, 10, 7, 55)))
        assertEquals(emptyList<DueDose>(), shown(a, now = at(3, 10, 8)))
    }

    @Test
    fun shownBannerNoLongerAppliesOnceTheDoseIsLogged() {
        val a = daily(1, 8, state = shownFor(at(3, 10, 8)))
        val logged = a.copy(events = a.events + taken(at(3, 10, 8), at(3, 10, 7, 55)))
        assertEquals(emptyList<DueDose>(), shown(logged, now = at(3, 10, 7, 56)))
    }

    @Test
    fun shownBannerNoLongerAppliesWhenStoppedOrSnoozedOrOff() {
        val due = at(3, 10, 8)
        val now = at(3, 10, 7, 55)
        assertEquals(emptyList<DueDose>(), shown(daily(1, 8, state = MedicineAlertState(preAlertShownFor = due, stoppedAt = now)), now = now))
        val snoozed = MedicineAlertState(preAlertShownFor = due, snoozedDueAt = due, snoozedUntil = at(3, 10, 8, 10))
        assertEquals(emptyList<DueDose>(), shown(daily(1, 8, state = snoozed), now = now))
        assertEquals(emptyList<DueDose>(), shown(daily(1, 8, preAlert = 0, state = shownFor(due)), now = now))
    }

    @Test
    fun aBannerNeverShownDoesNotApply() {
        assertEquals(emptyList<DueDose>(), shown(daily(1, 8), now = at(3, 10, 7, 55)))
    }

    private fun banner(vararg ids: Long) = HeadsUpBanner(ids.map { RingingDose(it, "M$it", null, at(3, 10, 8)) })

    @Test
    fun newBannerJoinsTheVisibleOneButAHiddenOneStaysHidden() {
        val applicable = banner(1, 2, 3)
        assertEquals(banner(1, 2), HeadsUpBanner.merge(applicable, visibleIds = setOf(1), newIds = setOf(2)))
        // 1 was hidden (not visible): only the new one shows.
        assertEquals(banner(2), HeadsUpBanner.merge(applicable, visibleIds = emptySet(), newIds = setOf(2)))
    }

    @Test
    fun visibleBannerShrinksToWhatStillAppliesAndGoesAwayWhenEmpty() {
        assertEquals(banner(2), HeadsUpBanner.restrict(banner(2, 3), visibleIds = setOf(1, 2)))
        assertNull(HeadsUpBanner.restrict(banner(3), visibleIds = setOf(1, 2)))
        assertNull(HeadsUpBanner.restrict(null, visibleIds = setOf(1)))
    }
}
