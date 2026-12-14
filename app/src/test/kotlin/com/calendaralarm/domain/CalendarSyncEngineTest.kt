package com.calendaralarm.domain

import com.calendaralarm.alarm.AlarmScheduler
import com.calendaralarm.alarm.RingtoneResolver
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
import org.junit.Assert.assertNull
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
        ringtones: Map<String, String> = mapOf(
            "blue moon" to "content://alarm/blue_moon",
        ),
    ): TestHarness {
        val calendarRepo = FakeCalendarRepository()
        val ruleDao = FakeAlarmRuleDao()
        val alarmDao = FakeScheduledAlarmDao()
        val settingsRepo = FakeSettingsRepository(settings)
        val scheduler = FakeAlarmScheduler()
        val ringtoneResolver = FakeRingtoneResolver(ringtones)
        val engine = CalendarSyncEngine(
            calendarRepository = calendarRepo,
            ruleDao = ruleDao,
            scheduledAlarmDao = alarmDao,
            settingsRepository = settingsRepo,
            eventFilter = EventFilter(),
            ruleMatcher = RuleMatcher(),
            descriptionAlarmParser = DescriptionAlarmParser(),
            ringtoneResolver = ringtoneResolver,
            timeCalculator = AlarmTimeCalculator(),
            alarmScheduler = scheduler,
            clock = Clock { nowMillis },
        )
        return TestHarness(
            engine = engine,
            calendarRepo = calendarRepo,
            ruleDao = ruleDao,
            alarmDao = alarmDao,
            scheduler = scheduler,
        )
    }

    @Test
    fun ignoresAllDayAndRsvpNoEventsEvenWhenTitleMatchesRule() = runTest {
        val h = createHarness()
        h.ruleDao.upsert(AlarmRuleEntity(id = 1, pattern = "Standup", matchType = CONTAINS))

        h.calendarRepo.instances = listOf(
            CalendarEventInstance(1, "Daily Standup", baseNow + 2.hours.inWholeMilliseconds, baseNow + 3.hours.inWholeMilliseconds, isAllDay = true, isDeclined = false, isCancelled = false, isRecurring = false),
            CalendarEventInstance(2, "Daily Standup", baseNow + 2.hours.inWholeMilliseconds, baseNow + 3.hours.inWholeMilliseconds, isAllDay = false, isDeclined = true, isCancelled = false, isRecurring = false),
            CalendarEventInstance(3, "Daily Standup", baseNow + 2.hours.inWholeMilliseconds, baseNow + 3.hours.inWholeMilliseconds, isAllDay = false, isDeclined = false, isCancelled = false, isRecurring = false),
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
            CalendarEventInstance(10, "Team Standup", baseNow + 2.hours.inWholeMilliseconds, baseNow + 3.hours.inWholeMilliseconds, false, false, false, isRecurring = true),
            CalendarEventInstance(10, "Team Standup", baseNow + (1.days + 2.hours).inWholeMilliseconds, baseNow + (1.days + 3.hours).inWholeMilliseconds, false, false, false, isRecurring = true),
            CalendarEventInstance(10, "Team Standup", baseNow + (2.days + 2.hours).inWholeMilliseconds, baseNow + (2.days + 3.hours).inWholeMilliseconds, false, false, false, isRecurring = true),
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
            CalendarEventInstance(50, "Flight to NYC", originalStart, originalStart + 3.hours.inWholeMilliseconds, false, false, false, false),
        )
        h.engine.sync()
        assertEquals(1, h.alarmDao.getAll().size)
        assertEquals("content://alarm/loud", h.alarmDao.getAll().first().ringtoneUri)

        // Event moves 2 hours later -> old cancelled, new scheduled
        val movedStart = baseNow + 6.hours.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(50, "Flight to NYC", movedStart, movedStart + 3.hours.inWholeMilliseconds, false, false, false, false),
        )
        val moveResult = h.engine.sync()
        assertEquals(1, moveResult.cancelledCount)
        assertEquals(1, moveResult.scheduledCount)
        assertEquals(1, h.alarmDao.getAll().size)
        assertEquals(movedStart - 60.minutes.inWholeMilliseconds, h.alarmDao.getAll().first().alarmTriggerMillis)

        // User RSVPs NO -> alarm is cancelled and removed
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(50, "Flight to NYC", movedStart, movedStart + 3.hours.inWholeMilliseconds, false, isDeclined = true, isCancelled = false, isRecurring = false),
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
            CalendarEventInstance(7, "Standup", eventStart, eventStart + 1.hours.inWholeMilliseconds, false, false, false, false),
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
            CalendarEventInstance(7, "Standup", newStart, newStart + 1.hours.inWholeMilliseconds, false, false, false, false),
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
            CalendarEventInstance(99, "Quick Sync", eventStart, eventStart + 30.minutes.inWholeMilliseconds, false, false, false, false),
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
            CalendarEventInstance(100, "Quick Sync", eventStart, eventStart + 30.minutes.inWholeMilliseconds, false, false, false, false),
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

    @Test
    fun ownedEventWithBareAlarmDescriptionSchedulesWithGlobalDefaults() = runTest {
        val h = createHarness()
        val eventStart = baseNow + 3.hours.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(
                eventId = 201,
                title = "Dentist Appointment",
                startMillis = eventStart,
                endMillis = eventStart + 1.hours.inWholeMilliseconds,
                isAllDay = false,
                isDeclined = false,
                isCancelled = false,
                isRecurring = false,
                description = "Bring insurance card\nAlarm",
                isOwnedByUser = true,
            ),
        )

        val result = h.engine.sync()

        assertEquals(1, result.scheduledCount)
        val alarm = h.alarmDao.getAll().single()
        assertEquals(CalendarSyncEngine.DESCRIPTION_SOURCE_NAME, alarm.matchedRuleName)
        assertEquals(10, alarm.leadTimeMinutes)
        assertEquals(eventStart - 10.minutes.inWholeMilliseconds, alarm.alarmTriggerMillis)
        assertEquals(eventStart - 25.minutes.inWholeMilliseconds, alarm.preAlarmTriggerMillis)
        assertEquals("content://alarm/default", alarm.ringtoneUri)
    }

    @Test
    fun ownedEventWithDescriptionOverridesAppliesLeadNotificationAndRingtone() = runTest {
        val h = createHarness()
        val eventStart = baseNow + 4.hours.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(
                eventId = 202,
                title = "Early Flight",
                startMillis = eventStart,
                endMillis = eventStart + 2.hours.inWholeMilliseconds,
                isAllDay = false,
                isDeclined = false,
                isCancelled = false,
                isRecurring = false,
                description = "Alarm 5m Notification 1h Ringtone Blue Moon",
                isOwnedByUser = true,
            ),
        )

        val result = h.engine.sync()

        assertEquals(1, result.scheduledCount)
        val alarm = h.alarmDao.getAll().single()
        assertEquals(CalendarSyncEngine.DESCRIPTION_SOURCE_NAME, alarm.matchedRuleName)
        assertEquals(5, alarm.leadTimeMinutes)
        assertEquals(eventStart - 5.minutes.inWholeMilliseconds, alarm.alarmTriggerMillis)
        assertEquals(eventStart - 65.minutes.inWholeMilliseconds, alarm.preAlarmTriggerMillis)
        assertEquals("content://alarm/blue_moon", alarm.ringtoneUri)
    }

    @Test
    fun ownedEventDescriptionCanDisablePreAlarmAndFallsBackOnUnknownRingtone() = runTest {
        val h = createHarness()
        val eventStart = baseNow + 3.hours.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(
                eventId = 203,
                title = "Quick Reminder",
                startMillis = eventStart,
                endMillis = eventStart + 30.minutes.inWholeMilliseconds,
                isAllDay = false,
                isDeclined = false,
                isCancelled = false,
                isRecurring = false,
                description = "Alarm 15m notify off ringtone Unknown Tone",
                isOwnedByUser = true,
            ),
        )

        h.engine.sync()

        val alarm = h.alarmDao.getAll().single()
        assertEquals(15, alarm.leadTimeMinutes)
        assertNull(alarm.preAlarmTriggerMillis)
        assertEquals("content://alarm/default", alarm.ringtoneUri)
    }

    @Test
    fun nonOwnedEventWithAlarmDescriptionIsIgnoredUnlessRuleMatches() = runTest {
        val h = createHarness()
        val eventStart = baseNow + 3.hours.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(
                eventId = 204,
                title = "Coworker Meeting",
                startMillis = eventStart,
                endMillis = eventStart + 1.hours.inWholeMilliseconds,
                isAllDay = false,
                isDeclined = false,
                isCancelled = false,
                isRecurring = false,
                description = "Alarm 5m",
                isOwnedByUser = false,
            ),
        )

        val result = h.engine.sync()

        assertEquals(0, result.scheduledCount)
        assertTrue(h.alarmDao.getAll().isEmpty())
    }

    @Test
    fun explicitAlarmDescriptionOnOwnedEventOverridesMatchingRule() = runTest {
        val h = createHarness()
        h.ruleDao.upsert(
            AlarmRuleEntity(
                id = 1,
                name = "Standup Rule",
                pattern = "Standup",
                leadTimeMinutes = 30,
                ringtoneUri = "content://alarm/rule_tone",
                preAlarmNotificationMinutes = 20,
            ),
        )

        val eventStart = baseNow + 4.hours.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(
                eventId = 205,
                title = "Daily Standup",
                startMillis = eventStart,
                endMillis = eventStart + 30.minutes.inWholeMilliseconds,
                isAllDay = false,
                isDeclined = false,
                isCancelled = false,
                isRecurring = false,
                description = "Alarm 5m Notification 1h Ringtone Blue Moon",
                isOwnedByUser = true,
            ),
        )

        h.engine.sync()

        val alarm = h.alarmDao.getAll().single()
        assertEquals(CalendarSyncEngine.DESCRIPTION_SOURCE_NAME, alarm.matchedRuleName)
        assertEquals(5, alarm.leadTimeMinutes)
        assertEquals(eventStart - 5.minutes.inWholeMilliseconds, alarm.alarmTriggerMillis)
        assertEquals(eventStart - 65.minutes.inWholeMilliseconds, alarm.preAlarmTriggerMillis)
        assertEquals("content://alarm/blue_moon", alarm.ringtoneUri)
    }

    @Test
    fun removingAlarmLineFromDescriptionCancelsAlarmOnNextSync() = runTest {
        val h = createHarness()
        val eventStart = baseNow + 3.hours.inWholeMilliseconds
        val event = CalendarEventInstance(
            eventId = 206,
            title = "Personal Errand",
            startMillis = eventStart,
            endMillis = eventStart + 1.hours.inWholeMilliseconds,
            isAllDay = false,
            isDeclined = false,
            isCancelled = false,
            isRecurring = false,
            description = "Alarm 5m",
            isOwnedByUser = true,
        )
        h.calendarRepo.instances = listOf(event)
        h.engine.sync()
        assertEquals(1, h.alarmDao.getAll().size)

        h.calendarRepo.instances = listOf(event.copy(description = "No longer needs an alarm"))
        val result = h.engine.sync()
        assertEquals(1, result.cancelledCount)
        assertTrue(h.alarmDao.getAll().isEmpty())
    }

    @Test
    fun propagatesSnoozeOverrideFromRuleAndDescription() = runTest {
        val h = createHarness()
        h.ruleDao.upsert(
            AlarmRuleEntity(
                id = 1,
                pattern = "Standup",
                snoozeDurationMinutes = 12,
            ),
        )
        val eventStart = baseNow + 3.hours.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(
                eventId = 301,
                title = "Daily Standup",
                startMillis = eventStart,
                endMillis = eventStart + 30.minutes.inWholeMilliseconds,
                isAllDay = false,
                isDeclined = false,
                isCancelled = false,
                isRecurring = false,
            ),
            CalendarEventInstance(
                eventId = 302,
                title = "Personal Task",
                startMillis = eventStart,
                endMillis = eventStart + 30.minutes.inWholeMilliseconds,
                isAllDay = false,
                isDeclined = false,
                isCancelled = false,
                isRecurring = false,
                description = "Alarm 5m Snooze 20m",
                isOwnedByUser = true,
            ),
        )

        h.engine.sync()

        val byEventId = h.alarmDao.getAll().associateBy { it.eventId }
        assertEquals(12, byEventId[301L]?.snoozeDurationMinutes)
        assertEquals(20, byEventId[302L]?.snoozeDurationMinutes)
    }

    @Test
    fun reschedulesFutureSnoozePreAlarmOnSync() = runTest {
        val h = createHarness()
        h.ruleDao.upsert(AlarmRuleEntity(id = 1, pattern = "Standup"))

        val eventStart = baseNow + 20.minutes.inWholeMilliseconds
        h.calendarRepo.instances = listOf(
            CalendarEventInstance(401, "Daily Standup", eventStart, eventStart + 30.minutes.inWholeMilliseconds, false, false, false, false),
        )
        h.engine.sync()

        val key = "401_$eventStart"
        val snoozeUntil = baseNow + 30.minutes.inWholeMilliseconds
        h.alarmDao.updateStatus(key, SNOOZED, snoozeUntilMillis = snoozeUntil)
        h.scheduler.scheduledAlarms.clear()
        h.scheduler.scheduledPreAlarms.clear()

        h.engine.sync()

        assertEquals(1, h.scheduler.scheduledAlarms.size)
        assertEquals(1, h.scheduler.scheduledPreAlarms.size)
        assertEquals(snoozeUntil - 15.minutes.inWholeMilliseconds, h.scheduler.scheduledPreAlarms.single().second)
    }

    private data class TestHarness(
        val engine: CalendarSyncEngine,
        val calendarRepo: FakeCalendarRepository,
        val ruleDao: FakeAlarmRuleDao,
        val alarmDao: FakeScheduledAlarmDao,
        val scheduler: FakeAlarmScheduler,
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
        override suspend fun getEnabledOrdered(): List<AlarmRuleEntity> =
            flow.value.filter { it.enabled }.sortedWith(compareBy({ it.priority }, { it.id }))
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
        override suspend fun updateStatus(occurrenceKey: String, status: AlarmStatus, snoozeUntilMillis: Long?) {
            flow.value = flow.value.map {
                if (it.occurrenceKey == occurrenceKey) it.copy(status = status, snoozeUntilMillis = snoozeUntilMillis) else it
            }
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
        val cancelledPreAlarmRequestCodes = mutableListOf<Int>()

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
        override fun cancelPreAlarmNotification(requestCode: Int) {
            cancelledPreAlarmRequestCodes.add(requestCode)
        }
        override fun cancelAllFor(alarm: ScheduledAlarmEntity) { cancelledAlarms.add(alarm) }
    }

    private class FakeRingtoneResolver(
        private val ringtones: Map<String, String>,
    ) : RingtoneResolver {
        override fun resolveByName(name: String): String? = ringtones[name.trim().lowercase()]
    }
}
