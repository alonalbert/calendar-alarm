package com.calendaralarm.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.calendaralarm.alarm.AlarmExtras.ACTION_PRE_ALARM_TRIGGER
import com.calendaralarm.alarm.AlarmExtras.EXTRA_OCCURRENCE_KEY
import com.calendaralarm.data.db.AlarmStatus.PRE_ALARM_SHOWN
import com.calendaralarm.data.db.AlarmStatus.SCHEDULED
import com.calendaralarm.data.db.AlarmStatus.SNOOZED
import com.calendaralarm.data.db.ScheduledAlarmDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Displays the pre-alarm notification shortly before an alarm fires, giving the user a one-tap Cancel action.
 */
class PreAlarmReceiver : BroadcastReceiver(), KoinComponent {

    private val scheduledAlarmDao: ScheduledAlarmDao by inject()
    private val notifications: AlarmNotifications by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PRE_ALARM_TRIGGER) return

        val occurrenceKey = intent.getStringExtra(EXTRA_OCCURRENCE_KEY) ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val alarm = scheduledAlarmDao.getByKey(occurrenceKey) ?: return@launch
                when {
                    alarm.status == SCHEDULED -> {
                        if (notifications.showPreAlarmNotification(alarm)) {
                            scheduledAlarmDao.updateStatus(occurrenceKey, PRE_ALARM_SHOWN)
                        }
                    }
                    alarm.status == SNOOZED && alarm.snoozeUntilMillis != null -> {
                        notifications.showPreAlarmNotification(alarm)
                    }
                    else -> {
                        Log.d(TAG, "Skipping pre-alarm for $occurrenceKey in status ${alarm.status}")
                        return@launch
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error showing pre-alarm notification for $occurrenceKey", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "PreAlarmReceiver"
    }
}
