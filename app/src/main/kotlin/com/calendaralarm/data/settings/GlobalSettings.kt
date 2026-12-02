package com.calendaralarm.data.settings

data class GlobalSettings(
    /** Default number of minutes before event start when the alarm fires. */
    val defaultLeadTimeMinutes: Int = 10,
    /** Default alarm ringtone URI. Null uses system default TYPE_ALARM ringtone. */
    val defaultRingtoneUri: String? = null,
    val defaultRingtoneTitle: String = "System default alarm",
    /** Default minutes before alarm trigger time to show the cancellable pre-alarm notification. 0 disables. */
    val defaultPreAlarmNotificationMinutes: Int = 15,
    /** Snooze length in minutes. */
    val snoozeMinutes: Int = 5,
    /** Automatically silence a ringing alarm after this many minutes. */
    val autoSilenceMinutes: Int = 10,
    /** Vibrate on the alarm channel while ringing. */
    val vibrateEnabled: Boolean = true,
    /** Gradually ramp alarm volume over 30 seconds (Google Clock crescendo). */
    val gradualVolumeEnabled: Boolean = true,
    /** Rolling lookahead window in days for expanding recurring and upcoming events. */
    val lookaheadDays: Int = 14,
    /**
     * Explicitly selected calendar IDs.
     * Null means default behavior: monitor all visible Google Calendar accounts (com.google).
     */
    val selectedCalendarIds: Set<Long>? = null,
)
