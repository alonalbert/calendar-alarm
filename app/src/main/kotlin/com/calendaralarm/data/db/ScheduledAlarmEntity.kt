package com.calendaralarm.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class AlarmStatus {
    SCHEDULED,
    PRE_ALARM_SHOWN,
    RINGING,
    SNOOZED,
    DISMISSED,
    CANCELLED_BY_USER,
}

@Entity(tableName = "scheduled_alarms")
data class ScheduledAlarmEntity(
    @PrimaryKey
    val occurrenceKey: String,
    val eventId: Long,
    val calendarId: Long,
    val eventTitle: String,
    val eventLocation: String?,
    val instanceStartMillis: Long,
    val instanceEndMillis: Long,
    val isRecurring: Boolean,
    val matchedRuleId: Long,
    val matchedRuleName: String,
    val leadTimeMinutes: Int,
    val alarmTriggerMillis: Long,
    val snoozeUntilMillis: Long? = null,
    val preAlarmNotificationMinutes: Int,
    val preAlarmTriggerMillis: Long?,
    val ringtoneUri: String?,
    val status: AlarmStatus,
    val requestCode: Int,
) {
    val effectiveTriggerMillis: Long
        get() = if (status == AlarmStatus.SNOOZED && snoozeUntilMillis != null) {
            snoozeUntilMillis
        } else {
            alarmTriggerMillis
        }

    val isActive: Boolean
        get() = status == AlarmStatus.SCHEDULED ||
            status == AlarmStatus.PRE_ALARM_SHOWN ||
            status == AlarmStatus.SNOOZED ||
            status == AlarmStatus.RINGING
}
