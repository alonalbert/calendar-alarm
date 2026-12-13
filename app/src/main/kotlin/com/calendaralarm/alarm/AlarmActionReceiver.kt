package com.calendaralarm.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.calendaralarm.alarm.AlarmExtras.EXTRA_OCCURRENCE_KEY
import com.calendaralarm.alarm.AlarmExtras.EXTRA_REQUEST_CODE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Handles user actions from pre-alarm and ringing notifications (Cancel, Snooze, Dismiss).
 */
class AlarmActionReceiver : BroadcastReceiver(), KoinComponent {

    private val actionHandler: AlarmActionHandler by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val occurrenceKey = intent.getStringExtra(EXTRA_OCCURRENCE_KEY) ?: return
        val fallbackRequestCode = intent.getIntExtra(EXTRA_REQUEST_CODE, -1)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val result = actionHandler.handleAction(
                    action = action,
                    occurrenceKey = occurrenceKey,
                    fallbackRequestCode = fallbackRequestCode,
                )
                if (result.stopPlayback) {
                    AlarmPlaybackService.stop(context)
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
