package com.calendaralarm.domain

import kotlin.math.abs

data class ComputedAlarmTimes(
    val alarmTriggerMillis: Long,
    val preAlarmTriggerMillis: Long?,
)

class AlarmTimeCalculator {

    fun compute(
        eventStartMillis: Long,
        leadTimeMinutes: Int,
        preAlarmNotificationMinutes: Int,
    ): ComputedAlarmTimes {
        val alarmTriggerMillis = eventStartMillis - leadTimeMinutes.coerceAtLeast(0) * MILLIS_PER_MINUTE
        val preAlarmTriggerMillis = if (preAlarmNotificationMinutes > 0) {
            alarmTriggerMillis - preAlarmNotificationMinutes * MILLIS_PER_MINUTE
        } else {
            null
        }
        return ComputedAlarmTimes(
            alarmTriggerMillis = alarmTriggerMillis,
            preAlarmTriggerMillis = preAlarmTriggerMillis,
        )
    }

    fun computeSnoozeTrigger(nowMillis: Long, snoozeMinutes: Int): Long =
        nowMillis + snoozeMinutes.coerceAtLeast(1) * MILLIS_PER_MINUTE

    fun shouldShowPreAlarmImmediately(
        nowMillis: Long,
        alarmTriggerMillis: Long,
        preAlarmTriggerMillis: Long?,
    ): Boolean {
        if (preAlarmTriggerMillis == null) return false
        return nowMillis in preAlarmTriggerMillis until alarmTriggerMillis
    }

    /**
     * Generates a stable, non-negative request code for AlarmManager PendingIntents.
     */
    fun requestCodeFor(occurrenceKey: String): Int {
        val hash = occurrenceKey.hashCode()
        val positive = if (hash == Int.MIN_VALUE) 1 else abs(hash)
        // Reserve top bit space so pre-alarm and main alarm request codes never collide
        return (positive % 500_000_000) + 1
    }

    companion object {
        const val MILLIS_PER_MINUTE = 60_000L
        const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
    }
}
