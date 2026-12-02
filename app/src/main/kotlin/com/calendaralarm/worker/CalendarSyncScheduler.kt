package com.calendaralarm.worker

import android.content.Context
import android.provider.CalendarContract
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

interface CalendarSyncScheduler {
    fun enqueueImmediateSync()
    fun scheduleContentUriObserver()
    fun ensureBackgroundMonitoring()
}

class WorkManagerCalendarSyncScheduler(
    private val context: Context,
) : CalendarSyncScheduler {

    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    override fun enqueueImmediateSync() {
        val request = OneTimeWorkRequestBuilder<CalendarSyncWorker>()
            .addTag(TAG_IMMEDIATE_SYNC)
            .build()

        workManager.enqueueUniqueWork(
            UNIQUE_IMMEDIATE_SYNC,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    override fun scheduleContentUriObserver() {
        val constraints = Constraints.Builder()
            .addContentUriTrigger(CalendarContract.CONTENT_URI, true)
            .addContentUriTrigger(CalendarContract.Events.CONTENT_URI, true)
            .addContentUriTrigger(CalendarContract.Instances.CONTENT_URI, true)
            .setTriggerContentUpdateDelay(2, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(10, TimeUnit.SECONDS)
            .build()

        val request = OneTimeWorkRequestBuilder<CalendarSyncWorker>()
            .setConstraints(constraints)
            .addTag(TAG_CONTENT_OBSERVER)
            .build()

        workManager.enqueueUniqueWork(
            UNIQUE_CONTENT_OBSERVER,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    override fun ensureBackgroundMonitoring() {
        scheduleContentUriObserver()

        val periodicRequest = PeriodicWorkRequestBuilder<CalendarSyncWorker>(
            30,
            TimeUnit.MINUTES,
        )
            .addTag(TAG_PERIODIC_SYNC)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_SYNC,
            ExistingPeriodicWorkPolicy.KEEP,
            periodicRequest,
        )
    }

    companion object {
        private const val UNIQUE_IMMEDIATE_SYNC = "calendar_alarm_immediate_sync"
        private const val UNIQUE_CONTENT_OBSERVER = "calendar_alarm_content_observer"
        private const val UNIQUE_PERIODIC_SYNC = "calendar_alarm_periodic_sync"

        private const val TAG_IMMEDIATE_SYNC = "immediate_sync"
        private const val TAG_CONTENT_OBSERVER = "content_observer"
        private const val TAG_PERIODIC_SYNC = "periodic_sync"
    }
}
