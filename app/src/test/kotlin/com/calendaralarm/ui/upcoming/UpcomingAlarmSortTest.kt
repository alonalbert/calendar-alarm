package com.calendaralarm.ui.upcoming

import com.calendaralarm.data.db.AlarmStatus
import com.calendaralarm.data.db.AlarmStatus.CANCELLED_BY_USER
import com.calendaralarm.data.db.AlarmStatus.DISMISSED
import com.calendaralarm.data.db.AlarmStatus.PRE_ALARM_SHOWN
import com.calendaralarm.data.db.AlarmStatus.RINGING
import com.calendaralarm.data.db.AlarmStatus.SCHEDULED
import com.calendaralarm.data.db.AlarmStatus.SNOOZED
import com.calendaralarm.data.db.ScheduledAlarmEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class UpcomingAlarmSortTest {

    private val baseTime = 1_700_000_000_000L

    @Test
    fun excludesAlreadyTriggeredAndDismissedAlarms() {
        val alarms = listOf(
            alarm(
                key = "dismissed",
                eventStartMillis = baseTime + 1.hours.inWholeMilliseconds,
                alarmTriggerMillis = baseTime - 5.minutes.inWholeMilliseconds,
                status = DISMISSED,
            ),
            alarm(
                key = "dismissed-future-trigger",
                eventStartMillis = baseTime + 1.hours.inWholeMilliseconds,
                alarmTriggerMillis = baseTime + 10.minutes.inWholeMilliseconds,
                status = DISMISSED,
            ),
            alarm(
                key = "ringing",
                eventStartMillis = baseTime + 10.minutes.inWholeMilliseconds,
                alarmTriggerMillis = baseTime - 1.minutes.inWholeMilliseconds,
                status = RINGING,
            ),
            alarm(
                key = "past-scheduled",
                eventStartMillis = baseTime + 15.minutes.inWholeMilliseconds,
                alarmTriggerMillis = baseTime,
                status = SCHEDULED,
            ),
            alarm(
                key = "past-cancelled",
                eventStartMillis = baseTime + 15.minutes.inWholeMilliseconds,
                alarmTriggerMillis = baseTime - 2.minutes.inWholeMilliseconds,
                status = CANCELLED_BY_USER,
            ),
            alarm(
                key = "past-snoozed",
                eventStartMillis = baseTime + 15.minutes.inWholeMilliseconds,
                alarmTriggerMillis = baseTime - 10.minutes.inWholeMilliseconds,
                snoozeUntilMillis = baseTime,
                status = SNOOZED,
            ),
            alarm(
                key = "future-snoozed",
                eventStartMillis = baseTime + 20.minutes.inWholeMilliseconds,
                alarmTriggerMillis = baseTime - 5.minutes.inWholeMilliseconds,
                snoozeUntilMillis = baseTime + 5.minutes.inWholeMilliseconds,
                status = SNOOZED,
            ),
            alarm(
                key = "future-pre-alarm",
                eventStartMillis = baseTime + 30.minutes.inWholeMilliseconds,
                alarmTriggerMillis = baseTime + 15.minutes.inWholeMilliseconds,
                status = PRE_ALARM_SHOWN,
            ),
            alarm(
                key = "future-cancelled",
                eventStartMillis = baseTime + 40.minutes.inWholeMilliseconds,
                alarmTriggerMillis = baseTime + 25.minutes.inWholeMilliseconds,
                status = CANCELLED_BY_USER,
            ),
            alarm(
                key = "future-scheduled",
                eventStartMillis = baseTime + 50.minutes.inWholeMilliseconds,
                alarmTriggerMillis = baseTime + 35.minutes.inWholeMilliseconds,
                status = SCHEDULED,
            ),
        )

        val result = UpcomingViewModel.filterAndSortUpcomingAlarms(alarms, nowMillis = baseTime)

        assertEquals(
            listOf("future-snoozed", "future-pre-alarm", "future-cancelled", "future-scheduled"),
            result.map { it.occurrenceKey },
        )
    }

    @Test
    fun sortsByActivationTimeSoonestFirst() {
        val alarms = listOf(
            alarm(
                key = "late",
                eventStartMillis = baseTime + 3.hours.inWholeMilliseconds,
                alarmTriggerMillis = baseTime + 2.hours.inWholeMilliseconds,
            ),
            alarm(
                key = "soonest",
                eventStartMillis = baseTime + 1.hours.inWholeMilliseconds,
                alarmTriggerMillis = baseTime + 30.minutes.inWholeMilliseconds,
            ),
            alarm(
                key = "middle",
                eventStartMillis = baseTime + 2.hours.inWholeMilliseconds,
                alarmTriggerMillis = baseTime + 1.hours.inWholeMilliseconds,
            ),
        )

        val sorted = UpcomingViewModel.filterAndSortUpcomingAlarms(alarms, nowMillis = baseTime)

        assertEquals(listOf("soonest", "middle", "late"), sorted.map { it.occurrenceKey })
    }

    @Test
    fun sortsByActivationTimeRatherThanEventStartTime() {
        val earlierEventLaterAlarm = alarm(
            key = "earlier-event",
            eventStartMillis = baseTime + 1.hours.inWholeMilliseconds,
            alarmTriggerMillis = baseTime + 55.minutes.inWholeMilliseconds,
        )
        val laterEventEarlierAlarm = alarm(
            key = "later-event",
            eventStartMillis = baseTime + 2.hours.inWholeMilliseconds,
            alarmTriggerMillis = baseTime + 30.minutes.inWholeMilliseconds,
        )

        val sorted = UpcomingViewModel.filterAndSortUpcomingAlarms(
            listOf(earlierEventLaterAlarm, laterEventEarlierAlarm),
            nowMillis = baseTime,
        )

        assertEquals(listOf("later-event", "earlier-event"), sorted.map { it.occurrenceKey })
    }

    @Test
    fun ordersSnoozedAlarmBySnoozeUntilMillis() {
        val snoozedPastNext = alarm(
            key = "snoozed",
            eventStartMillis = baseTime + 20.minutes.inWholeMilliseconds,
            alarmTriggerMillis = baseTime - 10.minutes.inWholeMilliseconds,
            snoozeUntilMillis = baseTime + 45.minutes.inWholeMilliseconds,
            status = SNOOZED,
        )
        val earlierScheduled = alarm(
            key = "scheduled-earlier",
            eventStartMillis = baseTime + 40.minutes.inWholeMilliseconds,
            alarmTriggerMillis = baseTime + 30.minutes.inWholeMilliseconds,
            status = SCHEDULED,
        )
        val laterScheduled = alarm(
            key = "scheduled-later",
            eventStartMillis = baseTime + 70.minutes.inWholeMilliseconds,
            alarmTriggerMillis = baseTime + 60.minutes.inWholeMilliseconds,
            status = SCHEDULED,
        )

        val sorted = UpcomingViewModel.filterAndSortUpcomingAlarms(
            listOf(laterScheduled, snoozedPastNext, earlierScheduled),
            nowMillis = baseTime,
        )

        assertEquals(
            listOf("scheduled-earlier", "snoozed", "scheduled-later"),
            sorted.map { it.occurrenceKey },
        )
    }

    @Test
    fun breaksTiesByEventStartTimeThenOccurrenceKey() {
        val trigger = baseTime + 30.minutes.inWholeMilliseconds
        val alarms = listOf(
            alarm(
                key = "b",
                eventStartMillis = baseTime + 45.minutes.inWholeMilliseconds,
                alarmTriggerMillis = trigger,
                status = CANCELLED_BY_USER,
            ),
            alarm(
                key = "a",
                eventStartMillis = baseTime + 45.minutes.inWholeMilliseconds,
                alarmTriggerMillis = trigger,
                status = SCHEDULED,
            ),
            alarm(
                key = "earliest-event",
                eventStartMillis = baseTime + 35.minutes.inWholeMilliseconds,
                alarmTriggerMillis = trigger,
                status = PRE_ALARM_SHOWN,
            ),
        )

        val sorted = UpcomingViewModel.filterAndSortUpcomingAlarms(alarms, nowMillis = baseTime)

        assertEquals(listOf("earliest-event", "a", "b"), sorted.map { it.occurrenceKey })
    }

    private fun alarm(
        key: String,
        eventStartMillis: Long,
        alarmTriggerMillis: Long,
        snoozeUntilMillis: Long? = null,
        status: AlarmStatus = SCHEDULED,
    ): ScheduledAlarmEntity = ScheduledAlarmEntity(
        occurrenceKey = key,
        eventId = 1L,
        eventTitle = "Event $key",
        instanceStartMillis = eventStartMillis,
        instanceEndMillis = eventStartMillis + 30.minutes.inWholeMilliseconds,
        isRecurring = false,
        matchedRuleName = "Rule",
        leadTimeMinutes = ((eventStartMillis - alarmTriggerMillis) / 60_000L).toInt(),
        alarmTriggerMillis = alarmTriggerMillis,
        snoozeUntilMillis = snoozeUntilMillis,
        preAlarmTriggerMillis = null,
        ringtoneUri = null,
        status = status,
        requestCode = key.hashCode(),
    )
}
