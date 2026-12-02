package com.calendaralarm.domain

import com.calendaralarm.data.calendar.CalendarEventInstance

/**
 * Evaluates whether a calendar event instance is eligible to trigger an alarm.
 * - All-day events are always ignored, even if their title matches a rule.
 * - Events where the user RSVP'd NO (declined) are always ignored.
 * - Cancelled events are always ignored.
 */
class EventFilter {
    fun isEligible(instance: CalendarEventInstance): Boolean {
        if (instance.isAllDay) return false
        if (instance.isDeclined) return false
        if (instance.isCancelled) return false
        if (instance.title.isBlank()) return false
        return true
    }
}
