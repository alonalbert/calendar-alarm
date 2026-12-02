package com.calendaralarm.data.settings

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

data class GlobalSettings(
    /** Default time before event start when the alarm fires. */
    val defaultLeadTime: Duration = 10.minutes,
    /** Default alarm ringtone URI. Null uses system default TYPE_ALARM ringtone. */
    val defaultRingtoneUri: String? = null,
    val defaultRingtoneTitle: String = "System default alarm",
    /** Default time before alarm trigger time to show the cancellable pre-alarm notification. Zero disables. */
    val defaultPreAlarmNotification: Duration = 15.minutes,
    /** Snooze length. */
    val snoozeDuration: Duration = 5.minutes,
    /** Automatically silence a ringing alarm after this duration. */
    val autoSilenceDuration: Duration = 10.minutes,
    /** Vibrate on the alarm channel while ringing. */
    val vibrateEnabled: Boolean = true,
    /** Gradually ramp alarm volume over 30 seconds (Google Clock crescendo). */
    val gradualVolumeEnabled: Boolean = true,
    /** Rolling lookahead window for expanding recurring and upcoming events. */
    val lookaheadWindow: Duration = 14.days,
    /**
     * Explicitly selected calendar IDs.
     * Null means default behavior: monitor all visible Google Calendar accounts (com.google).
     */
    val selectedCalendarIds: Set<Long>? = null,
)
