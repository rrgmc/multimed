package com.rangelreale.multimed

import android.app.AlarmManager
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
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
import com.rangelreale.multimed.widget.DoseWidgetReceiver
import com.rangelreale.multimed.widget.MedicineWidget
import com.rangelreale.multimed.widget.MedicineWidgetReceiver
import com.rangelreale.multimed.widget.WidgetTickReceiver
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.util.TimeZone

/** The widget of one medicine on Robolectric: what each size shows for each kind of schedule. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MedicineWidgetTest {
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
    }

    @After
    fun clear() = runBlocking {
        container.settings.clear()
        TimeZone.setDefault(originalZone)
    }

    /** A medicine whose next dose is chosen when taken, 4 hours by default. */
    private fun afterDose(name: String = "Ibuprofen", totalDoses: Int? = null): Long = runBlocking {
        val id = container.medicineDao.insert(Medicine(name = name, doseText = "1 pill", activeSince = now - 60 * MIN, totalDoses = totalDoses))
        container.scheduleRuleDao.replaceForMedicine(id, listOf(ScheduleRule.afterDose(id, 240)))
        id
    }

    private fun daily(name: String, hour: Int): Long = runBlocking {
        val id = container.medicineDao.insert(Medicine(name = name, activeSince = now - 3 * 60 * MIN))
        container.scheduleRuleDao.replaceForMedicine(id, listOf(ScheduleRule.timesOfDay(id, listOf(t(hour)))))
        id
    }

    private fun render(medicineId: Long?, width: Int = 250, height: Int = 180): View = runBlocking {
        MedicineWidget().compose(app, size = DpSize(width.dp, height.dp), state = medicineId?.let { MedicineWidget.stateFor(it) })
            .apply(app, FrameLayout(app))
    }

    private fun View.all(): List<View> =
        listOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } } ?: emptyList())

    private fun View.texts() = all().filterIsInstance<TextView>().map { it.text.toString() }.filter { it.isNotEmpty() }

    private fun time(hour: Int, minute: Int = 0) = formatTime(app, at(3, 10, hour, minute))

    @Test
    fun afterDoseNotStartedOffersStart() {
        val id = afterDose()
        assertEquals(
            listOf("Ibuprofen", "1 pill", "Not started", "Tap to log the first dose", "No dose taken yet", "Start"),
            render(id).texts(),
        )
        assertEquals(listOf("Ibuprofen", "Start"), render(id, width = 60, height = 40).texts())
    }

    @Test
    fun startedAfterDoseShowsTimeLeftAndTheLastDose() = runBlocking {
        val id = afterDose(totalDoses = 10)
        controller.takeDose(id, now - 60 * MIN)
        val large = render(id).texts()
        assertEquals(
            listOf("Ibuprofen", "1 pill", "in 3h", "Next ${time(15)}", "Last ${time(11)} · 1h ago", "1 of 10 doses", "Take now"),
            large,
        )
        // 2x2: no course nor button; 2x1: one row; one cell: the countdown alone.
        assertEquals(listOf("Ibuprofen", "1 pill", "in 3h", "Next ${time(15)}", "Last ${time(11)} · 1h ago"), render(id, 110, 110).texts())
        assertEquals(listOf("Ibuprofen", "in 3h", " · ", time(15)), render(id, 110, 40).texts())
        assertEquals(listOf("Ibuprofen", "3h"), render(id, 60, 40).texts())
    }

    @Test
    fun overlappingDosesAreAllListed() = runBlocking {
        val id = afterDose()
        controller.takeDose(id, now - 60 * MIN)
        controller.takeDose(id, now)
        // Large: a line per dose, with the next time among them. 2x2: when each one ends.
        assertEquals(
            listOf("Ibuprofen", "1 pill", "in 4h", "Taken ${time(11)} · ends ${time(15)}", "Taken ${time(12)} · ends ${time(16)}", "Take now"),
            render(id).texts(),
        )
        assertEquals(
            listOf("Ibuprofen", "1 pill", "in 4h", "Next ${time(16)}", "Active until ${time(15)}, ${time(16)}"),
            render(id, 110, 110).texts(),
        )
        assertEquals(listOf("Ibuprofen", "in 4h", " · ", time(16)), render(id, 110, 40).texts())
        // Narrow and tall: the short form, so the end is not cut off.
        assertEquals(
            listOf("Ibuprofen", "1 pill", "in 4h", "${time(11)} → ${time(15)}", "${time(12)} → ${time(16)}", "Take now"),
            render(id, 110, 180).texts(),
        )
        // More doses than lines: one line for all of them.
        repeat(2) { controller.takeDose(id, now) }
        val ends = listOf(15, 16, 16, 16).joinToString(", ") { time(it) }
        assertTrue(render(id).texts().contains("Active until $ends"))
    }

    @Test
    fun stoppedAfterDoseShowsWhenTheEffectEnds() = runBlocking {
        val id = afterDose()
        controller.takeDose(id, now - 60 * MIN)
        controller.stopForToday(id)
        val texts = render(id, 110, 110).texts()
        assertTrue(texts.toString(), texts.contains("Effect ends at ${time(15)}"))
        assertTrue(texts.toString(), texts.contains("Stopped for today"))
    }

    @Test
    fun overdueFixedDoseIsLate() {
        val id = daily("Vitamin D", 11)
        val texts = render(id).texts()
        assertEquals(listOf("Vitamin D", "1h late", "Due ${time(11)}", "No dose taken yet", "Take"), texts)
    }

    @Test
    fun deletedMedicineAsksForAnother() = runBlocking {
        val id = afterDose()
        controller.deleteMedicine(id)
        assertEquals(listOf("Medicine deleted", "Tap to choose a medicine"), render(id).texts())
        assertEquals(listOf("Tap to choose a medicine"), render(null).texts())
    }

    @Suppress("DEPRECATION") // ScheduledAlarm.operation: no non-deprecated accessor in this Robolectric
    private fun tickAlarm(): ShadowAlarmManager.ScheduledAlarm? = alarms.scheduledAlarms
        .singleOrNull { shadowOf(it.operation).savedIntent.component?.className == WidgetTickReceiver::class.java.name }

    private fun waitFor(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < deadline) Thread.sleep(20)
    }

    @Test
    fun removingTheMedicineWidgetsKeepsTheListWidgetsTicker() = runBlocking {
        daily("Vitamin D", 14)
        val manager = shadowOf(AppWidgetManager.getInstance(app))
        manager.bindAppWidgetId(1, ComponentName(app, DoseWidgetReceiver::class.java))
        manager.bindAppWidgetId(7, ComponentName(app, MedicineWidgetReceiver::class.java))
        controller.refresh()
        waitFor { tickAlarm() != null }
        assertEquals(now + MIN, tickAlarm()!!.triggerAtMs)

        MedicineWidgetReceiver().onDisabled(app)
        Thread.sleep(200)
        assertEquals(now + MIN, tickAlarm()?.triggerAtMs)
    }
}
