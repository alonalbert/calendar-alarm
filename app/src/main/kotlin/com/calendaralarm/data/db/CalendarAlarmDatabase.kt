package com.calendaralarm.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

class Converters {
    @TypeConverter
    fun fromMatchType(value: MatchType): String = value.name

    @TypeConverter
    fun toMatchType(value: String): MatchType = MatchType.valueOf(value)

    @TypeConverter
    fun fromAlarmStatus(value: AlarmStatus): String = value.name

    @TypeConverter
    fun toAlarmStatus(value: String): AlarmStatus = AlarmStatus.valueOf(value)
}

@Database(
    entities = [AlarmRuleEntity::class, ScheduledAlarmEntity::class],
    version = 3,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class CalendarAlarmDatabase : RoomDatabase() {
    abstract fun alarmRuleDao(): AlarmRuleDao
    abstract fun scheduledAlarmDao(): ScheduledAlarmDao

    companion object {
        const val DATABASE_NAME = "calendar_alarm.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `scheduled_alarms_new` (
                        `occurrenceKey` TEXT NOT NULL,
                        `eventId` INTEGER NOT NULL,
                        `eventTitle` TEXT NOT NULL,
                        `instanceStartMillis` INTEGER NOT NULL,
                        `instanceEndMillis` INTEGER NOT NULL,
                        `isRecurring` INTEGER NOT NULL,
                        `matchedRuleName` TEXT NOT NULL,
                        `leadTimeMinutes` INTEGER NOT NULL,
                        `alarmTriggerMillis` INTEGER NOT NULL,
                        `snoozeUntilMillis` INTEGER,
                        `preAlarmTriggerMillis` INTEGER,
                        `ringtoneUri` TEXT,
                        `status` TEXT NOT NULL,
                        `requestCode` INTEGER NOT NULL,
                        PRIMARY KEY(`occurrenceKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `scheduled_alarms_new` (
                        `occurrenceKey`, `eventId`, `eventTitle`, `instanceStartMillis`,
                        `instanceEndMillis`, `isRecurring`, `matchedRuleName`, `leadTimeMinutes`,
                        `alarmTriggerMillis`, `snoozeUntilMillis`, `preAlarmTriggerMillis`,
                        `ringtoneUri`, `status`, `requestCode`
                    )
                    SELECT
                        `occurrenceKey`, `eventId`, `eventTitle`, `instanceStartMillis`,
                        `instanceEndMillis`, `isRecurring`, `matchedRuleName`, `leadTimeMinutes`,
                        `alarmTriggerMillis`, `snoozeUntilMillis`, `preAlarmTriggerMillis`,
                        `ringtoneUri`, `status`, `requestCode`
                    FROM `scheduled_alarms`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `scheduled_alarms`")
                db.execSQL("ALTER TABLE `scheduled_alarms_new` RENAME TO `scheduled_alarms`")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `alarm_rules` ADD COLUMN `snoozeDurationMinutes` INTEGER")
                db.execSQL("ALTER TABLE `scheduled_alarms` ADD COLUMN `snoozeDurationMinutes` INTEGER")
            }
        }
    }
}
