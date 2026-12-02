package com.calendaralarm.data.calendar

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.util.Log
import com.calendaralarm.worker.CalendarSyncScheduler

/**
 * In-process ContentObserver registered while the app process is alive to trigger immediate
 * debounced syncs when the user edits an event or switches back from Google Calendar.
 * Background changes while the process is dead are handled by WorkManager ContentUriTriggers.
 */
class CalendarContentObserver(
    private val context: Context,
    private val syncScheduler: CalendarSyncScheduler,
    private val calendarRepository: CalendarRepository,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var isRegistered = false

    private val debouncedSyncRunnable = Runnable {
        Log.d(TAG, "Calendar provider changed; scheduling immediate sync")
        syncScheduler.enqueueImmediateSync()
    }

    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            handler.removeCallbacks(debouncedSyncRunnable)
            handler.postDelayed(debouncedSyncRunnable, DEBOUNCE_MILLIS)
        }
    }

    fun registerIfPermitted() {
        if (isRegistered || !calendarRepository.hasCalendarPermission()) return
        try {
            context.contentResolver.registerContentObserver(
                CalendarContract.CONTENT_URI,
                true,
                observer,
            )
            isRegistered = true
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot register calendar ContentObserver without READ_CALENDAR", e)
        }
    }

    fun unregister() {
        if (!isRegistered) return
        handler.removeCallbacks(debouncedSyncRunnable)
        context.contentResolver.unregisterContentObserver(observer)
        isRegistered = false
    }

    companion object {
        private const val TAG = "CalendarContentObserver"
        private const val DEBOUNCE_MILLIS = 1_500L
    }
}
