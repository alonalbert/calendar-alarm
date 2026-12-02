package com.calendaralarm.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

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
    version = 1,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class CalendarAlarmDatabase : RoomDatabase() {
    abstract fun alarmRuleDao(): AlarmRuleDao
    abstract fun scheduledAlarmDao(): ScheduledAlarmDao

    companion object {
        const val DATABASE_NAME = "calendar_alarm.db"
    }
}
