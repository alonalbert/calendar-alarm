package com.calendaralarm.alarm

import com.calendaralarm.alarm.AlarmExtras.ACTION_CANCEL_PRE_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_DISMISS_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_SNOOZE_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_SNOOZE_PRE_ALARM
import com.calendaralarm.data.db.AlarmStatus.CANCELLED_BY_USER
import com.calendaralarm.data.db.AlarmStatus.DISMISSED
import com.calendaralarm.data.db.AlarmStatus.SNOOZED
import com.calendaralarm.data.db.ScheduledAlarmDao
import com.calendaralarm.data.settings.SettingsRepository
import com.calendaralarm.domain.AlarmTimeCalculator
import com.calendaralarm.domain.Clock

/**
 * Result of handling an alarm notification or ringing screen action.
 */
data class AlarmActionResult(
    val stopPlayback: Boolean = false,
)

/**
 * Executes user actions from pre-alarm notifications, ringing notifications, and the ringing screen.
 */
class AlarmActionHandler(
    private val scheduledAlarmDao: ScheduledAlarmDao,
    private val alarmScheduler: AlarmScheduler,
    private val settingsRepository: SettingsRepository,
    private val timeCalculator: AlarmTimeCalculator,
    private val clock: Clock,
) {
    suspend fun handleAction(
        action: String,
        occurrenceKey: String,
        fallbackRequestCode: Int = -1,
    ): AlarmActionResult {
        val alarm = scheduledAlarmDao.getByKey(occurrenceKey)
        return when (action) {
            ACTION_CANCEL_PRE_ALARM -> {
                if (alarm != null) {
                    alarmScheduler.cancelAllFor(alarm)
                    scheduledAlarmDao.updateStatus(
                        occurrenceKey = occurrenceKey,
                        status = CANCELLED_BY_USER,
                        snoozeUntilMillis = null,
                    )
                } else if (fallbackRequestCode > 0) {
                    alarmScheduler.cancelPreAlarmNotification(fallbackRequestCode)
                }
                AlarmActionResult(stopPlayback = false)
            }

            ACTION_SNOOZE_PRE_ALARM -> {
                if (alarm != null) {
                    val settings = settingsRepository.getSettings()
                    val snoozeDuration = timeCalculator.resolveSnoozeDuration(
                        alarmOverride = alarm.snoozeDuration,
                        defaultSnoozeDuration = settings.snoozeDuration,
                    )
                    val snoozeUntil = timeCalculator.computePreAlarmSnoozeTrigger(
                        nowMillis = clock.nowMillis(),
                        alarmTriggerMillis = alarm.effectiveTriggerMillis,
                        snoozeDuration = snoozeDuration,
                    )
                    alarmScheduler.cancelAllFor(alarm)
                    alarmScheduler.scheduleSnoozeAlarm(alarm, snoozeUntil)
                    scheduledAlarmDao.updateStatus(
                        occurrenceKey = occurrenceKey,
                        status = SNOOZED,
                        snoozeUntilMillis = snoozeUntil,
                    )
                } else if (fallbackRequestCode > 0) {
                    alarmScheduler.cancelPreAlarmNotification(fallbackRequestCode)
                }
                AlarmActionResult(stopPlayback = false)
            }

            ACTION_DISMISS_ALARM -> {
                if (alarm != null) {
                    alarmScheduler.cancelAllFor(alarm)
                    scheduledAlarmDao.updateStatus(
                        occurrenceKey = occurrenceKey,
                        status = DISMISSED,
                        snoozeUntilMillis = null,
                    )
                }
                AlarmActionResult(stopPlayback = true)
            }

            ACTION_SNOOZE_ALARM -> {
                val settings = settingsRepository.getSettings()
                val snoozeDuration = timeCalculator.resolveSnoozeDuration(
                    alarmOverride = alarm?.snoozeDuration,
                    defaultSnoozeDuration = settings.snoozeDuration,
                )
                val snoozeUntil = timeCalculator.computeSnoozeTrigger(
                    nowMillis = clock.nowMillis(),
                    snoozeDuration = snoozeDuration,
                )
                if (alarm != null) {
                    alarmScheduler.scheduleSnoozeAlarm(alarm, snoozeUntil)
                    scheduledAlarmDao.updateStatus(
                        occurrenceKey = occurrenceKey,
                        status = SNOOZED,
                        snoozeUntilMillis = snoozeUntil,
                    )
                }
                AlarmActionResult(stopPlayback = true)
            }

            else -> AlarmActionResult(stopPlayback = false)
        }
    }
}
