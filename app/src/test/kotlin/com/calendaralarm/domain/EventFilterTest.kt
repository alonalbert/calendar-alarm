package com.calendaralarm.domain

import com.calendaralarm.data.calendar.CalendarEventInstance
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventFilterTest {

    private val filter = EventFilter()

    private fun sampleEvent(
        title: String = "Daily Standup",
        isAllDay: Boolean = false,
        isDeclined: Boolean = false,
        isCancelled: Boolean = false,
    ) = CalendarEventInstance(
        eventId = 1L,
        calendarId = 10L,
        title = title,
        startMillis = 1_000_000L,
        endMillis = 2_000_000L,
        isAllDay = isAllDay,
        isDeclined = isDeclined,
        isCancelled = isCancelled,
        isRecurring = false,
    )

    @Test
    fun regularAcceptedEventIsEligible() {
        assertTrue(filter.isEligible(sampleEvent()))
    }

    @Test
    fun allDayEventIsAlwaysIgnored() {
        assertFalse(filter.isEligible(sampleEvent(isAllDay = true)))
    }

    @Test
    fun rsvpNoDeclinedEventIsAlwaysIgnored() {
        assertFalse(filter.isEligible(sampleEvent(isDeclined = true)))
    }

    @Test
    fun cancelledEventIsIgnored() {
        assertFalse(filter.isEligible(sampleEvent(isCancelled = true)))
    }

    @Test
    fun blankTitleEventIsIgnored() {
        assertFalse(filter.isEligible(sampleEvent(title = "   ")))
    }
}
