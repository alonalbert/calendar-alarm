package com.calendaralarm.alarm

import com.calendaralarm.alarm.AlarmExtras.ACTION_CANCEL_PRE_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_DISMISS_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_SNOOZE_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_SNOOZE_PRE_ALARM
import com.calendaralarm.data.db.AlarmStatus
import com.calendaralarm.data.db.AlarmStatus.CANCELLED_BY_USER
import com.calendaralarm.data.db.AlarmStatus.DISMISSED
import com.calendaralarm.data.db.AlarmStatus.PRE_ALARM_SHOWN
import com.calendaralarm.data.db.AlarmStatus.RINGING
import com.calendaralarm.data.db.AlarmStatus.SNOOZED
import com.calendaralarm.data.db.ScheduledAlarmDao
import com.calendaralarm.data.db.ScheduledAlarmEntity
import com.calendaralarm.data.settings.GlobalSettings
import com.calendaralarm.data.settings.SettingsRepository
import com.calendaralarm.domain.AlarmTimeCalculator
import com.calendaralarm.domain.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

class AlarmActionHandlerTest {

    private val baseNow = 1_700_000_000_000L

    @Test
    fun preAlarmSnoozeUsesGlobalSettingWhenNoOverride() = runTest {
        val alarmTrigger = baseNow + 10.minutes.inWholeMilliseconds
        val alarm = sampleAlarm(
            key = "1_trigger",
            alarmTriggerMillis = alarmTrigger,
            status = PRE_ALARM_SHOWN,
            snoozeDurationMinutes = null,
        )
        val h = createHarness(
            nowMillis = baseNow,
            settings = GlobalSettings(snoozeDuration = 7.minutes),
            alarms = listOf(alarm),
        )

        val result = h.handler.handleAction(ACTION_SNOOZE_PRE_ALARM, alarm.occurrenceKey)

        assertFalse(result.stopPlayback)
        assertEquals(listOf(alarm), h.scheduler.cancelledAlarms)
        val expectedSnoozeUntil = alarmTrigger + 7.minutes.inWholeMilliseconds
        val expectedSnoozedAlarm = alarm.copy(status = SNOOZED, snoozeUntilMillis = expectedSnoozeUntil)
        assertEquals(listOf(expectedSnoozedAlarm to expectedSnoozeUntil), h.scheduler.snoozedAlarms)
        val updated = h.dao.getByKey(alarm.occurrenceKey)!!
        assertEquals(SNOOZED, updated.status)
        assertEquals(expectedSnoozeUntil, updated.snoozeUntilMillis)
    }

    @Test
    fun preAlarmSnoozeUsesPerAlarmOverrideWhenPresent() = runTest {
        val alarmTrigger = baseNow + 10.minutes.inWholeMilliseconds
        val alarm = sampleAlarm(
            key = "2_override",
            alarmTriggerMillis = alarmTrigger,
            status = PRE_ALARM_SHOWN,
            snoozeDurationMinutes = 15,
        )
        val h = createHarness(
            nowMillis = baseNow,
            settings = GlobalSettings(snoozeDuration = 5.minutes),
            alarms = listOf(alarm),
        )

        val result = h.handler.handleAction(ACTION_SNOOZE_PRE_ALARM, alarm.occurrenceKey)

        assertFalse(result.stopPlayback)
        assertEquals(listOf(alarm), h.scheduler.cancelledAlarms)
        val expectedSnoozeUntil = alarmTrigger + 15.minutes.inWholeMilliseconds
        val expectedSnoozedAlarm = alarm.copy(status = SNOOZED, snoozeUntilMillis = expectedSnoozeUntil)
        assertEquals(listOf(expectedSnoozedAlarm to expectedSnoozeUntil), h.scheduler.snoozedAlarms)
        val updated = h.dao.getByKey(alarm.occurrenceKey)!!
        assertEquals(SNOOZED, updated.status)
        assertEquals(expectedSnoozeUntil, updated.snoozeUntilMillis)
    }

    @Test
    fun preAlarmSnoozeShowsUpdatedPreAlarmImmediatelyWhenRemainingTimeInWindow() = runTest {
        val alarmTrigger = baseNow + 8.minutes.inWholeMilliseconds
        val alarm = sampleAlarm(
            key = "pre_in_window",
            alarmTriggerMillis = alarmTrigger,
            status = PRE_ALARM_SHOWN,
            preAlarmWindowMinutes = 15,
        )
        val h = createHarness(
            nowMillis = baseNow,
            settings = GlobalSettings(snoozeDuration = 5.minutes),
            alarms = listOf(alarm),
        )

        h.handler.handleAction(ACTION_SNOOZE_PRE_ALARM, alarm.occurrenceKey)

        // Remaining time is 8m + 5m = 13m <= 15m pre-alarm window
        val expectedSnoozeUntil = alarmTrigger + 5.minutes.inWholeMilliseconds
        assertEquals(1, h.scheduler.immediatePreAlarms.size)
        assertEquals(expectedSnoozeUntil, h.scheduler.immediatePreAlarms.single().effectiveTriggerMillis)
        assertTrue(h.scheduler.scheduledPreAlarms.isEmpty())
    }

