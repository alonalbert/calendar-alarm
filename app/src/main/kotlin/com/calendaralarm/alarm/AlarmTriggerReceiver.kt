package com.calendaralarm.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.calendaralarm.alarm.AlarmExtras.ACTION_ALARM_TRIGGER
import com.calendaralarm.alarm.AlarmExtras.ACTION_START_PLAYBACK
import com.calendaralarm.alarm.AlarmExtras.EXTRA_EVENT_START_MILLIS
import com.calendaralarm.alarm.AlarmExtras.EXTRA_EVENT_TITLE
import com.calendaralarm.alarm.AlarmExtras.EXTRA_OCCURRENCE_KEY
import com.calendaralarm.alarm.AlarmExtras.EXTRA_REQUEST_CODE
import com.calendaralarm.alarm.AlarmExtras.EXTRA_RINGTONE_URI
import com.calendaralarm.alarm.AlarmExtras.EXTRA_RULE_NAME
import com.calendaralarm.alarm.AlarmExtras.EXTRA_SNOOZE_DURATION_MINUTES
import com.calendaralarm.data.db.AlarmStatus.CANCELLED_BY_USER
import com.calendaralarm.data.db.AlarmStatus.DISMISSED
import com.calendaralarm.data.db.AlarmStatus.RINGING
import com.calendaralarm.data.db.ScheduledAlarmDao
import com.calendaralarm.worker.CalendarSyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Receives AlarmManager trigger broadcasts for scheduled and snoozed alarms,
 * verifies the occurrence has not been cancelled, and starts AlarmPlaybackService.
 */
class AlarmTriggerReceiver : BroadcastReceiver(), KoinComponent {

    private val scheduledAlarmDao: ScheduledAlarmDao by inject()
    private val notifications: AlarmNotifications by inject()
    private val syncScheduler: CalendarSyncScheduler by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALARM_TRIGGER) return

        val occurrenceKey = intent.getStringExtra(EXTRA_OCCURRENCE_KEY) ?: return
        val fallbackTitle = intent.getStringExtra(EXTRA_EVENT_TITLE) ?: "Calendar Alarm"
        val fallbackStart = intent.getLongExtra(EXTRA_EVENT_START_MILLIS, 0L)
        val fallbackRule = intent.getStringExtra(EXTRA_RULE_NAME).orEmpty()
        val fallbackRingtone = intent.getStringExtra(EXTRA_RINGTONE_URI)
        val fallbackRequestCode = intent.getIntExtra(EXTRA_REQUEST_CODE, 1)
        val fallbackSnoozeMinutes = intent.getIntExtra(EXTRA_SNOOZE_DURATION_MINUTES, -1)
            .takeIf { it > 0 }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val alarm = scheduledAlarmDao.getByKey(occurrenceKey)
                if (alarm != null && (alarm.status == CANCELLED_BY_USER || alarm.status == DISMISSED)) {
                    Log.i(TAG, "Ignoring trigger for cancelled/dismissed occurrence $occurrenceKey")
                    notifications.cancelPreAlarmNotification(alarm.requestCode)
                    return@launch
                }

                val requestCode = alarm?.requestCode ?: fallbackRequestCode
                notifications.cancelPreAlarmNotification(requestCode)

                if (alarm != null) {
                    scheduledAlarmDao.updateStatus(occurrenceKey, RINGING, snoozeUntilMillis = null)
                }

                val snoozeDurationMinutes = alarm?.snoozeDurationMinutes ?: fallbackSnoozeMinutes
                val serviceIntent = Intent(context, AlarmPlaybackService::class.java).apply {
                    action = ACTION_START_PLAYBACK
                    putExtra(EXTRA_OCCURRENCE_KEY, occurrenceKey)
                    putExtra(EXTRA_EVENT_TITLE, alarm?.eventTitle ?: fallbackTitle)
                    putExtra(EXTRA_EVENT_START_MILLIS, alarm?.instanceStartMillis ?: fallbackStart)
                    putExtra(EXTRA_RULE_NAME, alarm?.matchedRuleName ?: fallbackRule)
                    putExtra(EXTRA_RINGTONE_URI, alarm?.ringtoneUri ?: fallbackRingtone)
                    putExtra(EXTRA_REQUEST_CODE, requestCode)
                    if (snoozeDurationMinutes != null) {
                        putExtra(EXTRA_SNOOZE_DURATION_MINUTES, snoozeDurationMinutes)
                    }
                }
                ContextCompat.startForegroundService(context, serviceIntent)

                // Refresh upcoming horizon so future recurring instances stay scheduled
                syncScheduler.enqueueImmediateSync()
            } catch (e: Exception) {
                Log.e(TAG, "Failed handling alarm trigger for $occurrenceKey", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "AlarmTriggerReceiver"
    }
}
