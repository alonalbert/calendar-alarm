package com.calendaralarm.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.calendaralarm.alarm.AlarmExtras.ACTION_CANCEL_PRE_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_DISMISS_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_SNOOZE_ALARM
import com.calendaralarm.alarm.AlarmExtras.EXTRA_OCCURRENCE_KEY
import com.calendaralarm.alarm.AlarmExtras.EXTRA_REQUEST_CODE
import com.calendaralarm.data.db.AlarmStatus.CANCELLED_BY_USER
import com.calendaralarm.data.db.AlarmStatus.DISMISSED
import com.calendaralarm.data.db.AlarmStatus.SNOOZED
import com.calendaralarm.data.db.ScheduledAlarmDao
import com.calendaralarm.data.settings.SettingsRepository
import com.calendaralarm.domain.AlarmTimeCalculator
import com.calendaralarm.domain.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Handles user actions from pre-alarm and ringing notifications (Cancel, Snooze, Dismiss).
 */
class AlarmActionReceiver : BroadcastReceiver(), KoinComponent {

    private val scheduledAlarmDao: ScheduledAlarmDao by inject()
    private val alarmScheduler: AlarmScheduler by inject()
    private val notifications: AlarmNotifications by inject()
    private val settingsRepository: SettingsRepository by inject()
    private val timeCalculator: AlarmTimeCalculator by inject()
    private val clock: Clock by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val occurrenceKey = intent.getStringExtra(EXTRA_OCCURRENCE_KEY) ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val alarm = scheduledAlarmDao.getByKey(occurrenceKey)
                when (action) {
                    ACTION_CANCEL_PRE_ALARM -> {
                        if (alarm != null) {
                            alarmScheduler.cancelAllFor(alarm)
                            scheduledAlarmDao.updateStatus(
                                occurrenceKey = occurrenceKey,
                                status = CANCELLED_BY_USER,
                                snoozeUntilMillis = null,
                            )
                        } else {
                            val reqCode = intent.getIntExtra(EXTRA_REQUEST_CODE, -1)
                            if (reqCode > 0) notifications.cancelPreAlarmNotification(reqCode)
                        }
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
                        AlarmPlaybackService.stop(context)
                    }

                    ACTION_SNOOZE_ALARM -> {
                        val settings = settingsRepository.getSettings()
                        val snoozeUntil = timeCalculator.computeSnoozeTrigger(
                            nowMillis = clock.nowMillis(),
                            snoozeDuration = settings.snoozeDuration,
                        )
                        if (alarm != null) {
                            alarmScheduler.scheduleSnoozeAlarm(alarm, snoozeUntil)
                            scheduledAlarmDao.updateStatus(
                                occurrenceKey = occurrenceKey,
                                status = SNOOZED,
                                snoozeUntilMillis = snoozeUntil,
                            )
                        }
                        AlarmPlaybackService.stop(context)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling alarm action $action for $occurrenceKey", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "AlarmActionReceiver"
    }
}