    @Test
    fun preAlarmSnoozeSchedulesFuturePreAlarmWhenRemainingTimeExceedsWindow() = runTest {
        val alarmTrigger = baseNow + 10.minutes.inWholeMilliseconds
        val alarm = sampleAlarm(
            key = "pre_outside_window",
            alarmTriggerMillis = alarmTrigger,
            status = PRE_ALARM_SHOWN,
            preAlarmWindowMinutes = 15,
        )
        val h = createHarness(
            nowMillis = baseNow,
            settings = GlobalSettings(snoozeDuration = 10.minutes),
            alarms = listOf(alarm),
        )

        h.handler.handleAction(ACTION_SNOOZE_PRE_ALARM, alarm.occurrenceKey)

        // Remaining time is 10m + 10m = 20m > 15m pre-alarm window -> schedule for snoozeUntil - 15m
        val expectedSnoozeUntil = alarmTrigger + 10.minutes.inWholeMilliseconds
        val expectedPreAlarmTrigger = expectedSnoozeUntil - 15.minutes.inWholeMilliseconds
        assertTrue(h.scheduler.immediatePreAlarms.isEmpty())
        assertEquals(1, h.scheduler.scheduledPreAlarms.size)
        assertEquals(expectedSnoozeUntil, h.scheduler.scheduledPreAlarms.single().first.effectiveTriggerMillis)
        assertEquals(expectedPreAlarmTrigger, h.scheduler.scheduledPreAlarms.single().second)
    }

    @Test
    fun preAlarmSnoozeCancelsNotificationWhenAlarmMissingFromDb() = runTest {
        val h = createHarness(nowMillis = baseNow)

        val result = h.handler.handleAction(
            action = ACTION_SNOOZE_PRE_ALARM,
            occurrenceKey = "missing",
            fallbackRequestCode = 42,
        )

        assertFalse(result.stopPlayback)
        assertEquals(listOf(42), h.scheduler.cancelledPreAlarmRequestCodes)
        assertTrue(h.scheduler.snoozedAlarms.isEmpty())
    }

    @Test
    fun ringingSnoozeUsesPerAlarmOverrideOrGlobalSetting() = runTest {
        val alarmWithOverride = sampleAlarm(
            key = "ring_override",
            alarmTriggerMillis = baseNow,
            status = RINGING,
            snoozeDurationMinutes = 12,
        )
        val alarmWithDefault = sampleAlarm(
            key = "ring_default",
            alarmTriggerMillis = baseNow,
            status = RINGING,
            snoozeDurationMinutes = null,
        )
        val h = createHarness(
            nowMillis = baseNow,
            settings = GlobalSettings(snoozeDuration = 5.minutes),
            alarms = listOf(alarmWithOverride, alarmWithDefault),
        )

        val overrideResult = h.handler.handleAction(ACTION_SNOOZE_ALARM, alarmWithOverride.occurrenceKey)
        val defaultResult = h.handler.handleAction(ACTION_SNOOZE_ALARM, alarmWithDefault.occurrenceKey)

        assertTrue(overrideResult.stopPlayback)
        assertTrue(defaultResult.stopPlayback)
        assertEquals(
            baseNow + 12.minutes.inWholeMilliseconds,
            h.dao.getByKey(alarmWithOverride.occurrenceKey)?.snoozeUntilMillis,
        )
        assertEquals(
            baseNow + 5.minutes.inWholeMilliseconds,
            h.dao.getByKey(alarmWithDefault.occurrenceKey)?.snoozeUntilMillis,
        )
    }

    @Test
    fun ringingSnoozeShowsUpdatedPreAlarmImmediatelyWhenWithinWindow() = runTest {
        val alarm = sampleAlarm(
            key = "ring_in_window",
            alarmTriggerMillis = baseNow,
            status = RINGING,
            preAlarmWindowMinutes = 15,
        )
        val h = createHarness(
            nowMillis = baseNow,
            settings = GlobalSettings(snoozeDuration = 5.minutes),
            alarms = listOf(alarm),
        )

        val result = h.handler.handleAction(ACTION_SNOOZE_ALARM, alarm.occurrenceKey)

        assertTrue(result.stopPlayback)
        val expectedSnoozeUntil = baseNow + 5.minutes.inWholeMilliseconds
        assertEquals(1, h.scheduler.immediatePreAlarms.size)
        assertEquals(expectedSnoozeUntil, h.scheduler.immediatePreAlarms.single().effectiveTriggerMillis)
        assertTrue(h.scheduler.scheduledPreAlarms.isEmpty())
    }

