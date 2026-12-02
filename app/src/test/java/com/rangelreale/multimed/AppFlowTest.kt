package com.rangelreale.multimed

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.data.DoseEvent
import com.rangelreale.multimed.data.DoseStatus
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.reminder.AlarmReceiver
import com.rangelreale.multimed.reminder.AlarmService
import com.rangelreale.multimed.reminder.HeadsUpReceiver
import com.rangelreale.multimed.reminder.NextDose
import com.rangelreale.multimed.reminder.Notifications
import com.rangelreale.multimed.reminder.RescheduleReceiver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import com.rangelreale.multimed.ui.formatTime
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowSettings
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.TimeZone
import java.time.temporal.ChronoUnit

/** Device-level safety net: the real app wiring (alarm, service, notification, receivers) on Robolectric. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppFlowTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val container = app.appContainer
    private val controller = container.controller
    private val alarms = shadowOf(app.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
    private val notificationManager = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val minute = 60_000L

    private val originalZone = TimeZone.getDefault()

    @Before
    fun reset() = runBlocking {
        // The tests place doses up to 90 minutes around now on a daily schedule: run them in a
        // zone where it is about noon, so no dose crosses midnight whenever they run.
        TimeZone.setDefault(TimeZone.getTimeZone(zoneWhereItIsNoon()))
        container.settings.clear()
        ShadowSettings.setCanDrawOverlays(false)
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun clear() = runBlocking {
        container.settings.clear()
        TimeZone.setDefault(originalZone)
    }

    /** A fixed-offset zone (whole quarter hours) whose local time is now within 15 minutes of 12:00. */
    private fun zoneWhereItIsNoon(): ZoneOffset {
        val utc = LocalTime.now(ZoneOffset.UTC)
        var minutes = 12 * 60 - (utc.hour * 60 + utc.minute)
        if (minutes > 12 * 60) minutes -= 24 * 60
        if (minutes < -12 * 60) minutes += 24 * 60
        return ZoneOffset.ofTotalSeconds(minutes / 15 * 15 * 60)
    }

    /** A daily time [minutes] from now (whole minute) and the epoch millis of that occurrence. */
    private fun inMinutes(minutes: Long): Pair<java.time.LocalTime, Long> {
        val at = ZonedDateTime.now().plusMinutes(minutes).truncatedTo(ChronoUnit.MINUTES)
        return at.toLocalTime() to at.toInstant().toEpochMilli()
    }

    /** A medicine active since an hour ago, due daily [minutes] from now (negative: overdue). */
    private fun medicine(name: String, minutes: Long, overrides: (Medicine) -> Medicine = { it }): Long = runBlocking {
        val medicine = Medicine(name = name, doseText = "1 pill", activeSince = System.currentTimeMillis() - 60 * minute)
        val id = container.medicineDao.insert(overrides(medicine))
        container.scheduleRuleDao.replaceForMedicine(id, listOf(ScheduleRule.timesOfDay(id, listOf(inMinutes(minutes).first))))
        id
    }

    @Suppress("DEPRECATION") // ScheduledAlarm.operation: no non-deprecated accessor in this Robolectric
    private fun nextAlarmAt(): Long? = alarms.scheduledAlarms
        .filter { shadowOf(it.operation).savedIntent.component?.className == AlarmReceiver::class.java.name }
        .minOfOrNull { it.triggerAtMs }

    @Suppress("DEPRECATION") // ScheduledAlarm.operation: no non-deprecated accessor in this Robolectric
    private fun headsUpAlarm(): ShadowAlarmManager.ScheduledAlarm? = alarms.scheduledAlarms
        .singleOrNull { shadowOf(it.operation).savedIntent.component?.className == HeadsUpReceiver::class.java.name }

    private fun banner(): Notification? = notificationManager.allNotifications.singleOrNull { it.channelId == Notifications.CHANNEL_HEADS_UP }

    /**
     * Sends [intent] to its manifest receiver and waits until [done], at most [timeoutMs] (the
     * receivers work off the main thread).
     */
    private fun deliver(intent: Intent, timeoutMs: Long = 5_000, done: () -> Boolean) {
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!done() && System.currentTimeMillis() < deadline) Thread.sleep(20)
    }

    private fun startedAlarmService(): Intent? {
        while (true) {
            val intent = shadowOf(app).nextStartedService ?: return null
            if (intent.component?.className == AlarmService::class.java.name && intent.action == null) return intent
        }
    }

    private fun stoppedAlarmService(): Boolean {
        while (true) {
            val intent = shadowOf(app).nextStoppedService ?: return false
            if (intent.component?.className == AlarmService::class.java.name) return true
        }
    }

    /** Fires the alarm and runs the started service; returns its foreground notification. */
    private fun fire(): Notification {
        runBlocking { controller.onAlarmFired() }
        val started = startedAlarmService()
        assertNotNull("alarm service started", started)
        val service = Robolectric.buildService(AlarmService::class.java, started).create().startCommand(0, 1).get()
        return shadowOf(service).lastForegroundNotification
    }

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    @Test
    fun alarmIsScheduledForTheEarliestDoseOverSeveralMedicines() = runBlocking {
        medicine("Later", 60)
        medicine("Sooner", 30)
        medicine("Latest", 90)
        controller.reschedule()
        assertEquals(inMinutes(30).second, nextAlarmAt())
    }

    @Test
    fun nothingDueMeansNoAlarm() = runBlocking {
        controller.reschedule()
        assertNull(nextAlarmAt())
        val id = medicine("A", 30)
        controller.reschedule()
        assertNotNull(nextAlarmAt())
        controller.setActive(id, false)
        assertNull(nextAlarmAt())
    }

    @Test
    fun alarmFiredStartsTheServiceWithTheAlarmNotification() {
        val id = medicine("Aspirin", -10)
        val notification = fire()
        assertEquals("Time for Aspirin", notification.title())
        assertEquals(Notifications.CHANNEL_ALARM, notification.channelId)
        assertNotNull(notification.fullScreenIntent)
        assertEquals(3, notification.actions.size)
        // Take opens the take flow for that medicine.
        val take = shadowOf(notification.actions[0].actionIntent)
        assertTrue(take.isActivity)
        assertEquals(MainActivity::class.java.name, take.savedIntent.component?.className)
        assertEquals(id, take.savedIntent.getLongExtra("take_medicine_id", 0))
        // Snooze actions go to the receiver.
        assertTrue(shadowOf(notification.actions[1].actionIntent).isBroadcast)
        // Repeats after repeatMinutes (5) while ignored.
        val repeat = nextAlarmAt()!! - System.currentTimeMillis()
        assertTrue("$repeat", repeat in 4 * minute..5 * minute)
    }

    @Test
    fun groupedMedicinesRingOnceTogether() {
        medicine("A", -10)
        medicine("B", -8)
        medicine("C", 60)
        val notification = fire()
        assertEquals("Time for 2 medicines", notification.title())
        // One service start for the whole group.
        assertNull(startedAlarmService())
        // Take on a group opens the alarm screen.
        val take = shadowOf(notification.actions[0].actionIntent)
        assertEquals(AlarmActivity::class.java.name, take.savedIntent.component?.className)
    }

    @Test
    fun takingOneOfTheGroupLeavesTheOtherRinging() = runBlocking {
        val a = medicine("A", -10)
        val b = medicine("B", -8)
        fire()
        controller.takeDose(a, System.currentTimeMillis())
        assertTrue(!stoppedAlarmService())
        controller.takeDose(b, System.currentTimeMillis())
        assertTrue(stoppedAlarmService())
        assertEquals(DoseStatus.TAKEN, container.doseEventDao.forMedicine(b).single().status)
    }

    @Test
    fun takeAllStopsRingingAndReschedules() = runBlocking {
        val a = medicine("A", -10)
        medicine("B", -8)
        fire()
        controller.takeAll()
        assertTrue(stoppedAlarmService())
        assertEquals(DoseStatus.TAKEN, container.doseEventDao.forMedicine(a).single().status)
        // Next: tomorrow's doses.
        assertEquals(inMinutes(-10).second + 24 * 60 * minute, nextAlarmAt())
    }

    @Test
    fun snoozeAllStopsRingingAndRingsAgainLater() = runBlocking {
        medicine("A", -10)
        medicine("B", -8)
        fire()
        controller.snoozeAll(15)
        assertTrue(stoppedAlarmService())
        val next = nextAlarmAt()!! - System.currentTimeMillis()
        assertTrue("$next", next in 14 * minute..15 * minute)
    }

    @Test
    fun repeatWhileIgnoredRingsAgain() = runBlocking {
        medicine("A", -10)
        fire()
        val repeatAt = nextAlarmAt()!!
        assertTrue(repeatAt > System.currentTimeMillis())
        // The repeat fires early here (stale): nothing rings; at its time it would.
        controller.onAlarmFired()
        assertNull(startedAlarmService())
        assertEquals(repeatAt, nextAlarmAt())
    }

    @Test
    fun silenceStopsTheSoundButKeepsTheDoseDue() {
        medicine("A", -10)
        runBlocking { controller.onAlarmFired() }
        val service = Robolectric.buildService(AlarmService::class.java, startedAlarmService()).create().startCommand(0, 1).get()
        val repeatAt = nextAlarmAt()
        service.onStartCommand(AlarmService.silenceIntent(app), 0, 2)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertEquals(repeatAt, nextAlarmAt())
    }

    @Test
    fun rescheduleReceiversRestoreTheAlarm() {
        medicine("A", 30)
        val expected = inMinutes(30).second
        for (action in listOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )) {
            runBlocking { controller.refresh() }
            container.scheduler.cancel()
            assertNull(nextAlarmAt())
            app.sendBroadcast(Intent(action).setClass(app, RescheduleReceiver::class.java))
            shadowOf(Looper.getMainLooper()).idle()
            val deadline = System.currentTimeMillis() + 5_000
            while (nextAlarmAt() == null && System.currentTimeMillis() < deadline) Thread.sleep(20)
            assertEquals(action, expected, nextAlarmAt())
        }
        // Registered in the manifest for every one of them.
        val registered = app.packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_BOOT_COMPLETED), 0)
        assertTrue(registered.any { it.activityInfo.name == RescheduleReceiver::class.java.name })
    }

    @Test
    fun overlayOpensTheAlarmScreenWithoutTheFullScreenPermission() {
        ShadowSettings.setCanDrawOverlays(true)
        medicine("A", -10)
        fire()
        val launched = shadowOf(app).nextStartedActivity
        if (container.notifications.canUseFullScreenIntent()) {
            assertNull(launched)
        } else {
            assertEquals(AlarmActivity::class.java.name, launched?.component?.className)
        }
    }

    @Test
    fun warnsWhenTheAlarmScreenCannotShow() {
        val notifications = container.notifications
        ShadowSettings.setCanDrawOverlays(false)
        notifications.updateSetupWarnings(canScheduleExact = true)
        val warned = notificationManager.allNotifications.any { it.channelId == Notifications.CHANNEL_SETUP }
        assertEquals(!notifications.canUseFullScreenIntent(), warned)
        ShadowSettings.setCanDrawOverlays(true)
        notifications.updateSetupWarnings(canScheduleExact = false)
        val exact = notificationManager.allNotifications.filter { it.channelId == Notifications.CHANNEL_SETUP }
        assertEquals(1, exact.size)
        notifications.updateSetupWarnings(canScheduleExact = true)
        assertTrue(notificationManager.allNotifications.none { it.channelId == Notifications.CHANNEL_SETUP })
    }

    @Test
    fun alarmChannelsExist() {
        val manager = app.getSystemService(NotificationManager::class.java)
        val alarm = manager.getNotificationChannel(Notifications.CHANNEL_ALARM)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, alarm.importance)
        assertNull(alarm.sound)
        assertNotNull(manager.getNotificationChannel(Notifications.CHANNEL_FALLBACK).sound)
    }

    /** An AfterDose medicine whose last dose (4h10 ago) planned the next one 10 minutes ago. */
    private fun overdueAfterDose(name: String): Long = runBlocking {
        val now = System.currentTimeMillis()
        val id = container.medicineDao.insert(Medicine(name = name, doseText = "1 pill", activeSince = now - 300 * minute))
        container.scheduleRuleDao.replaceForMedicine(id, listOf(ScheduleRule.afterDose(id, 240)))
        container.doseEventDao.insert(
            DoseEvent(medicineId = id, status = DoseStatus.TAKEN, takenAt = now - 250 * minute, nextDueAt = inMinutes(-10).second, intervalMinutes = 240),
        )
        id
    }

    private fun startedSilence(): Boolean {
        while (true) {
            val intent = shadowOf(app).nextStartedService ?: return false
            if (intent.component?.className == AlarmService::class.java.name && intent.action != null) return true
        }
    }

    @Test
    fun alarmScreenTakeForAfterDoseSilencesAndOpensThePickerKeepingTheDoseDue() {
        val id = overdueAfterDose("Pain relief")
        fire()
        val repeatAt = nextAlarmAt()
        ActivityScenario.launch<AlarmActivity>(AlarmActivity.intent(app)).use { scenario ->
            scenario.onActivity { activity ->
                activity.openTakeFlow(id)
                // Opens Home's take sheet for this medicine and closes the alarm screen.
                val opened = shadowOf(activity).nextStartedActivity
                assertEquals(MainActivity::class.java.name, opened.component?.className)
                assertEquals(id, opened.getLongExtra("take_medicine_id", 0))
                assertTrue(activity.isFinishing)
            }
        }
        assertTrue("silenced", startedSilence())
        // Nothing logged: the dose stays due and the alarm repeats.
        runBlocking {
            assertEquals(1, container.doseEventDao.forMedicine(id).size)
            controller.refresh()
        }
        assertEquals(repeatAt, nextAlarmAt())

        // Logged through the picker: the alarm stops and moves to the chosen next dose.
        runBlocking { controller.takeDose(id, System.currentTimeMillis(), NextDose.After(120)) }
        assertTrue(stoppedAlarmService())
        val next = nextAlarmAt()!! - System.currentTimeMillis()
        assertTrue("$next", next in 119 * minute..120 * minute)
        assertEquals(listOf(120), runBlocking { container.settings.recentIntervals.first()[id] })
    }

    @Test
    fun stopForTodayStopsARingingAlarm() = runBlocking {
        val a = medicine("A", -10)
        fire()
        controller.stopForToday(a)
        assertTrue(stoppedAlarmService())
        // Today's doses are over for it: the next alarm is tomorrow's.
        assertEquals(inMinutes(-10).second + 24 * 60 * minute, nextAlarmAt())
    }

    @Test
    fun headsUpAlarmShowsASilentCountdownBannerWithTakeAndHide() {
        val id = medicine("Aspirin", 30) { it.copy(preAlertMinutes = 20) }
        val dueAt = inMinutes(30).second
        runBlocking { controller.reschedule() }
        // An exact wakeup alarm, not an alarm clock: the status bar keeps showing the dose alarm.
        val alarm = headsUpAlarm()
        assertNotNull(alarm)
        assertEquals(dueAt - 20 * minute, alarm!!.triggerAtMs)
        assertNull(alarm.alarmClockInfo)
        assertTrue(alarm.isAllowWhileIdle)
        assertEquals(dueAt, nextAlarmAt())
        assertNull(banner())

        // The global setting changes: the medicine's override wins.
        runBlocking { controller.updateSettings { it.setPreAlertMinutes(40) } }
        assertEquals(dueAt - 20 * minute, headsUpAlarm()!!.triggerAtMs)
        // Delivered before its time (stale): nothing shows.
        @Suppress("DEPRECATION")
        val fired = Intent(shadowOf(alarm.operation).savedIntent)
        deliver(fired, timeoutMs = 500) { false }
        assertNull(banner())

        // A longer override saved through the editor's path: its time passed, so it fires now.
        runBlocking {
            controller.saveMedicine(container.medicineDao.get(id)!!.copy(preAlertMinutes = 45), container.scheduleRuleDao.forMedicine(id))
        }
        assertTrue(headsUpAlarm()!!.triggerAtMs <= System.currentTimeMillis())
        deliver(fired) { banner() != null }

        val notification = banner()
        assertNotNull("banner posted", notification)
        notification!!
        assertEquals("Aspirin at ${formatTime(app, dueAt)}", notification.title())
        assertEquals(dueAt, notification.`when`)
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertEquals(2, notification.actions.size)
        val take = shadowOf(notification.actions[0].actionIntent)
        assertTrue(take.isActivity)
        assertEquals(id, take.savedIntent.getLongExtra("take_medicine_id", 0))
        // Opening the take sheet from the banner leaves a ringing alarm alone.
        assertTrue(!take.savedIntent.getBooleanExtra("silence_alarm", true))
        val channel = app.getSystemService(NotificationManager::class.java).getNotificationChannel(Notifications.CHANNEL_HEADS_UP)
        assertNull(channel.sound)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)

        // Shown once per due time: no other heads-up until the dose is answered.
        assertNull(headsUpAlarm())

        // Hide removes it, and it does not come back for this dose.
        val hide = shadowOf(notification.actions[1].actionIntent)
        assertTrue(hide.isBroadcast)
        deliver(hide.savedIntent) { banner() == null }
        assertNull(banner())
        runBlocking {
            controller.onHeadsUp()
            controller.reschedule()
        }
        assertNull(banner())
    }

    @Test
    fun headsUpBannerGoesAwayWhenTheDoseIsLogged() = runBlocking {
        val id = medicine("Aspirin", 5)
        controller.onHeadsUp()
        assertNotNull(banner())
        controller.takeDose(id, System.currentTimeMillis())
        assertNull(banner())
    }

    @Test
    fun perMedicineSoundAndKeepRingingReachTheAlarmService() {
        val sound = "content://media/internal/audio/media/42"
        medicine("Quiet", -10) { it.copy(alarmSound = sound, keepRinging = false, vibrate = false, raiseVolume = false, repeatMinutes = 3) }
        runBlocking { controller.onAlarmFired() }
        val started = startedAlarmService()
        assertNotNull(started)
        val alert = AlarmService.decode(started!!)!!.alert
        assertEquals(sound, alert.alarmSound)
        assertTrue(!alert.keepRinging)
        assertTrue(!alert.vibrate)
        assertTrue(!alert.raiseVolume)
        assertEquals(3, alert.repeatMinutes)
        // The repeat follows the medicine's own repeat minutes.
        val repeat = nextAlarmAt()!! - System.currentTimeMillis()
        assertTrue("$repeat", repeat in 2 * minute..3 * minute)
    }

    @Test
    fun activitiesLaunch() {
        ActivityScenario.launch<MainActivity>(MainActivity.takeIntent(app, 1)).use { }
        medicine("A", -10)
        runBlocking { controller.onAlarmFired() }
        ActivityScenario.launch<AlarmActivity>(Intent(app, AlarmActivity::class.java)).use { }
    }
}
