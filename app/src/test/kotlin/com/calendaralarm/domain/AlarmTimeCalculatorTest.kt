package com.calendaralarm.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmTimeCalculatorTest {

    private val calculator = AlarmTimeCalculator()

    @Test
    fun computesAlarmAndPreAlarmTimesAccurately() {
        val eventStart = 10_000_000L
        val times = calculator.compute(
            eventStartMillis = eventStart,
            leadTimeMinutes = 10,
            preAlarmNotificationMinutes = 15,
        )

        assertEquals(eventStart - 10 * 60_000L, times.alarmTriggerMillis)
        assertEquals(eventStart - 25 * 60_000L, times.preAlarmTriggerMillis)
    }

    @Test
    fun zeroPreAlarmDisablesPreAlarmTime() {
        val eventStart = 10_000_000L
        val times = calculator.compute(
            eventStartMillis = eventStart,
            leadTimeMinutes = 5,
            preAlarmNotificationMinutes = 0,
        )

        assertEquals(eventStart - 5 * 60_000L, times.alarmTriggerMillis)
        assertNull(times.preAlarmTriggerMillis)
    }

    @Test
    fun detectsImmediatePreAlarmWindow() {
        val alarmTrigger = 20_000_000L
        val preAlarmTrigger = alarmTrigger - 15 * 60_000L

        assertFalse(calculator.shouldShowPreAlarmImmediately(preAlarmTrigger - 1, alarmTrigger, preAlarmTrigger))
        assertTrue(calculator.shouldShowPreAlarmImmediately(preAlarmTrigger, alarmTrigger, preAlarmTrigger))
        assertTrue(calculator.shouldShowPreAlarmImmediately(alarmTrigger - 60_000L, alarmTrigger, preAlarmTrigger))
        assertFalse(calculator.shouldShowPreAlarmImmediately(alarmTrigger, alarmTrigger, preAlarmTrigger))
        assertFalse(calculator.shouldShowPreAlarmImmediately(alarmTrigger - 60_000L, alarmTrigger, null))
    }

    @Test
    fun computesSnoozeTriggerAndStablePositiveRequestCodes() {
        val now = 5_000_000L
        assertEquals(now + 5 * 60_000L, calculator.computeSnoozeTrigger(now, 5))

        val codeA = calculator.requestCodeFor("42_1700000000000")
        val codeB = calculator.requestCodeFor("42_1700000000000")
        assertEquals(codeA, codeB)
        assertTrue(codeA > 0)
    }
}
