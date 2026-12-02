package com.calendaralarm.data.calendar

/**
 * Represents a single expanded occurrence from Android's CalendarContract.Instances table.
 * Recurring events are natively expanded into individual instances by the Calendar Provider,
 * preserving RRULE/EXDATE/RDATE rules, DST shifts, and single-instance exceptions or RSVPs.
 */
data class CalendarEventInstance(
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val isAllDay: Boolean,
    val isDeclined: Boolean,
    val isCancelled: Boolean,
    val isRecurring: Boolean,
    val rrule: String? = null,
    val location: String? = null,
) {
    val occurrenceKey: String
        get() = "${eventId}_${startMillis}"
}
