package com.calendaralarm.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

class AlarmTimeCalculatorTest {

    private val calculator = AlarmTimeCalculator()

    @Test
    fun computesAlarmAndPreAlarmTimesAccurately() {
        val eventStart = 10_000_000L
        val times = calculator.compute(
            eventStartMillis = eventStart,
            leadTime = 10.minutes,
            preAlarmNotification = 15.minutes,
        )

        assertEquals(eventStart - 10.minutes.inWholeMilliseconds, times.alarmTriggerMillis)
        assertEquals(eventStart - 25.minutes.inWholeMilliseconds, times.preAlarmTriggerMillis)
    }

    @Test
    fun zeroPreAlarmDisablesPreAlarmTime() {
        val eventStart = 10_000_000L
        val times = calculator.compute(
            eventStartMillis = eventStart,
            leadTime = 5.minutes,
            preAlarmNotification = Duration.ZERO,
        )

        assertEquals(eventStart - 5.minutes.inWholeMilliseconds, times.alarmTriggerMillis)
        assertNull(times.preAlarmTriggerMillis)
    }

    @Test
    fun detectsImmediatePreAlarmWindow() {
        val alarmTrigger = 20_000_000L
        val preAlarmTrigger = alarmTrigger - 15.minutes.inWholeMilliseconds

        assertFalse(calculator.shouldShowPreAlarmImmediately(preAlarmTrigger - 1, alarmTrigger, preAlarmTrigger))
        assertTrue(calculator.shouldShowPreAlarmImmediately(preAlarmTrigger, alarmTrigger, preAlarmTrigger))
        assertTrue(calculator.shouldShowPreAlarmImmediately(alarmTrigger - 1.minutes.inWholeMilliseconds, alarmTrigger, preAlarmTrigger))
        assertFalse(calculator.shouldShowPreAlarmImmediately(alarmTrigger, alarmTrigger, preAlarmTrigger))
        assertFalse(calculator.shouldShowPreAlarmImmediately(alarmTrigger - 1.minutes.inWholeMilliseconds, alarmTrigger, null))
    }

    @Test
    fun computesSnoozeTriggerAndStablePositiveRequestCodes() {
        val now = 5_000_000L
        assertEquals(now + 5.minutes.inWholeMilliseconds, calculator.computeSnoozeTrigger(now, 5.minutes))

        val codeA = calculator.requestCodeFor("42_1700000000000")
        val codeB = calculator.requestCodeFor("42_1700000000000")
        assertEquals(codeA, codeB)
        assertTrue(codeA > 0)
    }

    @Test
    fun resolvesSnoozeDurationOverrideOrDefault() {
        assertEquals(10.minutes, calculator.resolveSnoozeDuration(10.minutes, 5.minutes))
        assertEquals(5.minutes, calculator.resolveSnoozeDuration(null, 5.minutes))
        assertEquals(1.minutes, calculator.resolveSnoozeDuration(Duration.ZERO, 5.minutes))
    }

    @Test
    fun computesPreAlarmSnoozeFromAlarmTriggerWhenStillInFuture() {
        val alarmTrigger = 20_000_000L
        val nowBeforeAlarm = alarmTrigger - 10.minutes.inWholeMilliseconds
        assertEquals(
            alarmTrigger + 15.minutes.inWholeMilliseconds,
            calculator.computePreAlarmSnoozeTrigger(nowBeforeAlarm, alarmTrigger, 15.minutes),
        )

        val nowAfterAlarm = alarmTrigger + 2.minutes.inWholeMilliseconds
        assertEquals(
            nowAfterAlarm + 15.minutes.inWholeMilliseconds,
            calculator.computePreAlarmSnoozeTrigger(nowAfterAlarm, alarmTrigger, 15.minutes),
        )
    }

    @Test
    fun computesSnoozePreAlarmTriggerFromOriginalWindow() {
        val alarmTrigger = 20_000_000L
        val preAlarmTrigger = alarmTrigger - 15.minutes.inWholeMilliseconds
        val snoozeUntil = alarmTrigger + 5.minutes.inWholeMilliseconds

        assertEquals(
            snoozeUntil - 15.minutes.inWholeMilliseconds,
            calculator.computeSnoozePreAlarmTrigger(alarmTrigger, preAlarmTrigger, snoozeUntil),
        )
        assertNull(calculator.computeSnoozePreAlarmTrigger(alarmTrigger, null, snoozeUntil))
        assertNull(calculator.computeSnoozePreAlarmTrigger(alarmTrigger, alarmTrigger, snoozeUntil))
    }
}
