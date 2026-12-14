package com.calendaralarm.domain

import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

data class ComputedAlarmTimes(
    val alarmTriggerMillis: Long,
    val preAlarmTriggerMillis: Long?,
)

class AlarmTimeCalculator {

    fun compute(
        eventStartMillis: Long,
        leadTime: Duration,
        preAlarmNotification: Duration,
    ): ComputedAlarmTimes {
        val alarmTriggerMillis = eventStartMillis - leadTime.coerceAtLeast(Duration.ZERO).inWholeMilliseconds
        val preAlarmTriggerMillis = if (preAlarmNotification > Duration.ZERO) {
            alarmTriggerMillis - preAlarmNotification.inWholeMilliseconds
        } else {
            null
        }
        return ComputedAlarmTimes(
            alarmTriggerMillis = alarmTriggerMillis,
            preAlarmTriggerMillis = preAlarmTriggerMillis,
        )
    }

    fun resolveSnoozeDuration(
        alarmOverride: Duration?,
        defaultSnoozeDuration: Duration,
    ): Duration = (alarmOverride ?: defaultSnoozeDuration).coerceAtLeast(1.minutes)

    fun computeSnoozeTrigger(nowMillis: Long, snoozeDuration: Duration): Long =
        nowMillis + snoozeDuration.coerceAtLeast(1.minutes).inWholeMilliseconds

    fun computePreAlarmSnoozeTrigger(
        nowMillis: Long,
        alarmTriggerMillis: Long,
        snoozeDuration: Duration,
    ): Long = maxOf(nowMillis, alarmTriggerMillis) + snoozeDuration.coerceAtLeast(1.minutes).inWholeMilliseconds

    fun computeSnoozePreAlarmTrigger(
        alarmTriggerMillis: Long,
        preAlarmTriggerMillis: Long?,
        snoozeUntilMillis: Long,
    ): Long? {
        val windowMillis = preAlarmTriggerMillis?.let { alarmTriggerMillis - it } ?: return null
        if (windowMillis <= 0L) return null
        return snoozeUntilMillis - windowMillis
    }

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
}
