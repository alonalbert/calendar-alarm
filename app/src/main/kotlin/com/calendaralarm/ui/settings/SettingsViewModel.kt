package com.calendaralarm.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calendaralarm.data.calendar.CalendarInfo
import com.calendaralarm.data.calendar.CalendarRepository
import com.calendaralarm.data.settings.GlobalSettings
import com.calendaralarm.data.settings.SettingsRepository
import com.calendaralarm.domain.CalendarSyncEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class SettingsUiState(
    val settings: GlobalSettings = GlobalSettings(),
    val calendars: List<CalendarInfo> = emptyList(),
    val hasCalendarPermission: Boolean = false,
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val calendarRepository: CalendarRepository,
    private val syncEngine: CalendarSyncEngine,
) : ViewModel() {

    private val calendarsFlow = MutableStateFlow<List<CalendarInfo>>(emptyList())
    private val permissionFlow = MutableStateFlow(calendarRepository.hasCalendarPermission())

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settingsFlow,
        calendarsFlow,
        permissionFlow,
    ) { settings, calendars, hasPermission ->
        SettingsUiState(
            settings = settings,
            calendars = calendars,
            hasCalendarPermission = hasPermission,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds),
        initialValue = SettingsUiState(hasCalendarPermission = calendarRepository.hasCalendarPermission()),
    )

    fun refreshCalendars() {
        viewModelScope.launch {
            val permitted = calendarRepository.hasCalendarPermission()
            permissionFlow.value = permitted
            calendarsFlow.value = if (permitted) calendarRepository.getCalendars() else emptyList()
        }
    }

    fun updateDefaultLeadTime(duration: Duration) {
        viewModelScope.launch {
            settingsRepository.updateDefaultLeadTime(duration)
            syncEngine.sync()
        }
    }

    fun updateDefaultRingtone(uri: String?, title: String) {
        viewModelScope.launch {
            settingsRepository.updateDefaultRingtone(uri, title)
            syncEngine.sync()
        }
    }

    fun updateDefaultPreAlarmNotification(duration: Duration) {
        viewModelScope.launch {
            settingsRepository.updateDefaultPreAlarmNotification(duration)
            syncEngine.sync()
        }
    }

    fun updateSnoozeDuration(duration: Duration) {
        viewModelScope.launch {
            settingsRepository.updateSnoozeDuration(duration)
        }
    }

    fun updateAutoSilenceDuration(duration: Duration) {
        viewModelScope.launch {
            settingsRepository.updateAutoSilenceDuration(duration)
        }
    }

    fun updateVibrateEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateVibrateEnabled(enabled)
        }
    }

    fun updateGradualVolumeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateGradualVolumeEnabled(enabled)
        }
    }

    fun updateLookaheadWindow(duration: Duration) {
        viewModelScope.launch {
            settingsRepository.updateLookaheadWindow(duration)
            syncEngine.sync()
        }
    }

    fun toggleCalendar(calendarId: Long, checked: Boolean) {
        viewModelScope.launch {
            val currentSettings = settingsRepository.getSettings()
            val allCalendars = calendarsFlow.value
            val baseline = currentSettings.selectedCalendarIds
                ?: allCalendars.filter { it.isGoogleCalendar && it.isVisible }.map { it.id }.toSet()

            val updated = baseline.toMutableSet().apply {
                if (checked) add(calendarId) else remove(calendarId)
            }
            settingsRepository.updateSelectedCalendarIds(updated)
            syncEngine.sync()
        }
    }

    fun resetCalendarsToGoogleDefault() {
        viewModelScope.launch {
            settingsRepository.updateSelectedCalendarIds(null)
            syncEngine.sync()
        }
    }
}
