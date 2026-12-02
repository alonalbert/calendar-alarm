package com.calendaralarm.domain

import com.calendaralarm.alarm.AlarmScheduler
import com.calendaralarm.data.calendar.CalendarRepository
import com.calendaralarm.data.db.AlarmRuleDao
import com.calendaralarm.data.db.AlarmStatus.CANCELLED_BY_USER
import com.calendaralarm.data.db.AlarmStatus.DISMISSED
import com.calendaralarm.data.db.AlarmStatus.PRE_ALARM_SHOWN
import com.calendaralarm.data.db.AlarmStatus.RINGING
import com.calendaralarm.data.db.AlarmStatus.SCHEDULED
import com.calendaralarm.data.db.AlarmStatus.SNOOZED
import com.calendaralarm.data.db.ScheduledAlarmDao
import com.calendaralarm.data.db.ScheduledAlarmEntity
import com.calendaralarm.data.settings.SettingsRepository
import com.calendaralarm.domain.AlarmTimeCalculator.Companion.MILLIS_PER_DAY
import com.calendaralarm.domain.AlarmTimeCalculator.Companion.MILLIS_PER_MINUTE

data class SyncResult(
    val evaluatedInstances: Int,
    val scheduledCount: Int,
    val updatedCount: Int,
    val cancelledCount: Int,
)

/**
 * Reconciles Calendar Provider instances against persisted alarm rules and scheduled alarms.
 *
 * Key guarantees:
 * - All-day events, RSVP NO (declined) events, and cancelled events never schedule alarms.
 * - Recurring events mirror their repeating rule via CalendarContract.Instances over a rolling lookahead window.
 * - Any event update (time moved, title changed, RSVP changed to NO, deleted) cancels stale alarms and reschedules.
 * - User-cancelled occurrences stay cancelled unless the event start time moves to a new occurrenceKey.
 */
