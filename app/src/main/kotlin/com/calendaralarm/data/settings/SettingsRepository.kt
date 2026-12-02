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

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "calendar_alarm_settings",
)

interface SettingsRepository {
    val settingsFlow: Flow<GlobalSettings>
    suspend fun getSettings(): GlobalSettings
    suspend fun updateDefaultLeadTime(minutes: Int)
    suspend fun updateDefaultRingtone(uri: String?, title: String)
    suspend fun updateDefaultPreAlarmNotificationMinutes(minutes: Int)
    suspend fun updateSnoozeMinutes(minutes: Int)
    suspend fun updateAutoSilenceMinutes(minutes: Int)
    suspend fun updateVibrateEnabled(enabled: Boolean)
    suspend fun updateGradualVolumeEnabled(enabled: Boolean)
    suspend fun updateLookaheadDays(days: Int)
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
            defaultLeadTimeMinutes = prefs[KEY_DEFAULT_LEAD_TIME_MINUTES] ?: 10,
            defaultRingtoneUri = prefs[KEY_DEFAULT_RINGTONE_URI],
            defaultRingtoneTitle = prefs[KEY_DEFAULT_RINGTONE_TITLE] ?: "System default alarm",
            defaultPreAlarmNotificationMinutes = prefs[KEY_DEFAULT_PRE_ALARM_MINUTES] ?: 15,
            snoozeMinutes = prefs[KEY_SNOOZE_MINUTES] ?: 5,
            autoSilenceMinutes = prefs[KEY_AUTO_SILENCE_MINUTES] ?: 10,
            vibrateEnabled = prefs[KEY_VIBRATE_ENABLED] ?: true,
            gradualVolumeEnabled = prefs[KEY_GRADUAL_VOLUME_ENABLED] ?: true,
            lookaheadDays = prefs[KEY_LOOKAHEAD_DAYS] ?: 14,
            selectedCalendarIds = selectedIds,
        )
    }

    override suspend fun getSettings(): GlobalSettings = settingsFlow.first()

    override suspend fun updateDefaultLeadTime(minutes: Int) {
        context.settingsDataStore.edit { it[KEY_DEFAULT_LEAD_TIME_MINUTES] = minutes.coerceIn(0, 1440) }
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

    override suspend fun updateDefaultPreAlarmNotificationMinutes(minutes: Int) {
        context.settingsDataStore.edit { it[KEY_DEFAULT_PRE_ALARM_MINUTES] = minutes.coerceIn(0, 1440) }
    }

    override suspend fun updateSnoozeMinutes(minutes: Int) {
        context.settingsDataStore.edit { it[KEY_SNOOZE_MINUTES] = minutes.coerceIn(1, 60) }
    }

    override suspend fun updateAutoSilenceMinutes(minutes: Int) {
        context.settingsDataStore.edit { it[KEY_AUTO_SILENCE_MINUTES] = minutes.coerceIn(1, 60) }
    }

    override suspend fun updateVibrateEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_VIBRATE_ENABLED] = enabled }
    }

    override suspend fun updateGradualVolumeEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_GRADUAL_VOLUME_ENABLED] = enabled }
    }

    override suspend fun updateLookaheadDays(days: Int) {
        context.settingsDataStore.edit { it[KEY_LOOKAHEAD_DAYS] = days.coerceIn(1, 60) }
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
