package com.calendaralarm.di

import androidx.room.Room
import com.calendaralarm.alarm.AlarmActionHandler
import com.calendaralarm.alarm.AlarmNotifications
import com.calendaralarm.alarm.AlarmScheduler
import com.calendaralarm.alarm.AndroidAlarmScheduler
import com.calendaralarm.alarm.AndroidRingtoneResolver
import com.calendaralarm.alarm.RingtoneResolver
import com.calendaralarm.data.calendar.AndroidCalendarRepository
import com.calendaralarm.data.calendar.CalendarContentObserver
import com.calendaralarm.data.calendar.CalendarRepository
import com.calendaralarm.data.db.CalendarAlarmDatabase
import com.calendaralarm.data.db.CalendarAlarmDatabase.Companion.DATABASE_NAME
import com.calendaralarm.data.db.CalendarAlarmDatabase.Companion.MIGRATION_1_2
import com.calendaralarm.data.db.CalendarAlarmDatabase.Companion.MIGRATION_2_3
import com.calendaralarm.data.settings.DataStoreSettingsRepository
import com.calendaralarm.data.settings.SettingsRepository
import com.calendaralarm.domain.AlarmTimeCalculator
import com.calendaralarm.domain.CalendarSyncEngine
import com.calendaralarm.domain.Clock
import com.calendaralarm.domain.DescriptionAlarmParser
import com.calendaralarm.domain.EventFilter
import com.calendaralarm.domain.RuleMatcher
import com.calendaralarm.ui.rules.RulesViewModel
import com.calendaralarm.ui.settings.SettingsViewModel
import com.calendaralarm.ui.upcoming.UpcomingViewModel
import com.calendaralarm.worker.CalendarSyncScheduler
import com.calendaralarm.worker.CalendarSyncWorker
import com.calendaralarm.worker.WorkManagerCalendarSyncScheduler
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.dsl.workerOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.module

val dataModule = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            CalendarAlarmDatabase::class.java,
            DATABASE_NAME,
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()
    }
    single { get<CalendarAlarmDatabase>().alarmRuleDao() }
    single { get<CalendarAlarmDatabase>().scheduledAlarmDao() }
    single<SettingsRepository> { DataStoreSettingsRepository(androidContext()) }
    single<CalendarRepository> { AndroidCalendarRepository(androidContext()) }
    single { CalendarContentObserver(androidContext(), get(), get()) }
}

val domainModule = module {
    single<Clock> { Clock.system }
    singleOf(::EventFilter)
    singleOf(::RuleMatcher)
    singleOf(::DescriptionAlarmParser)
    singleOf(::AlarmTimeCalculator)
    singleOf(::CalendarSyncEngine)
}

val alarmModule = module {
    single { AlarmNotifications(androidContext()) }
    singleOf(::AndroidAlarmScheduler) bind AlarmScheduler::class
    singleOf(::AndroidRingtoneResolver) bind RingtoneResolver::class
    singleOf(::AlarmActionHandler)
}

val workerModule = module {
    single<CalendarSyncScheduler> { WorkManagerCalendarSyncScheduler(androidContext()) }
    workerOf(::CalendarSyncWorker)
}

val uiModule = module {
    viewModelOf(::UpcomingViewModel)
    viewModelOf(::RulesViewModel)
    viewModelOf(::SettingsViewModel)
}

val appModule = module {
    includes(
        dataModule,
        domainModule,
        alarmModule,
        workerModule,
        uiModule,
    )
}
