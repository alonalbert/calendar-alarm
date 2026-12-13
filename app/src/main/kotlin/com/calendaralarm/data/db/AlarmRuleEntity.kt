package com.calendaralarm.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.calendaralarm.data.db.MatchType.CONTAINS
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

enum class MatchType(val displayLabel: String) {
    CONTAINS("Contains"),
    REGEX("Regex"),
    STARTS_WITH("Starts with"),
    EXACT("Exact match"),
}

@Entity(tableName = "alarm_rules")
data class AlarmRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String = "",
    val pattern: String,
    val matchType: MatchType = CONTAINS,
    val caseSensitive: Boolean = false,
    val enabled: Boolean = true,
    val priority: Int = 0,
    /** Minutes before event start when the alarm fires. Null inherits global default. */
    val leadTimeMinutes: Int? = null,
    /** Alarm ringtone URI string. Null inherits global default. */
    val ringtoneUri: String? = null,
    val ringtoneTitle: String? = null,
    /** Minutes before alarm fire time to show the cancellable pre-alarm notification. Null inherits global default; 0 disables. */
    val preAlarmNotificationMinutes: Int? = null,
    /** Snooze duration in minutes. Null inherits global default. */
    val snoozeDurationMinutes: Int? = null,
) {
    val displayTitle: String
        get() = name.ifBlank { pattern }

    val leadTime: Duration?
        get() = leadTimeMinutes?.minutes

    val preAlarmNotification: Duration?
        get() = preAlarmNotificationMinutes?.minutes

    val snoozeDuration: Duration?
        get() = snoozeDurationMinutes?.minutes
}
