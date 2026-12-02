package com.rangelreale.multimed

import android.app.Application
import android.content.Context
import com.rangelreale.multimed.data.AppDatabase
import com.rangelreale.multimed.data.DoseEventDao
import com.rangelreale.multimed.data.MedicineDao
import com.rangelreale.multimed.data.ScheduleRuleDao
import com.rangelreale.multimed.data.SettingsRepository
import com.rangelreale.multimed.reminder.ReminderController

/** Manual dependency injection: one instance of each service, reached through [appContainer]. */
class AppContainer(private val context: Context) {
    val database: AppDatabase by lazy { AppDatabase.create(context) }
    val medicineDao: MedicineDao get() = database.medicineDao()
    val scheduleRuleDao: ScheduleRuleDao get() = database.scheduleRuleDao()
    val doseEventDao: DoseEventDao get() = database.doseEventDao()
    val settings: SettingsRepository by lazy { SettingsRepository(context) }

    /** The single entry point for every state change (take, skip, medicine edits, ...). */
    val controller: ReminderController by lazy {
        ReminderController(medicineDao, scheduleRuleDao, doseEventDao, settings)
    }
}

class MultimedApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as MultimedApp).container
