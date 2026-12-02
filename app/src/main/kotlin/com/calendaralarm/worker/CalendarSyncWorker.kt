package com.calendaralarm.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.calendaralarm.domain.CalendarSyncEngine

class CalendarSyncWorker(
    appContext: Context,
    params: WorkerParameters,
    private val syncEngine: CalendarSyncEngine,
    private val syncScheduler: CalendarSyncScheduler,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val syncResult = syncEngine.sync()
            Log.i(
                TAG,
                "Calendar sync complete: evaluated=${syncResult.evaluatedInstances}, " +
                    "scheduled=${syncResult.scheduledCount}, updated=${syncResult.updatedCount}, " +
                    "cancelled=${syncResult.cancelledCount}",
            )
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Calendar sync worker failed", e)
            Result.retry()
        } finally {
            // Re-arm ContentUriTrigger so future Calendar Provider changes continue waking the app
            syncScheduler.scheduleContentUriObserver()
        }
    }

    companion object {
        private const val TAG = "CalendarSyncWorker"
    }
}
