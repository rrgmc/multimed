package com.rangelreale.multimed.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.glance.appwidget.updateAll
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.ui.Countdown
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Keeps the widget current: redraws it after every state change ([refreshAsync], from
 * `AndroidAlerts.refreshWidget`) and each time its countdown or times change ([schedule]).
 *
 * The minute refresh is a non-wakeup alarm: nothing runs while the screen is
 * off, and the pending refresh is delivered as soon as the device wakes up. It is cancelled when
 * no widget is placed.
 */
object WidgetTicker {
    private const val TAG = "WidgetTicker"
    private const val WINDOW_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Bumped by every [refresh]: a widget whose Glance session is still open recomputes its
     * state from it (a clock or time-zone change leaves the data as it was).
     */
    private val refreshes = MutableStateFlow(0L)

    /** Whether at least one widget (of either kind) is on a home screen. */
    fun hasWidgets(context: Context): Boolean = hasListWidgets(context) || hasMedicineWidgets(context)

    fun hasListWidgets(context: Context): Boolean = placed(context, DoseWidgetReceiver::class.java)

    fun hasMedicineWidgets(context: Context): Boolean = placed(context, MedicineWidgetReceiver::class.java)

    private fun placed(context: Context, receiver: Class<*>): Boolean =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, receiver)).isNotEmpty()

    /**
     * Redraws every widget in the background after a state change. Without a widget it only
     * makes sure no ticker is left. Never throws: a widget problem must not reach the alarm path.
     */
    fun refreshAsync(context: Context) {
        val app = context.applicationContext
        try {
            if (!hasWidgets(app)) {
                cancel(app)
                return
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not check the widgets", e)
            return
        }
        scope.launch { refresh(app) }
    }

    /** Schedules the next refresh and redraws every widget. Never throws. */
    suspend fun refresh(context: Context) {
        try {
            if (!hasWidgets(context)) {
                cancel(context)
                return
            }
            schedule(context, load(context))
            refreshes.update { it + 1 }
            DoseWidget().updateAll(context)
            MedicineWidget().updateAll(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not refresh the widget", e)
        }
    }

    /** The widgets' data now, from the stored data (read only). */
    suspend fun load(context: Context): WidgetData {
        val c = context.appContainer
        return WidgetData(
            c.medicineDao.allWithRules(),
            c.doseEventDao.all(),
            c.settings.current(),
            c.settings.currentAlertStates(),
            c.clock(),
            c.zone(),
        )
    }

    /** The widgets' data as it changes, recomputed at every whole minute and refresh. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun states(context: Context): Flow<WidgetData> {
        val c = context.appContainer
        val minutes = refreshes.flatMapLatest {
            flow {
                while (true) {
                    val now = c.clock()
                    emit(now)
                    delay(Countdown.untilNextMinute(now))
                }
            }
        }
        return combine(
            c.medicineDao.observeAllWithRules(),
            c.doseEventDao.observeAll(),
            c.settings.settings,
            c.settings.alertStates,
            minutes,
        ) { medicines, events, settings, alertStates, now ->
            WidgetData(medicines, events, settings, alertStates, now, c.zone())
        }.flowOn(Dispatchers.Default)
    }

    /**
     * Schedules the next refresh for [data] (non-wakeup): the earliest one the placed widgets
     * need (the list and each medicine widget's medicine), or cancels it when none is needed.
     */
    suspend fun schedule(context: Context, data: WidgetData) {
        val list = if (hasListWidgets(context)) WidgetLogic.nextRefresh(data.list, data.now) else null
        val medicines = if (hasMedicineWidgets(context)) {
            MedicineWidget.medicineIds(context).mapNotNull { MedicineWidgetLogic.nextRefresh(data.medicine(it)) }
        } else {
            emptyList()
        }
        val next = (listOfNotNull(list) + medicines).minOrNull()
        if (next == null) {
            cancel(context)
            return
        }
        context.getSystemService(AlarmManager::class.java).setWindow(AlarmManager.RTC, next, WINDOW_MS, tickIntent(context))
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(tickIntent(context))
    }

    private fun tickIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, WidgetTickReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** The minute ticker fired (screen on, or just woken up): redraw the widget. */
class WidgetTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch {
            try {
                WidgetTicker.refresh(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
