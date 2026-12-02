package com.calendaralarm.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "calendar_alarm_settings",
)

interface SettingsRepository {
    val settingsFlow: Flow<GlobalSettings>
    suspend fun getSettings(): GlobalSettings
    suspend fun updateDefaultLeadTime(duration: Duration)
    suspend fun updateDefaultRingtone(uri: String?, title: String)
    suspend fun updateDefaultPreAlarmNotification(duration: Duration)
    suspend fun updateSnoozeDuration(duration: Duration)
    suspend fun updateAutoSilenceDuration(duration: Duration)
    suspend fun updateVibrateEnabled(enabled: Boolean)
    suspend fun updateGradualVolumeEnabled(enabled: Boolean)
    suspend fun updateLookaheadWindow(duration: Duration)
    suspend fun updateSelectedCalendarIds(ids: Set<Long>?)
}

class DataStoreSettingsRepository(
    private val context: Context,
) : SettingsRepository {

    override val settingsFlow: Flow<GlobalSettings> = context.settingsDataStore.data.map { prefs ->
        val customCalendars = prefs[KEY_USE_CUSTOM_CALENDARS] ?: false
        val selectedIds = if (customCalendars) {
            prefs[KEY_SELECTED_CALENDAR_IDS]
                ?.mapNotNull { it.toLongOrNull() }
                ?.toSet()
                ?: emptySet()
        } else {
            null
        }

        GlobalSettings(
            defaultLeadTime = (prefs[KEY_DEFAULT_LEAD_TIME_MINUTES] ?: 10).minutes,
            defaultRingtoneUri = prefs[KEY_DEFAULT_RINGTONE_URI],
            defaultRingtoneTitle = prefs[KEY_DEFAULT_RINGTONE_TITLE] ?: "System default alarm",
            defaultPreAlarmNotification = (prefs[KEY_DEFAULT_PRE_ALARM_MINUTES] ?: 15).minutes,
            snoozeDuration = (prefs[KEY_SNOOZE_MINUTES] ?: 5).minutes,
            autoSilenceDuration = (prefs[KEY_AUTO_SILENCE_MINUTES] ?: 10).minutes,
            vibrateEnabled = prefs[KEY_VIBRATE_ENABLED] ?: true,
            gradualVolumeEnabled = prefs[KEY_GRADUAL_VOLUME_ENABLED] ?: true,
            lookaheadWindow = (prefs[KEY_LOOKAHEAD_DAYS] ?: 14).days,
            selectedCalendarIds = selectedIds,
        )
    }

    override suspend fun getSettings(): GlobalSettings = settingsFlow.first()

    override suspend fun updateDefaultLeadTime(duration: Duration) {
        val clamped = duration.coerceIn(Duration.ZERO, 1.days)
        context.settingsDataStore.edit { it[KEY_DEFAULT_LEAD_TIME_MINUTES] = clamped.inWholeMinutes.toInt() }
    }

    override suspend fun updateDefaultRingtone(uri: String?, title: String) {
        context.settingsDataStore.edit { prefs ->
            if (uri == null) {
                prefs.remove(KEY_DEFAULT_RINGTONE_URI)
            } else {
                prefs[KEY_DEFAULT_RINGTONE_URI] = uri
            }
            prefs[KEY_DEFAULT_RINGTONE_TITLE] = title
        }
    }

    override suspend fun updateDefaultPreAlarmNotification(duration: Duration) {
        val clamped = duration.coerceIn(Duration.ZERO, 1.days)
        context.settingsDataStore.edit { it[KEY_DEFAULT_PRE_ALARM_MINUTES] = clamped.inWholeMinutes.toInt() }
    }

    override suspend fun updateSnoozeDuration(duration: Duration) {
        val clamped = duration.coerceIn(1.minutes, 60.minutes)
        context.settingsDataStore.edit { it[KEY_SNOOZE_MINUTES] = clamped.inWholeMinutes.toInt() }
    }

    override suspend fun updateAutoSilenceDuration(duration: Duration) {
        val clamped = duration.coerceIn(1.minutes, 60.minutes)
        context.settingsDataStore.edit { it[KEY_AUTO_SILENCE_MINUTES] = clamped.inWholeMinutes.toInt() }
    }

    override suspend fun updateVibrateEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_VIBRATE_ENABLED] = enabled }
    }

    override suspend fun updateGradualVolumeEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_GRADUAL_VOLUME_ENABLED] = enabled }
    }

    override suspend fun updateLookaheadWindow(duration: Duration) {
        val clamped = duration.coerceIn(1.days, 60.days)
        context.settingsDataStore.edit { it[KEY_LOOKAHEAD_DAYS] = clamped.inWholeDays.toInt() }
    }

    override suspend fun updateSelectedCalendarIds(ids: Set<Long>?) {
        context.settingsDataStore.edit { prefs ->
            if (ids == null) {
                prefs[KEY_USE_CUSTOM_CALENDARS] = false
                prefs.remove(KEY_SELECTED_CALENDAR_IDS)
            } else {
                prefs[KEY_USE_CUSTOM_CALENDARS] = true
                prefs[KEY_SELECTED_CALENDAR_IDS] = ids.map { it.toString() }.toSet()
            }
        }
    }

    companion object {
        private val KEY_DEFAULT_LEAD_TIME_MINUTES = intPreferencesKey("default_lead_time_minutes")
        private val KEY_DEFAULT_RINGTONE_URI = stringPreferencesKey("default_ringtone_uri")
        private val KEY_DEFAULT_RINGTONE_TITLE = stringPreferencesKey("default_ringtone_title")
        private val KEY_DEFAULT_PRE_ALARM_MINUTES = intPreferencesKey("default_pre_alarm_minutes")
        private val KEY_SNOOZE_MINUTES = intPreferencesKey("snooze_minutes")
        private val KEY_AUTO_SILENCE_MINUTES = intPreferencesKey("auto_silence_minutes")
        private val KEY_VIBRATE_ENABLED = booleanPreferencesKey("vibrate_enabled")
        private val KEY_GRADUAL_VOLUME_ENABLED = booleanPreferencesKey("gradual_volume_enabled")
        private val KEY_LOOKAHEAD_DAYS = intPreferencesKey("lookahead_days")
        private val KEY_USE_CUSTOM_CALENDARS = booleanPreferencesKey("use_custom_calendars")
        private val KEY_SELECTED_CALENDAR_IDS = stringSetPreferencesKey("selected_calendar_ids")
    }
}