    @Test
    fun ringingSnoozeSchedulesFuturePreAlarmWhenExceedingWindow() = runTest {
        val alarm = sampleAlarm(
            key = "ring_outside_window",
            alarmTriggerMillis = baseNow,
            status = RINGING,
            preAlarmWindowMinutes = 5,
        )
        val h = createHarness(
            nowMillis = baseNow,
            settings = GlobalSettings(snoozeDuration = 15.minutes),
            alarms = listOf(alarm),
        )

        val result = h.handler.handleAction(ACTION_SNOOZE_ALARM, alarm.occurrenceKey)

        assertTrue(result.stopPlayback)
        val expectedSnoozeUntil = baseNow + 15.minutes.inWholeMilliseconds
        val expectedPreAlarmTrigger = baseNow + 10.minutes.inWholeMilliseconds
        assertTrue(h.scheduler.immediatePreAlarms.isEmpty())
        assertEquals(1, h.scheduler.scheduledPreAlarms.size)
        assertEquals(expectedSnoozeUntil, h.scheduler.scheduledPreAlarms.single().first.effectiveTriggerMillis)
        assertEquals(expectedPreAlarmTrigger, h.scheduler.scheduledPreAlarms.single().second)
    }

    @Test
    fun snoozeDoesNotShowOrSchedulePreAlarmWhenPreAlarmDisabled() = runTest {
        val alarm = sampleAlarm(
            key = "ring_no_pre_alarm",
            alarmTriggerMillis = baseNow,
            status = RINGING,
            preAlarmWindowMinutes = null,
        )
        val h = createHarness(
            nowMillis = baseNow,
            settings = GlobalSettings(snoozeDuration = 5.minutes),
            alarms = listOf(alarm),
        )

        h.handler.handleAction(ACTION_SNOOZE_ALARM, alarm.occurrenceKey)

        assertTrue(h.scheduler.immediatePreAlarms.isEmpty())
        assertTrue(h.scheduler.scheduledPreAlarms.isEmpty())
    }

    @Test
    fun repeatedPreAlarmSnoozeUpdatesTimeAndShowsPreAlarmWhenStillInWindow() = runTest {
        val originalTrigger = baseNow - 5.minutes.inWholeMilliseconds
        val firstSnoozeUntil = baseNow + 5.minutes.inWholeMilliseconds
        val alarm = sampleAlarm(
            key = "repeated_snooze",
            alarmTriggerMillis = originalTrigger,
            status = SNOOZED,
            snoozeUntilMillis = firstSnoozeUntil,
            preAlarmWindowMinutes = 15,
        )
        val h = createHarness(
            nowMillis = baseNow,
            settings = GlobalSettings(snoozeDuration = 5.minutes),
            alarms = listOf(alarm),
        )

        h.handler.handleAction(ACTION_SNOOZE_PRE_ALARM, alarm.occurrenceKey)

        val expectedSecondSnooze = firstSnoozeUntil + 5.minutes.inWholeMilliseconds
        assertEquals(1, h.scheduler.immediatePreAlarms.size)
        assertEquals(expectedSecondSnooze, h.scheduler.immediatePreAlarms.single().effectiveTriggerMillis)
        assertTrue(h.scheduler.scheduledPreAlarms.isEmpty())
    }

    @Test
    fun cancelPreAlarmAndDismissUpdateStatusAndStopPlaybackAppropriately() = runTest {
        val preAlarm = sampleAlarm("pre", baseNow + 10.minutes.inWholeMilliseconds, PRE_ALARM_SHOWN)
        val ringing = sampleAlarm("ring", baseNow, RINGING)
        val h = createHarness(nowMillis = baseNow, alarms = listOf(preAlarm, ringing))

        val cancelResult = h.handler.handleAction(ACTION_CANCEL_PRE_ALARM, preAlarm.occurrenceKey)
        val dismissResult = h.handler.handleAction(ACTION_DISMISS_ALARM, ringing.occurrenceKey)

        assertFalse(cancelResult.stopPlayback)
        assertTrue(dismissResult.stopPlayback)
        assertEquals(CANCELLED_BY_USER, h.dao.getByKey(preAlarm.occurrenceKey)?.status)
        assertEquals(DISMISSED, h.dao.getByKey(ringing.occurrenceKey)?.status)
    }

