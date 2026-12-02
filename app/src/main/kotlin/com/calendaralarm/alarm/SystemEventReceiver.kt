package com.calendaralarm.alarm

import android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.Intent.ACTION_BOOT_COMPLETED
import android.content.Intent.ACTION_MY_PACKAGE_REPLACED
import android.content.Intent.ACTION_TIMEZONE_CHANGED
import android.content.Intent.ACTION_TIME_CHANGED
import android.util.Log
import com.calendaralarm.worker.CalendarSyncScheduler
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Reschedules all calendar alarms and re-registers WorkManager calendar watchers after device reboot,
 * app update, system clock/timezone changes, or exact-alarm permission changes.
 */
class SystemEventReceiver : BroadcastReceiver(), KoinComponent {

    private val syncScheduler: CalendarSyncScheduler by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val relevant = action == ACTION_BOOT_COMPLETED ||
            action == ACTION_MY_PACKAGE_REPLACED ||
            action == ACTION_TIME_CHANGED ||
            action == ACTION_TIMEZONE_CHANGED ||
            action == ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED

        if (!relevant) return

        Log.i(TAG, "Received system event $action; resyncing calendar alarms")
        syncScheduler.ensureBackgroundMonitoring()
        syncScheduler.enqueueImmediateSync()
    }

    companion object {
        private const val TAG = "SystemEventReceiver"
    }
}
