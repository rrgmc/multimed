package com.rangelreale.multimed.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [Medicine::class, ScheduleRule::class, DoseEvent::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun medicineDao(): MedicineDao

    abstract fun scheduleRuleDao(): ScheduleRuleDao

    abstract fun doseEventDao(): DoseEventDao

    companion object {
        const val NAME = "multimed.db"

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME).build()
    }
}
