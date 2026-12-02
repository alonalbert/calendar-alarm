package com.calendaralarm.domain

import com.calendaralarm.alarm.AlarmScheduler
import com.calendaralarm.data.calendar.CalendarEventInstance
import com.calendaralarm.data.calendar.CalendarInfo
import com.calendaralarm.data.calendar.CalendarRepository
import com.calendaralarm.data.db.AlarmRuleDao
import com.calendaralarm.data.db.AlarmRuleEntity
import com.calendaralarm.data.db.AlarmStatus
import com.calendaralarm.data.db.AlarmStatus.CANCELLED_BY_USER
import com.calendaralarm.data.db.AlarmStatus.PRE_ALARM_SHOWN
import com.calendaralarm.data.db.AlarmStatus.RINGING
import com.calendaralarm.data.db.AlarmStatus.SCHEDULED
import com.calendaralarm.data.db.AlarmStatus.SNOOZED
import com.calendaralarm.data.db.MatchType.CONTAINS
import com.calendaralarm.data.db.ScheduledAlarmDao
import com.calendaralarm.data.db.ScheduledAlarmEntity
import com.calendaralarm.data.settings.GlobalSettings
import com.calendaralarm.data.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class CalendarSyncEngineTest {

    private val baseNow = 1_700_000_000_000L

    private fun createHarness(
        nowMillis: Long = baseNow,
        settings: GlobalSettings = GlobalSettings(
            defaultLeadTime = 10.minutes,
            defaultRingtoneUri = "content://alarm/default",
            defaultPreAlarmNotification = 15.minutes,
        ),
    ): TestHarness {
        val calendarRepo = FakeCalendarRepository()
        val ruleDao = FakeAlarmRuleDao()
        val alarmDao = FakeScheduledAlarmDao()
        val settingsRepo = FakeSettingsRepository(settings)
        val scheduler = FakeAlarmScheduler()
        var currentNow = nowMillis
        val engine = CalendarSyncEngine(
            calendarRepository = calendarRepo,
            ruleDao = ruleDao,
            scheduledAlarmDao = alarmDao,
            settingsRepository = settingsRepo,
            eventFilter = EventFilter(),
            ruleMatcher = RuleMatcher(),
            timeCalculator = AlarmTimeCalculator(),
            alarmScheduler = scheduler,
            clock = Clock { currentNow },
        )
        return TestHarness(
            engine = engine,
            calendarRepo = calendarRepo,
            ruleDao = ruleDao,
            alarmDao = alarmDao,
            settingsRepo = settingsRepo,
            scheduler = scheduler,
            setNow = { currentNow = it },
        )
    }

    @Test
    fun ignoresAllDayAndRsvpNoEventsEvenWhenTitleMatchesRule() = runTest {
        val h = createHarness()
        h.ruleDao.upsert(AlarmRuleEntity(id = 1, pattern = "Standup", matchType = CONTAINS))

        h.calendarRepo.instances = listOf(
            CalendarEventInstance(1, 1, "Daily Standup", baseNow + 2.hours.inWholeMilliseconds, baseNow + 3.hours.inWholeMilliseconds, isAllDay = true, isDeclined = false, isCancelled = false, isRecurring = false),
            CalendarEventInstance(2, 1, "Daily Standup", baseNow + 2.hours.inWholeMilliseconds, baseNow + 3.hours.inWholeMilliseconds, isAllDay = false, isDeclined = true, isCancelled = false, isRecurring = false),
            CalendarEventInstance(3, 1, "Daily Standup", baseNow + 2.hours.inWholeMilliseconds, baseNow + 3.hours.inWholeMilliseconds, isAllDay = false, isDeclined = false, isCancelled = false, isRecurring = false),
        )

        val result = h.engine.sync()

        assertEquals(1, result.scheduledCount)
        val stored = h.alarmDao.getAll()
        assertEquals(1, stored.size)
        assertEquals(3L, stored.first().eventId)
        assertEquals(1, h.scheduler.scheduledAlarms.size)
        assertEquals(1, h.scheduler.scheduledPreAlarms.size)
    }

    @Test
    fun recurringEventInstancesMirrorRepeatingSchedule() = runTest {
        val h = createHarness()
        h.ruleDao.upsert(AlarmRuleEntity(id = 1, pattern = "Standup"))

        h.calendarRepo.instances = listOf(
            CalendarEventInstance(10, 1, "Team Standup", baseNow + 2.hours.inWholeMilliseconds, baseNow + 3.hours.inWholeMilliseconds, false, false, false, isRecurring = true, rrule = "FREQ=DAILY"),
            CalendarEventInstance(10, 1, "Team Standup", baseNow + (1.days + 2.hours).inWholeMilliseconds, baseNow + (1.days + 3.hours).inWholeMilliseconds, false, false, false, isRecurring = true, rrule = "FREQ=DAILY"),
            CalendarEventInstance(10, 1, "Team Standup", baseNow + (2.days + 2.hours).inWholeMilliseconds, baseNow + (2.days + 3.hours).inWholeMilliseconds, false, false, false, isRecurring = true, rrule = "FREQ=DAILY"),
        )

        val result = h.engine.sync()

        assertEquals(3, result.scheduledCount)
        assertEquals(3, h.alarmDao.getAll().size)
        assertTrue(h.alarmDao.getAll().all { it.isRecurring })
    }

    @Test
    fun detectsEventUpdatesTimeMovesAndRsvpChangesToNo() = runTest {
        val h = createHarness()
        h.ruleDao.upsert(AlarmRuleEntity(id = 1, pattern = "Flight", leadTimeMinutes = 60, ringtoneUri = "content://alarm/loud", preAlarmNotificationMinutes = 20))

        val originalStart = baseNow + 4.hours.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(50, 1, "Flight to NYC", originalStart, originalStart + 3.hours.inWholeMilliseconds, false, false, false, false),
        )
        h.engine.sync()
        assertEquals(1, h.alarmDao.getAll().size)
        assertEquals("content://alarm/loud", h.alarmDao.getAll().first().ringtoneUri)

        // Event moves 2 hours later -> old cancelled, new scheduled
        val movedStart = baseNow + 6.hours.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(50, 1, "Flight to NYC", movedStart, movedStart + 3.hours.inWholeMilliseconds, false, false, false, false),
        )
        val moveResult = h.engine.sync()
        assertEquals(1, moveResult.cancelledCount)
        assertEquals(1, moveResult.scheduledCount)
        assertEquals(1, h.alarmDao.getAll().size)
        assertEquals(movedStart - 60.minutes.inWholeMilliseconds, h.alarmDao.getAll().first().alarmTriggerMillis)

        // User RSVPs NO -> alarm is cancelled and removed
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(50, 1, "Flight to NYC", movedStart, movedStart + 3.hours.inWholeMilliseconds, false, isDeclined = true, isCancelled = false, isRecurring = false),
        )
        val declineResult = h.engine.sync()
        assertEquals(1, declineResult.cancelledCount)
        assertTrue(h.alarmDao.getAll().isEmpty())
    }

    @Test
    fun preservesUserCancellationUnlessEventMovesToNewTime() = runTest {
        val h = createHarness()
        h.ruleDao.upsert(AlarmRuleEntity(id = 1, pattern = "Standup"))

        val eventStart = baseNow + 2.hours.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(7, 1, "Standup", eventStart, eventStart + 1.hours.inWholeMilliseconds, false, false, false, false),
        )
        h.engine.sync()

        val key = "7_$eventStart"
        h.alarmDao.updateStatus(key, CANCELLED_BY_USER)
        h.scheduler.scheduledAlarms.clear()

        // Re-sync with unchanged event -> must remain CANCELLED_BY_USER and not reschedule
        h.engine.sync()
        assertEquals(CANCELLED_BY_USER, h.alarmDao.getByKey(key)?.status)
        assertTrue(h.scheduler.scheduledAlarms.isEmpty())

        // Event moves by 30 min -> new occurrenceKey schedules fresh
        val newStart = eventStart + 30.minutes.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(7, 1, "Standup", newStart, newStart + 1.hours.inWholeMilliseconds, false, false, false, false),
        )
        h.engine.sync()
        assertEquals(1, h.alarmDao.getAll().size)
        assertEquals(SCHEDULED, h.alarmDao.getAll().first().status)
        assertEquals(1, h.scheduler.scheduledAlarms.size)
    }

    @Test
    fun showsPreAlarmImmediatelyWhenDiscoveredInsidePreAlarmWindow() = runTest {
        val h = createHarness()
        h.ruleDao.upsert(AlarmRuleEntity(id = 1, pattern = "Sync"))

        // Event in 20 min, alarm in 10 min, pre-alarm 15 min before alarm (= 5 min ago -> already inside window!)
        val eventStart = baseNow + 20.minutes.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(99, 1, "Quick Sync", eventStart, eventStart + 30.minutes.inWholeMilliseconds, false, false, false, false),
        )

        h.engine.sync()

        assertEquals(1, h.scheduler.immediatePreAlarms.size)
        assertEquals(PRE_ALARM_SHOWN, h.alarmDao.getAll().first().status)
    }

    @Test
    fun retriesPreAlarmNotificationOnNextSyncWhenNotificationsWereDisabled() = runTest {
        val h = createHarness()
        h.scheduler.allowImmediatePreAlarm = false
        h.ruleDao.upsert(AlarmRuleEntity(id = 1, pattern = "Sync"))

        // Event in 20 min, alarm in 10 min, pre-alarm 15 min before alarm (= 5 min ago -> inside window)
        val eventStart = baseNow + 20.minutes.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(100, 1, "Quick Sync", eventStart, eventStart + 30.minutes.inWholeMilliseconds, false, false, false, false),
        )

        h.engine.sync()
        assertTrue(h.scheduler.immediatePreAlarms.isEmpty())
        assertEquals(SCHEDULED, h.alarmDao.getAll().first().status)

        // User enables notifications and sync runs again -> pre-alarm now posts and transitions to PRE_ALARM_SHOWN
        h.scheduler.allowImmediatePreAlarm = true
        h.engine.sync()
        assertEquals(1, h.scheduler.immediatePreAlarms.size)
        assertEquals(PRE_ALARM_SHOWN, h.alarmDao.getAll().first().status)
    }

    private data class TestHarness(
        val engine: CalendarSyncEngine,
        val calendarRepo: FakeCalendarRepository,
        val ruleDao: FakeAlarmRuleDao,
        val alarmDao: FakeScheduledAlarmDao,
        val settingsRepo: FakeSettingsRepository,
        val scheduler: FakeAlarmScheduler,
        val setNow: (Long) -> Unit,
    )

    private class FakeCalendarRepository : CalendarRepository {
        var permitted = true
        var instances: List<CalendarEventInstance> = emptyList()
        override fun hasCalendarPermission(): Boolean = permitted
        override suspend fun getCalendars(): List<CalendarInfo> = emptyList()
        override suspend fun getEventInstances(
            startMillis: Long,
            endMillis: Long,
            calendarIds: Set<Long>?,
        ): List<CalendarEventInstance> = instances
    }

    private class FakeAlarmRuleDao : AlarmRuleDao {
        private val flow = MutableStateFlow<List<AlarmRuleEntity>>(emptyList())
        override fun observeAll(): Flow<List<AlarmRuleEntity>> = flow
        override suspend fun getAll(): List<AlarmRuleEntity> = flow.value
        override suspend fun getEnabledOrdered(): List<AlarmRuleEntity> =
            flow.value.filter { it.enabled }.sortedWith(compareBy({ it.priority }, { it.id }))
        override suspend fun getById(id: Long): AlarmRuleEntity? = flow.value.firstOrNull { it.id == id }
        override suspend fun getNextPriority(): Int = (flow.value.maxOfOrNull { it.priority } ?: -1) + 1
        override suspend fun upsert(rule: AlarmRuleEntity): Long {
            val id = if (rule.id == 0L) (flow.value.maxOfOrNull { it.id } ?: 0L) + 1L else rule.id
            val updated = rule.copy(id = id)
            flow.value = flow.value.filterNot { it.id == id } + updated
            return id
        }
        override suspend fun updateAll(rules: List<AlarmRuleEntity>) {
            flow.value = rules
        }
        override suspend fun delete(rule: AlarmRuleEntity) {
            flow.value = flow.value.filterNot { it.id == rule.id }
        }
        override suspend fun deleteById(id: Long) {
            flow.value = flow.value.filterNot { it.id == id }
        }
    }

    private class FakeScheduledAlarmDao : ScheduledAlarmDao {
        private val flow = MutableStateFlow<List<ScheduledAlarmEntity>>(emptyList())
        override fun observeUpcoming(nowMillis: Long): Flow<List<ScheduledAlarmEntity>> =
            flow.map { list -> list.filter { it.instanceEndMillis >= nowMillis }.sortedBy { it.alarmTriggerMillis } }
        override suspend fun getAll(): List<ScheduledAlarmEntity> = flow.value
        override suspend fun getByKey(occurrenceKey: String): ScheduledAlarmEntity? =
            flow.value.firstOrNull { it.occurrenceKey == occurrenceKey }
        override suspend fun upsert(alarm: ScheduledAlarmEntity) {
            flow.value = flow.value.filterNot { it.occurrenceKey == alarm.occurrenceKey } + alarm
        }
        override suspend fun upsertAll(alarms: List<ScheduledAlarmEntity>) {
            alarms.forEach { upsert(it) }
        }
        override suspend fun updateStatus(occurrenceKey: String, status: AlarmStatus, snoozeUntilMillis: Long?) {
            flow.value = flow.value.map {
                if (it.occurrenceKey == occurrenceKey) it.copy(status = status, snoozeUntilMillis = snoozeUntilMillis) else it
            }
        }
        override suspend fun deleteByKey(occurrenceKey: String) {
            flow.value = flow.value.filterNot { it.occurrenceKey == occurrenceKey }
        }
        override suspend fun deleteByKeys(keys: List<String>) {
            val keySet = keys.toSet()
            flow.value = flow.value.filterNot { it.occurrenceKey in keySet }
        }
        override suspend fun pruneOlderThan(cutoffMillis: Long) {
            flow.value = flow.value.filterNot { it.instanceEndMillis < cutoffMillis && it.status != RINGING && it.status != SNOOZED }
        }
    }

    private class FakeSettingsRepository(initial: GlobalSettings) : SettingsRepository {
        private val flow = MutableStateFlow(initial)
        override val settingsFlow: Flow<GlobalSettings> = flow
        override suspend fun getSettings(): GlobalSettings = flow.value
        override suspend fun updateDefaultLeadTime(duration: Duration) { flow.value = flow.value.copy(defaultLeadTime = duration) }
        override suspend fun updateDefaultRingtone(uri: String?, title: String) { flow.value = flow.value.copy(defaultRingtoneUri = uri, defaultRingtoneTitle = title) }
        override suspend fun updateDefaultPreAlarmNotification(duration: Duration) { flow.value = flow.value.copy(defaultPreAlarmNotification = duration) }
        override suspend fun updateSnoozeDuration(duration: Duration) { flow.value = flow.value.copy(snoozeDuration = duration) }
        override suspend fun updateAutoSilenceDuration(duration: Duration) { flow.value = flow.value.copy(autoSilenceDuration = duration) }
        override suspend fun updateVibrateEnabled(enabled: Boolean) { flow.value = flow.value.copy(vibrateEnabled = enabled) }
        override suspend fun updateGradualVolumeEnabled(enabled: Boolean) { flow.value = flow.value.copy(gradualVolumeEnabled = enabled) }
        override suspend fun updateLookaheadWindow(duration: Duration) { flow.value = flow.value.copy(lookaheadWindow = duration) }
        override suspend fun updateSelectedCalendarIds(ids: Set<Long>?) { flow.value = flow.value.copy(selectedCalendarIds = ids) }
    }

    private class FakeAlarmScheduler : AlarmScheduler {
        var allowImmediatePreAlarm = true
        val scheduledAlarms = mutableListOf<ScheduledAlarmEntity>()
        val scheduledPreAlarms = mutableListOf<Pair<ScheduledAlarmEntity, Long>>()
        val immediatePreAlarms = mutableListOf<ScheduledAlarmEntity>()
        val cancelledAlarms = mutableListOf<ScheduledAlarmEntity>()

        override fun canScheduleExactAlarms(): Boolean = true
        override fun scheduleAlarm(alarm: ScheduledAlarmEntity) { scheduledAlarms.add(alarm) }
        override fun scheduleSnoozeAlarm(alarm: ScheduledAlarmEntity, snoozeTriggerMillis: Long) { scheduledAlarms.add(alarm) }
        override fun schedulePreAlarmNotification(alarm: ScheduledAlarmEntity, preAlarmTriggerMillis: Long) {
            scheduledPreAlarms.add(alarm to preAlarmTriggerMillis)
        }
        override fun showPreAlarmNow(alarm: ScheduledAlarmEntity): Boolean {
            if (!allowImmediatePreAlarm) return false
            immediatePreAlarms.add(alarm)
            return true
        }
        override fun cancelAllFor(alarm: ScheduledAlarmEntity) { cancelledAlarms.add(alarm) }
    }
}