    private fun sampleAlarm(
        key: String,
        alarmTriggerMillis: Long,
        status: AlarmStatus,
        snoozeDurationMinutes: Int? = null,
        snoozeUntilMillis: Long? = null,
        preAlarmWindowMinutes: Int? = 15,
    ) = ScheduledAlarmEntity(
        occurrenceKey = key,
        eventId = 1L,
        eventTitle = "Test Event",
        instanceStartMillis = alarmTriggerMillis + 10.minutes.inWholeMilliseconds,
        instanceEndMillis = alarmTriggerMillis + 40.minutes.inWholeMilliseconds,
        isRecurring = false,
        matchedRuleName = "Rule",
        leadTimeMinutes = 10,
        alarmTriggerMillis = alarmTriggerMillis,
        snoozeUntilMillis = snoozeUntilMillis,
        preAlarmTriggerMillis = preAlarmWindowMinutes?.let { alarmTriggerMillis - it.minutes.inWholeMilliseconds },
        ringtoneUri = null,
        status = status,
        requestCode = 100,
        snoozeDurationMinutes = snoozeDurationMinutes,
    )

    private fun createHarness(
        nowMillis: Long,
        settings: GlobalSettings = GlobalSettings(),
        alarms: List<ScheduledAlarmEntity> = emptyList(),
    ): Harness {
        val dao = FakeScheduledAlarmDao(alarms)
        val scheduler = FakeAlarmScheduler()
        val settingsRepo = FakeSettingsRepository(settings)
        val handler = AlarmActionHandler(
            scheduledAlarmDao = dao,
            alarmScheduler = scheduler,
            settingsRepository = settingsRepo,
            timeCalculator = AlarmTimeCalculator(),
            clock = Clock { nowMillis },
        )
        return Harness(handler, dao, scheduler)
    }

    private data class Harness(
        val handler: AlarmActionHandler,
        val dao: FakeScheduledAlarmDao,
        val scheduler: FakeAlarmScheduler,
    )

    private class FakeScheduledAlarmDao(initial: List<ScheduledAlarmEntity>) : ScheduledAlarmDao {
        private val flow = MutableStateFlow(initial)
        override fun observeUpcoming(nowMillis: Long): Flow<List<ScheduledAlarmEntity>> = flow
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
        override suspend fun pruneOlderThan(cutoffMillis: Long) {}
    }

    private class FakeSettingsRepository(initial: GlobalSettings) : SettingsRepository {
        private val flow = MutableStateFlow(initial)
        override val settingsFlow: Flow<GlobalSettings> = flow
        override suspend fun getSettings(): GlobalSettings = flow.value
        override suspend fun updateDefaultLeadTime(duration: Duration) {}
        override suspend fun updateDefaultRingtone(uri: String?, title: String) {}
        override suspend fun updateDefaultPreAlarmNotification(duration: Duration) {}
        override suspend fun updateSnoozeDuration(duration: Duration) {}
        override suspend fun updateAutoSilenceDuration(duration: Duration) {}
        override suspend fun updateVibrateEnabled(enabled: Boolean) {}
        override suspend fun updateGradualVolumeEnabled(enabled: Boolean) {}
        override suspend fun updateLookaheadWindow(duration: Duration) {}
        override suspend fun updateSelectedCalendarIds(ids: Set<Long>?) {}
    }

    private class FakeAlarmScheduler : AlarmScheduler {
        val snoozedAlarms = mutableListOf<Pair<ScheduledAlarmEntity, Long>>()
        val scheduledPreAlarms = mutableListOf<Pair<ScheduledAlarmEntity, Long>>()
        val immediatePreAlarms = mutableListOf<ScheduledAlarmEntity>()
        val cancelledAlarms = mutableListOf<ScheduledAlarmEntity>()
        val cancelledPreAlarmRequestCodes = mutableListOf<Int>()

        override fun canScheduleExactAlarms(): Boolean = true
        override fun scheduleAlarm(alarm: ScheduledAlarmEntity) {}
        override fun scheduleSnoozeAlarm(alarm: ScheduledAlarmEntity, snoozeTriggerMillis: Long) {
            snoozedAlarms.add(alarm to snoozeTriggerMillis)
        }
        override fun schedulePreAlarmNotification(alarm: ScheduledAlarmEntity, preAlarmTriggerMillis: Long) {
            scheduledPreAlarms.add(alarm to preAlarmTriggerMillis)
        }
        override fun showPreAlarmNow(alarm: ScheduledAlarmEntity): Boolean {
            immediatePreAlarms.add(alarm)
            return true
        }
        override fun cancelPreAlarmNotification(requestCode: Int) {
            cancelledPreAlarmRequestCodes.add(requestCode)
        }
        override fun cancelAllFor(alarm: ScheduledAlarmEntity) {
            cancelledAlarms.add(alarm)
        }
    }
}
