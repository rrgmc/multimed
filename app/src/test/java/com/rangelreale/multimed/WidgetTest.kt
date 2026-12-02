package com.rangelreale.multimed

import android.app.AlarmManager
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.ScheduleRule
import com.rangelreale.multimed.reminder.MIN
import com.rangelreale.multimed.reminder.NY
import com.rangelreale.multimed.reminder.at
import com.rangelreale.multimed.reminder.t
import com.rangelreale.multimed.ui.formatTime
import com.rangelreale.multimed.widget.ALERT_TEXT
import com.rangelreale.multimed.widget.DoseWidget
import com.rangelreale.multimed.widget.DoseWidgetReceiver
import com.rangelreale.multimed.widget.SECONDARY_TEXT
import com.rangelreale.multimed.widget.WidgetTickReceiver
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowSettings
import java.util.TimeZone

/** The home-screen widget on Robolectric: what it shows, and its refresh through the controller. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val container = app.appContainer
    private val controller = container.controller
    private val alarms = shadowOf(app.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
    private val originalZone = TimeZone.getDefault()

    /** Noon in New York, as the other tests. */
    private val now = at(3, 10, 12)

    @Before
    fun reset() = runBlocking {
        TimeZone.setDefault(TimeZone.getTimeZone(NY))
        container.clock = { now }
        container.zone = { NY }
        container.settings.clear()
        ShadowSettings.setCanDrawOverlays(false)
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun clear() = runBlocking {
        container.settings.clear()
        TimeZone.setDefault(originalZone)
    }

    /** A medicine active since an hour ago, due daily at [hour]:[minute]. */
    private fun medicine(name: String, hour: Int, minute: Int = 0): Long = runBlocking {
        val id = container.medicineDao.insert(Medicine(name = name, doseText = "1 pill", activeSince = now - 60 * MIN))
        container.scheduleRuleDao.replaceForMedicine(id, listOf(ScheduleRule.timesOfDay(id, listOf(t(hour, minute)))))
        id
    }

    private fun render(width: Int = 250, height: Int = 180): View = runBlocking {
        DoseWidget().compose(app, size = DpSize(width.dp, height.dp)).apply(app, FrameLayout(app))
    }

    private fun View.all(): List<View> =
        listOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } } ?: emptyList())

    private fun View.texts() = all().filterIsInstance<TextView>().map { it.text.toString() }.filter { it.isNotEmpty() }

    private fun View.color(text: String): Int =
        all().filterIsInstance<TextView>().first { it.text.toString() == text }.currentTextColor

    private fun time(hour: Int, minute: Int = 0) = formatTime(app, at(3, 10, hour, minute))

    @Test
    fun listsTheNextDosesOverdueFirstWithTheFirstOnesCountdown() {
        medicine("Later", 14)
        medicine("Soon", 12, 10)
        medicine("Late", 11, 50)
        val view = render()
        val texts = view.texts()
        assertEquals(listOf("Late", "10m late", time(11, 50), "Soon", time(12, 10), "Later", time(14)), texts.take(7))
        assertEquals(ALERT_TEXT.toArgb(), view.color("10m late"))
        assertEquals(ALERT_TEXT.toArgb(), view.color(time(11, 50)))
        assertEquals(SECONDARY_TEXT.toArgb(), view.color(time(14)))
    }

    @Test
    fun countdownTurnsRedNearTheDose() {
        medicine("Soon", 12, 30)
        val far = render()
        assertTrue(far.texts().contains("in 30m"))
        assertEquals(SECONDARY_TEXT.toArgb(), far.color("in 30m"))
        container.clock = { now + 20 * MIN }
        val near = render()
        // Heads-up 10 min by default: red from 15 minutes before.
        assertEquals(ALERT_TEXT.toArgb(), near.color("in 10m"))
    }

    @Test
    fun compactShowsOnlyTheFirstDose() {
        medicine("Later", 14)
        medicine("Soon", 12, 10)
        val texts = render(width = 110, height = 40).texts()
        // Narrow: the due time after the countdown; wide: beside the dose.
        assertEquals(listOf("Soon", "in 10m", " · ", time(12, 10)), texts)
        assertEquals(listOf("Soon", "in 10m", time(12, 10)), render(width = 250, height = 40).texts())
    }

    @Test
    fun asManyDosesAsFit() {
        val names = listOf("A", "B", "C", "D", "E", "F", "G")
        names.forEachIndexed { i, name -> medicine(name, 13 + i) }
        // 2x2: three doses; 4x3: six.
        assertEquals(names.take(3), render(width = 110, height = 110).texts().filter { it in names })
        assertEquals(names.take(6), render(width = 250, height = 180).texts().filter { it in names })
    }

    @Test
    fun snoozedDoseShowsItsSnoozeTime() = runBlocking {
        val id = medicine("Late", 11, 50)
        medicine("Later", 14)
        controller.snooze(id, 15)
        val texts = render().texts()
        assertTrue(texts.toString(), texts.contains("Snoozed until ${time(12, 15)}"))
    }

    @Test
    fun takingADoseMovesTheWidgetOn() = runBlocking {
        val id = medicine("Late", 11, 50)
        medicine("Later", 14)
        assertEquals("Late", render().texts().first())
        controller.takeDose(id, now)
        assertEquals(listOf("Later", "in 2h"), render().texts().take(2))
    }

    @Test
    fun stoppedMedicinesAreNotListed() = runBlocking {
        val id = medicine("Stopped", 12, 30)
        medicine("Later", 14)
        controller.stopForToday(id)
        assertTrue(render().texts().none { it == "Stopped" })
    }

    @Test
    fun emptyStates() {
        assertEquals(listOf("Add a medicine"), render().texts())
        runBlocking { controller.setActive(medicine("Paused", 9), false) }
        assertEquals(listOf("No doses scheduled"), render().texts())
    }

    @Suppress("DEPRECATION") // ScheduledAlarm.operation: no non-deprecated accessor in this Robolectric
    private fun tickAlarm(): ShadowAlarmManager.ScheduledAlarm? = alarms.scheduledAlarms
        .singleOrNull { shadowOf(it.operation).savedIntent.component?.className == WidgetTickReceiver::class.java.name }

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < deadline) Thread.sleep(20)
    }

    @Test
    fun controllerChangesRefreshThePlacedWidgetOnANonWakeupMinuteTicker() = runBlocking {
        val id = medicine("Soon", 12, 10)
        // No widget placed: no ticker.
        controller.refresh()
        assertNull(tickAlarm())

        shadowOf(AppWidgetManager.getInstance(app)).bindAppWidgetId(1, ComponentName(app, DoseWidgetReceiver::class.java))
        controller.snooze(id, 5)
        waitFor { tickAlarm() != null }
        val tick = tickAlarm()!!
        assertEquals(AlarmManager.RTC, tick.type)
        assertEquals(now + MIN, tick.triggerAtMs)
        assertNull(tick.alarmClockInfo)

        // The last widget removed: the ticker stops.
        DoseWidgetReceiver().onDisabled(app)
        assertNull(tickAlarm())
    }

    @Test
    fun widgetIsRegistered() {
        val receivers = app.packageManager.queryBroadcastReceivers(Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(app.packageName), 0)
        assertTrue(receivers.any { it.activityInfo.name == DoseWidgetReceiver::class.java.name })
    }
}
