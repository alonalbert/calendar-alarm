package com.calendaralarm.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.calendaralarm.data.db.AlarmStatus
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
        if (intent.action != AlarmExtras.ACTION_PRE_ALARM_TRIGGER) return

        val occurrenceKey = intent.getStringExtra(AlarmExtras.EXTRA_OCCURRENCE_KEY) ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val alarm = scheduledAlarmDao.getByKey(occurrenceKey) ?: return@launch
                if (alarm.status != AlarmStatus.SCHEDULED) {
                    Log.d(TAG, "Skipping pre-alarm for $occurrenceKey in status ${alarm.status}")
                    return@launch
                }
                if (notifications.showPreAlarmNotification(alarm)) {
                    scheduledAlarmDao.updateStatus(occurrenceKey, AlarmStatus.PRE_ALARM_SHOWN)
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
