package com.calendaralarm.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.calendaralarm.data.db.AlarmStatus.PRE_ALARM_SHOWN
import com.calendaralarm.data.db.AlarmStatus.RINGING
import com.calendaralarm.data.db.AlarmStatus.SCHEDULED
import com.calendaralarm.data.db.AlarmStatus.SNOOZED
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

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
    val eventTitle: String,
    val instanceStartMillis: Long,
    val instanceEndMillis: Long,
    val isRecurring: Boolean,
    val matchedRuleName: String,
    val leadTimeMinutes: Int,
    val alarmTriggerMillis: Long,
    val snoozeUntilMillis: Long? = null,
    val preAlarmTriggerMillis: Long?,
    val ringtoneUri: String?,
    val status: AlarmStatus,
    val requestCode: Int,
    /** Optional per-alarm snooze duration override in minutes. Null inherits global default. */
    val snoozeDurationMinutes: Int? = null,
) {
    val leadTime: Duration
        get() = leadTimeMinutes.minutes

    val snoozeDuration: Duration?
        get() = snoozeDurationMinutes?.minutes

    val effectiveTriggerMillis: Long
        get() = if (status == SNOOZED && snoozeUntilMillis != null) {
            snoozeUntilMillis
        } else {
            alarmTriggerMillis
        }

    val effectivePreAlarmTriggerMillis: Long?
        get() {
            val preAlarm = preAlarmTriggerMillis ?: return null
            val windowMillis = alarmTriggerMillis - preAlarm
            if (windowMillis <= 0L) return null
            return effectiveTriggerMillis - windowMillis
        }

    val isActive: Boolean
        get() = status == SCHEDULED ||
            status == PRE_ALARM_SHOWN ||
            status == SNOOZED ||
            status == RINGING
}
