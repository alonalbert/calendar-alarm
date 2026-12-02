package com.calendaralarm.ui.rules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calendaralarm.data.calendar.CalendarEventInstance
import com.calendaralarm.data.calendar.CalendarRepository
import com.calendaralarm.data.db.AlarmRuleDao
import com.calendaralarm.data.db.AlarmRuleEntity
import com.calendaralarm.data.db.MatchType
import com.calendaralarm.data.settings.GlobalSettings
import com.calendaralarm.data.settings.SettingsRepository
import com.calendaralarm.domain.AlarmTimeCalculator.Companion.MILLIS_PER_DAY
import com.calendaralarm.domain.CalendarSyncEngine
import com.calendaralarm.domain.Clock
import com.calendaralarm.domain.EventFilter
import com.calendaralarm.domain.RuleMatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class RulesUiState(
    val rules: List<AlarmRuleEntity> = emptyList(),
    val globalSettings: GlobalSettings = GlobalSettings(),
    val previewEvents: List<CalendarEventInstance> = emptyList(),
)

class RulesViewModel(
    private val alarmRuleDao: AlarmRuleDao,
    private val settingsRepository: SettingsRepository,
    private val calendarRepository: CalendarRepository,
    private val eventFilter: EventFilter,
    private val ruleMatcher: RuleMatcher,
    private val syncEngine: CalendarSyncEngine,
    private val clock: Clock,
) : ViewModel() {

    private val cachedUpcomingEvents = MutableStateFlow<List<CalendarEventInstance>>(emptyList())

    val uiState: StateFlow<RulesUiState> = combine(
        alarmRuleDao.observeAll(),
        settingsRepository.settingsFlow,
        cachedUpcomingEvents,
    ) { rules, settings, events ->
        RulesUiState(
            rules = rules,
            globalSettings = settings,
            previewEvents = events,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RulesUiState(),
    )

    fun loadPreviewEvents() {
        viewModelScope.launch {
            if (!calendarRepository.hasCalendarPermission()) {
                cachedUpcomingEvents.value = emptyList()
                return@launch
            }
            val now = clock.nowMillis()
            val settings = settingsRepository.getSettings()
            val instances = calendarRepository.getEventInstances(
                startMillis = now,
                endMillis = now + settings.lookaheadDays * MILLIS_PER_DAY,
                calendarIds = settings.selectedCalendarIds,
            )
            cachedUpcomingEvents.value = instances
                .filter { eventFilter.isEligible(it) }
                .distinctBy { it.title }
        }
    }

    fun validatePattern(pattern: String, matchType: MatchType): String? =
        ruleMatcher.validatePattern(pattern, matchType)

    fun autocompleteTitles(
        query: String,
        matchType: MatchType,
        caseSensitive: Boolean,
    ): List<String> = ruleMatcher.autocompleteTitles(
        titles = cachedUpcomingEvents.value.map { it.title },
        query = query,
        matchType = matchType,
        caseSensitive = caseSensitive,
    )

    fun matchingPreviewTitles(
        pattern: String,
        matchType: MatchType,
        caseSensitive: Boolean,
    ): List<String> {
        if (pattern.isBlank()) return emptyList()
        val tempRule = AlarmRuleEntity(
            pattern = pattern,
            matchType = matchType,
            caseSensitive = caseSensitive,
            enabled = true,
        )
        return cachedUpcomingEvents.value
            .filter { ruleMatcher.matches(it.title, tempRule) }
            .map { it.title }
            .take(5)
    }

    fun saveRule(rule: AlarmRuleEntity) {
        viewModelScope.launch {
            val toSave = if (rule.id == 0L) {
                rule.copy(priority = alarmRuleDao.getNextPriority())
            } else {
                rule
            }
            alarmRuleDao.upsert(toSave)
            syncEngine.sync()
        }
    }

    fun toggleRuleEnabled(rule: AlarmRuleEntity, enabled: Boolean) {
        viewModelScope.launch {
            alarmRuleDao.upsert(rule.copy(enabled = enabled))
            syncEngine.sync()
        }
    }

    fun deleteRule(rule: AlarmRuleEntity) {
        viewModelScope.launch {
            alarmRuleDao.delete(rule)
            syncEngine.sync()
        }
    }

    fun moveRuleUp(index: Int) {
        val current = uiState.value.rules
        if (index <= 0 || index >= current.size) return
        reorderRules(current, index, index - 1)
    }

    fun moveRuleDown(index: Int) {
        val current = uiState.value.rules
        if (index < 0 || index >= current.size - 1) return
        reorderRules(current, index, index + 1)
    }

    private fun reorderRules(rules: List<AlarmRuleEntity>, fromIndex: Int, toIndex: Int) {
        val mutable = rules.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        val reindexed = mutable.mapIndexed { idx, rule -> rule.copy(priority = idx) }
        viewModelScope.launch {
            alarmRuleDao.updateAll(reindexed)
            syncEngine.sync()
        }
    }
}
