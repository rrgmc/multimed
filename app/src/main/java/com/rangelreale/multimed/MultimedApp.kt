package com.rangelreale.multimed

import android.app.Application
import android.content.Context
import com.rangelreale.multimed.data.AppDatabase
import com.rangelreale.multimed.data.DoseEventDao
import com.rangelreale.multimed.data.MedicineDao
import com.rangelreale.multimed.data.ScheduleRuleDao
import com.rangelreale.multimed.data.SettingsRepository
import com.rangelreale.multimed.i18n.AppLocales
import com.rangelreale.multimed.reminder.AlarmScheduler
import com.rangelreale.multimed.reminder.AndroidAlerts
import com.rangelreale.multimed.reminder.Notifications
import com.rangelreale.multimed.reminder.ReminderController
import java.time.ZoneId

/** Manual dependency injection: one instance of each service, reached through [appContainer]. */
class AppContainer(private val context: Context) {
    /** Current epoch millis for the controller and the widget; tests fix it. */
    var clock: () -> Long = System::currentTimeMillis

    /** The local zone for the controller and the widget; tests fix it. */
    var zone: () -> ZoneId = ZoneId::systemDefault

    val database: AppDatabase by lazy { AppDatabase.create(context) }
    val medicineDao: MedicineDao get() = database.medicineDao()
    val scheduleRuleDao: ScheduleRuleDao get() = database.scheduleRuleDao()
    val doseEventDao: DoseEventDao get() = database.doseEventDao()
    val settings: SettingsRepository by lazy { SettingsRepository(context) }
    val scheduler: AlarmScheduler by lazy { AlarmScheduler(context) }
    val notifications: Notifications by lazy { Notifications(context) }

    /** The single entry point for every state change (take, skip, snooze, alarm fired, ...). */
    val controller: ReminderController by lazy {
        ReminderController(
            medicineDao,
            scheduleRuleDao,
            doseEventDao,
            database.backupDao(),
            settings,
            AndroidAlerts(context, scheduler, notifications),
            clock = { clock() },
            zone = { zone() },
        )
    }
}

class MultimedApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocales.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        AppLocales.migrate(this)
        container = AppContainer(this)
        container.notifications.createChannels()
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as MultimedApp).container
