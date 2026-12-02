package com.rangelreale.multimed.reminder

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.AppDatabase
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.ScheduleRule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The controller's heads-up banner and per-medicine overrides, on a fixed clock. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HeadsUpControllerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val settings = context.appContainer.settings
    private var now = at(3, 10, 0)
    private val alerts = FakeAlerts()
    private val controller = ReminderController(
        db.medicineDao(),
        db.scheduleRuleDao(),
        db.doseEventDao(),
        db.backupDao(),
        settings,
        alerts,
        clock = { now },
        zone = { NY },
    )

    @Before
    fun clearSettings() = runBlocking { settings.clear() }

    @After
    fun close() = runBlocking {
        settings.clear()
        db.close()
    }

    /** A medicine due daily at [hour]:[minute], added at 00:00 on March 10. */
    private suspend fun daily(name: String, hour: Int, minute: Int = 0, medicine: Medicine = Medicine(name = name, activeSince = 0)): Long {
        now = at(3, 10, 0)
        return controller.saveMedicine(medicine.copy(name = name), listOf(ScheduleRule.timesOfDay(0, listOf(t(hour, minute)))))
    }

    private fun bannerIds() = alerts.banner?.doses?.map { it.medicineId }

    private suspend fun shownFor(id: Long) = settings.currentAlertStates()[id]?.preAlertShownFor

    @Test
    fun headsUpShowsOncePerDueTime() = runBlocking {
        val a = daily("A", 8)
        assertEquals(at(3, 10, 7, 50), alerts.headsUp!!.showAt)
        now = at(3, 10, 7, 50)
        controller.onHeadsUp()
        assertEquals(listOf(a), bannerIds())
        assertEquals("A", alerts.banner!!.doses.single().name)
        assertEquals(at(3, 10, 8), alerts.banner!!.dueAt)
        assertEquals(at(3, 10, 8), shownFor(a))
        assertEquals(1, alerts.bannerPosts)
        // No other heads-up until this dose is answered; firing again now posts nothing.
        assertNull(alerts.headsUp)
        controller.onHeadsUp()
        assertEquals(1, alerts.bannerPosts)
    }

    @Test
    fun staleHeadsUpAlarmShowsNothing() = runBlocking {
        val a = daily("A", 8)
        now = at(3, 10, 7, 40)
        controller.onHeadsUp()
        assertNull(alerts.banner)
        assertNull(shownFor(a))
        assertEquals(at(3, 10, 7, 50), alerts.headsUp!!.showAt)
    }

    @Test
    fun hideRemovesTheBannerAndItDoesNotComeBack() = runBlocking {
        val a = daily("A", 8)
        now = at(3, 10, 7, 50)
        controller.onHeadsUp()
        controller.hideHeadsUp(listOf(DueDose(a, at(3, 10, 8))))
        assertNull(alerts.banner)
        now = at(3, 10, 7, 55)
        controller.reschedule()
        controller.onHeadsUp()
        assertNull(alerts.banner)
        assertEquals(1, alerts.bannerPosts)
    }

    @Test
    fun hideMarksTheDoseShown() = runBlocking {
        val a = daily("A", 8)
        now = at(3, 10, 7, 50)
        controller.hideHeadsUp(listOf(DueDose(a, at(3, 10, 8))))
        assertEquals(at(3, 10, 8), shownFor(a))
        assertNull(alerts.headsUp)
        // Once answered, tomorrow's dose gets its banner.
        controller.takeDose(a, at(3, 10, 8))
        assertEquals(at(3, 11, 7, 50), alerts.headsUp!!.showAt)
    }

    @Test
    fun bannerGoesAwayWhenTheDoseIsLogged() = runBlocking {
        val a = daily("A", 8)
        now = at(3, 10, 7, 50)
        controller.onHeadsUp()
        controller.takeDose(a, at(3, 10, 7, 52))
        assertNull(alerts.banner)
    }

    @Test
    fun bannerGoesAwayWhenStoppedForToday() = runBlocking {
        val a = daily("A", 8)
        now = at(3, 10, 7, 50)
        controller.onHeadsUp()
        controller.stopForToday(a)
        assertNull(alerts.banner)
    }

    @Test
    fun bannerGoesAwayWhenTheDoseBecomesDueAndTheAlarmTakesOver() = runBlocking {
        daily("A", 8)
        now = at(3, 10, 7, 50)
        controller.onHeadsUp()
        now = at(3, 10, 8)
        controller.onAlarmFired()
        assertEquals(1, alerts.rings.size)
        assertNull(alerts.banner)
    }

    @Test
    fun bannerGoesAwayWhenItsDoseRingsEarlyWithItsGroup() = runBlocking {
        val a = daily("A", 8)
        val b = daily("B", 8, 3)
        now = at(3, 10, 7, 53)
        controller.onHeadsUp()
        assertEquals(2, alerts.banner!!.doses.size)
        now = at(3, 10, 8)
        controller.onAlarmFired()
        // Both ring now (B early, with its group): no banner left.
        assertEquals(listOf(a, b), alerts.rings.single().doses.map { it.medicineId })
        assertNull(alerts.banner)
    }

    @Test
    fun groupBannerShrinksWhenOneDoseIsLogged() = runBlocking {
        val a = daily("A", 8)
        val b = daily("B", 8, 2)
        now = at(3, 10, 7, 50)
        controller.onHeadsUp()
        assertEquals(listOf(a, b), bannerIds())
        controller.takeDose(a, now)
        assertEquals(listOf(b), bannerIds())
    }

    @Test
    fun eachMedicineGetsItsBannerAtItsOwnTime() = runBlocking {
        val a = daily("A", 8, medicine = Medicine(name = "A", activeSince = 0, preAlertMinutes = 2))
        val b = daily("B", 8, medicine = Medicine(name = "B", activeSince = 0, preAlertMinutes = 4))
        controller.updateSettings { it.setGroupWindowMinutes(1) }
        assertEquals(at(3, 10, 7, 56), alerts.headsUp!!.showAt)
        now = at(3, 10, 7, 56)
        controller.onHeadsUp()
        assertEquals(listOf(b), bannerIds())
        assertEquals(at(3, 10, 7, 58), alerts.headsUp!!.showAt)
        now = at(3, 10, 7, 58)
        controller.onHeadsUp()
        // The later banner joins the one still showing.
        assertEquals(listOf(a, b), bannerIds())
        assertEquals(2, alerts.bannerPosts)
    }

    @Test
    fun laterBannerDoesNotBringBackAHiddenOne() = runBlocking {
        val a = daily("A", 8, medicine = Medicine(name = "A", activeSince = 0, preAlertMinutes = 2))
        val b = daily("B", 8, medicine = Medicine(name = "B", activeSince = 0, preAlertMinutes = 4))
        controller.updateSettings { it.setGroupWindowMinutes(1) }
        now = at(3, 10, 7, 56)
        controller.onHeadsUp()
        controller.hideHeadsUp(listOf(DueDose(b, at(3, 10, 8))))
        now = at(3, 10, 7, 58)
        controller.onHeadsUp()
        assertEquals(listOf(a), bannerIds())
    }

    @Test
    fun overrideChangeReschedulesTheHeadsUpAndTheAlarm() = runBlocking {
        val a = daily("A", 8)
        assertEquals(at(3, 10, 7, 50), alerts.headsUp!!.showAt)
        val medicine = db.medicineDao().get(a)!!
        val rules = db.scheduleRuleDao().forMedicine(a)
        controller.saveMedicine(medicine.copy(preAlertMinutes = 25), rules)
        assertEquals(at(3, 10, 7, 35), alerts.headsUp!!.showAt)
        controller.saveMedicine(medicine.copy(preAlertMinutes = 0), rules)
        assertNull(alerts.headsUp)
        // Reset to default: the global 10 minutes again.
        controller.saveMedicine(medicine.copy(preAlertMinutes = null), rules)
        assertEquals(at(3, 10, 7, 50), alerts.headsUp!!.showAt)

        // The global repeat drives the repeat alarm.
        controller.updateSettings { it.setRepeatMinutes(12) }
        now = at(3, 10, 8)
        controller.onAlarmFired()
        assertEquals(12, alerts.rings.single().alert.repeatMinutes)
        assertEquals(at(3, 10, 8, 12), alerts.alarmAt)
    }

    @Test
    fun perMedicineSoundAndKeepRingingReachTheRing() = runBlocking {
        val aId = daily("A", 8, medicine = Medicine(name = "A", activeSince = 0, alarmSound = "content://a", keepRinging = false))
        daily("B", 9, medicine = Medicine(name = "B", activeSince = 0, alarmSound = Medicine.SYSTEM_DEFAULT_SOUND))
        controller.updateSettings { it.setAlarmSound("content://global") }
        now = at(3, 10, 8)
        controller.onAlarmFired()
        val a = alerts.rings.last().alert
        assertEquals("content://a", a.alarmSound)
        assertEquals(false, a.keepRinging)
        assertEquals(true, a.vibrate)
        controller.takeDose(aId, now)
        now = at(3, 10, 9)
        controller.onAlarmFired()
        val b = alerts.rings.last().alert
        // "System default" beats the global sound; keep ringing falls back to the global (on).
        assertNull(b.alarmSound)
        assertEquals(true, b.keepRinging)
        assertEquals(true, b.vibrate)
    }

    @Test
    fun vibrateAndVolumeBoostComeFromTheGlobalSettingsForEveryMedicine() = runBlocking {
        daily("A", 8, medicine = Medicine(name = "A", activeSince = 0, alarmSound = "content://a", keepRinging = false))
        controller.updateSettings {
            it.setVibrate(false)
            it.setRaiseVolume(false)
        }
        now = at(3, 10, 8)
        controller.onAlarmFired()
        val alert = alerts.rings.last().alert
        assertEquals(false, alert.vibrate)
        assertEquals(false, alert.raiseVolume)
        assertEquals("content://a", alert.alarmSound)
    }

    @Test
    fun perMedicineEarlyWindowDecidesWhetherAnEarlyDoseCounts() = runBlocking {
        val a = daily("A", 8, medicine = Medicine(name = "A", activeSince = 0, earlyWindowMinutes = 30))
        val b = daily("B", 8)
        now = at(3, 10, 7)
        // An hour early: outside A's 30 minutes, inside the global two hours.
        assertEquals(MatchKind.EXTRA, controller.takeDose(a, now)!!.kind)
        assertEquals(MatchKind.EARLY, controller.takeDose(b, now)!!.kind)
    }
}
