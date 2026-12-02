package com.calendaralarm

import android.app.Application
import com.calendaralarm.alarm.AlarmNotifications
import com.calendaralarm.data.calendar.CalendarContentObserver
import com.calendaralarm.di.appModule
import com.calendaralarm.worker.CalendarSyncScheduler
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin

class CalendarAlarmApp : Application() {

    private val notifications: AlarmNotifications by inject()
    private val syncScheduler: CalendarSyncScheduler by inject()
    private val contentObserver: CalendarContentObserver by inject()

    override fun onCreate() {
        super.onCreate()

        startKoin {
            androidLogger()
            androidContext(this@CalendarAlarmApp)
            workManagerFactory()
            modules(appModule)
        }

        notifications.ensureChannels()
        syncScheduler.ensureBackgroundMonitoring()
        contentObserver.registerIfPermitted()
    }
}
