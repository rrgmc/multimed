package com.rangelreale.multimed.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteColumn
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.AutoMigrationSpec

@Database(
    entities = [Medicine::class, ScheduleRule::class, DoseEvent::class],
    version = 7,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2, spec = AppDatabase.GlobalOnlyAlerts::class),
        // Version 3: medicines.showInWidget (default 1, every medicine shown).
        AutoMigration(from = 2, to = 3),
        // Version 4: medicines.memo (default empty).
        AutoMigration(from = 3, to = 4),
        // Version 5: medicines.followsDose (default 0, off) and dose_events.shiftMinutes (null).
        AutoMigration(from = 4, to = 5),
        // Version 6: medicines.variableDose (default 0, off) and dose_events.amount (null).
        AutoMigration(from = 5, to = 6),
        // Version 7: medicines.doseUnit, doseQuantity (null, free text) and allowFractions (default 0,
        // off), dose_events.quantity and unit (null).
        AutoMigration(from = 6, to = 7),
    ],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun medicineDao(): MedicineDao

    abstract fun scheduleRuleDao(): ScheduleRuleDao

    abstract fun doseEventDao(): DoseEventDao

    abstract fun backupDao(): BackupDao

    /** Version 2: repeat, vibrate and volume boost became global only; their overrides are dropped. */
    @DeleteColumn.Entries(
        DeleteColumn(tableName = "medicines", columnName = "repeatMinutes"),
        DeleteColumn(tableName = "medicines", columnName = "vibrate"),
        DeleteColumn(tableName = "medicines", columnName = "raiseVolume"),
    )
    class GlobalOnlyAlerts : AutoMigrationSpec

    companion object {
        const val NAME = "multimed.db"

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME).build()
    }
}