class CalendarSyncEngine(
    private val calendarRepository: CalendarRepository,
    private val ruleDao: AlarmRuleDao,
    private val scheduledAlarmDao: ScheduledAlarmDao,
    private val settingsRepository: SettingsRepository,
    private val eventFilter: EventFilter,
    private val ruleMatcher: RuleMatcher,
    private val timeCalculator: AlarmTimeCalculator,
    private val alarmScheduler: AlarmScheduler,
    private val clock: Clock,
) {
    suspend fun sync(): SyncResult {
        val now = clock.nowMillis()
        val settings = settingsRepository.getSettings()
        val rules = ruleDao.getEnabledOrdered()
        val existingList = scheduledAlarmDao.getAll()
        val existingByKey = existingList.associateBy { it.occurrenceKey }

        if (!calendarRepository.hasCalendarPermission()) {
            return SyncResult(0, 0, 0, 0)
        }

        val lookaheadEnd = now + settings.lookaheadDays * MILLIS_PER_DAY
        // Query slightly behind now so events whose start hasn't passed yet (or whose alarm is right now) are seen
        val queryStart = now - MILLIS_PER_MINUTE
        val instances = calendarRepository.getEventInstances(
            startMillis = queryStart,
            endMillis = lookaheadEnd,
            calendarIds = settings.selectedCalendarIds,
        )

        val desiredByKey = linkedMapOf<String, ScheduledAlarmEntity>()

        for (instance in instances) {
            if (!eventFilter.isEligible(instance)) continue
            val resolved = ruleMatcher.findBestMatch(instance.title, rules, settings) ?: continue

            val times = timeCalculator.compute(
                eventStartMillis = instance.startMillis,
                leadTimeMinutes = resolved.leadTimeMinutes,
                preAlarmNotificationMinutes = resolved.preAlarmNotificationMinutes,
            )

            val existing = existingByKey[instance.occurrenceKey]

            // Skip past trigger times unless this occurrence is already actively ringing/snoozed
            val isActivelyRingingOrSnoozed = existing?.status == RINGING ||
                existing?.status == SNOOZED
            if (times.alarmTriggerMillis <= now && !isActivelyRingingOrSnoozed) {
                continue
            }

            val preservedStatus = when (existing?.status) {
                CANCELLED_BY_USER -> CANCELLED_BY_USER
                DISMISSED -> DISMISSED
                RINGING -> RINGING
                SNOOZED -> SNOOZED
                PRE_ALARM_SHOWN -> {
                    // If trigger time changed back outside pre-alarm window, reset to SCHEDULED
                    if (times.preAlarmTriggerMillis != null && now < times.preAlarmTriggerMillis) {
                        SCHEDULED
                    } else {
                        PRE_ALARM_SHOWN
                    }
                }
                else -> SCHEDULED
            }

            val entity = ScheduledAlarmEntity(
                occurrenceKey = instance.occurrenceKey,
                eventId = instance.eventId,
                calendarId = instance.calendarId,
                eventTitle = instance.title,
                eventLocation = instance.location,
                instanceStartMillis = instance.startMillis,
                instanceEndMillis = instance.endMillis,
                isRecurring = instance.isRecurring,
                matchedRuleId = resolved.rule.id,
                matchedRuleName = resolved.rule.displayTitle,
                leadTimeMinutes = resolved.leadTimeMinutes,
                alarmTriggerMillis = times.alarmTriggerMillis,
                snoozeUntilMillis = if (preservedStatus == SNOOZED) existing?.snoozeUntilMillis else null,
                preAlarmNotificationMinutes = resolved.preAlarmNotificationMinutes,
                preAlarmTriggerMillis = times.preAlarmTriggerMillis,
                ringtoneUri = resolved.ringtoneUri,
                status = preservedStatus,
                requestCode = existing?.requestCode ?: timeCalculator.requestCodeFor(instance.occurrenceKey),
            )
            desiredByKey[entity.occurrenceKey] = entity
        }

        var scheduledCount = 0
        var updatedCount = 0
        var cancelledCount = 0

        // 1. Cancel and remove stale occurrences (deleted, RSVP changed to NO, changed to all-day, moved, or rule removed)
        val keysToDelete = mutableListOf<String>()
        for (existing in existingList) {
            if (existing.occurrenceKey !in desiredByKey) {
                // Keep currently ringing/snoozed alarm until user stops it, unless event was explicitly removed/declined
                // Wait: if an event was deleted or RSVP changed to NO, we SHOULD cancel future scheduled/pre-alarm ones
                if (existing.status != RINGING) {
                    alarmScheduler.cancelAllFor(existing)
                    keysToDelete.add(existing.occurrenceKey)
                    if (existing.isActive) {
                        cancelledCount++
                    }
                }
            }
        }
        if (keysToDelete.isNotEmpty()) {
            scheduledAlarmDao.deleteByKeys(keysToDelete)
        }

        // 2. Insert or update desired occurrences and schedule AlarmManager triggers
        for (desired in desiredByKey.values) {
            val existing = existingByKey[desired.occurrenceKey]

            if (desired.status == CANCELLED_BY_USER || desired.status == DISMISSED) {
                alarmScheduler.cancelAllFor(desired)
                if (existing != desired) {
                    scheduledAlarmDao.upsert(desired)
                }
                continue
            }

            if (desired.status == RINGING) {
                if (existing != desired) {
                    scheduledAlarmDao.upsert(desired)
                }
                continue
            }

            if (desired.status == SNOOZED && desired.snoozeUntilMillis != null) {
                if (desired.snoozeUntilMillis > now) {
                    alarmScheduler.scheduleSnoozeAlarm(desired, desired.snoozeUntilMillis)
                }
                if (existing != desired) {
                    scheduledAlarmDao.upsert(desired)
                }
                continue
            }

            val needsReschedule = existing == null ||
                existing.alarmTriggerMillis != desired.alarmTriggerMillis ||
                existing.preAlarmTriggerMillis != desired.preAlarmTriggerMillis ||
                existing.ringtoneUri != desired.ringtoneUri ||
                existing.eventTitle != desired.eventTitle ||
                existing.status != desired.status

            if (needsReschedule) {
                alarmScheduler.cancelAllFor(desired)
            }

            // Always ensure active AlarmManager alarm is registered (handles boot / process restore idempotently)
            alarmScheduler.scheduleAlarm(desired)

            val showPreAlarmNow = timeCalculator.shouldShowPreAlarmImmediately(
                nowMillis = now,
                alarmTriggerMillis = desired.alarmTriggerMillis,
                preAlarmTriggerMillis = desired.preAlarmTriggerMillis,
            )

            val finalEntity = when {
                showPreAlarmNow && desired.status != PRE_ALARM_SHOWN -> {
                    if (alarmScheduler.showPreAlarmNow(desired)) {
                        desired.copy(status = PRE_ALARM_SHOWN)
                    } else {
                        desired
                    }
                }
                desired.preAlarmTriggerMillis != null && desired.preAlarmTriggerMillis > now -> {
                    alarmScheduler.schedulePreAlarmNotification(desired, desired.preAlarmTriggerMillis)
                    desired
                }
                else -> desired
            }

            scheduledAlarmDao.upsert(finalEntity)
            if (existing == null) {
                scheduledCount++
            } else if (needsReschedule) {
                updatedCount++
            }
        }

        // 3. Prune old historical records (> 24h past end time)
        scheduledAlarmDao.pruneOlderThan(now - MILLIS_PER_DAY)

        return SyncResult(
            evaluatedInstances = instances.size,
            scheduledCount = scheduledCount,
            updatedCount = updatedCount,
            cancelledCount = cancelledCount,
        )
    }
}
