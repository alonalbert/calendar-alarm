package com.calendaralarm.ui.upcoming

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.calendaralarm.alarm.AlarmNotifications
import com.calendaralarm.alarm.AlarmScheduler
import com.calendaralarm.data.calendar.CalendarRepository
import com.calendaralarm.data.db.AlarmRuleDao
import com.calendaralarm.data.db.AlarmStatus.CANCELLED_BY_USER
import com.calendaralarm.data.db.AlarmStatus.DISMISSED
import com.calendaralarm.data.db.AlarmStatus.SCHEDULED
import com.calendaralarm.data.db.ScheduledAlarmDao
import com.calendaralarm.data.db.ScheduledAlarmEntity
import com.calendaralarm.domain.CalendarSyncEngine
import com.calendaralarm.domain.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

data class UpcomingUiState(
    val alarms: List<ScheduledAlarmEntity> = emptyList(),
    val nextActiveAlarm: ScheduledAlarmEntity? = null,
    val ruleCount: Int = 0,
    val hasCalendarPermission: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val canScheduleExactAlarms: Boolean = true,
    val isSyncing: Boolean = false,
    val lastSyncMessage: String? = null,
)

class UpcomingViewModel(
    private val scheduledAlarmDao: ScheduledAlarmDao,
    private val alarmRuleDao: AlarmRuleDao,
    private val calendarRepository: CalendarRepository,
    private val alarmScheduler: AlarmScheduler,
    private val alarmNotifications: AlarmNotifications,
    private val syncEngine: CalendarSyncEngine,
    private val clock: Clock,
) : ViewModel() {

    private val isSyncing = MutableStateFlow(false)
    private val permissionTick = MutableStateFlow(0)
    private val lastSyncMessage = MutableStateFlow<String?>(null)
    private val refreshTick = merge(
        permissionTick,
        flow {
            while (true) {
                delay(30.seconds)
                emit(0)
            }
        },
    )

    val uiState: StateFlow<UpcomingUiState> = combine(
        scheduledAlarmDao.observeUpcoming(clock.nowMillis()),
        alarmRuleDao.observeAll(),
        isSyncing,
        refreshTick,
        lastSyncMessage,
    ) { alarms, rules, syncing, _, message ->
        val upcoming = filterAndSortUpcomingAlarms(alarms, nowMillis = clock.nowMillis())
        UpcomingUiState(
            alarms = collapseRecurringAlarms(upcoming),
            nextActiveAlarm = upcoming.firstOrNull { it.isActive },
            ruleCount = rules.size,
            hasCalendarPermission = calendarRepository.hasCalendarPermission(),
            hasNotificationPermission = alarmNotifications.canPostNotifications(),
            canScheduleExactAlarms = alarmScheduler.canScheduleExactAlarms(),
            isSyncing = syncing,
            lastSyncMessage = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds),
        initialValue = UpcomingUiState(
            hasCalendarPermission = calendarRepository.hasCalendarPermission(),
            hasNotificationPermission = alarmNotifications.canPostNotifications(),
            canScheduleExactAlarms = alarmScheduler.canScheduleExactAlarms(),
        ),
    )

    fun refreshPermissions() {
        permissionTick.value++
    }

    fun refreshPermissionsAndSync() {
        permissionTick.value++
        syncNow()
    }

    fun syncNow() {
        if (isSyncing.value) return
        viewModelScope.launch {
            isSyncing.value = true
            try {
                val result = syncEngine.sync()
                lastSyncMessage.value = if (calendarRepository.hasCalendarPermission()) {
                    "Synced ${result.evaluatedInstances} events"
                } else {
                    null
                }
            } finally {
                isSyncing.value = false
                permissionTick.value++
            }
        }
    }

    fun toggleOccurrenceEnabled(alarm: ScheduledAlarmEntity, enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                scheduledAlarmDao.updateStatus(
                    occurrenceKey = alarm.occurrenceKey,
                    status = SCHEDULED,
                    snoozeUntilMillis = null,
                )
                syncEngine.sync()
            } else {
                alarmScheduler.cancelAllFor(alarm)
                scheduledAlarmDao.updateStatus(
                    occurrenceKey = alarm.occurrenceKey,
                    status = CANCELLED_BY_USER,
                    snoozeUntilMillis = null,
                )
            }
        }
    }

    companion object {
        internal val ALARM_ACTIVATION_COMPARATOR: Comparator<ScheduledAlarmEntity> = compareBy(
            { it.effectiveTriggerMillis },
            { it.instanceStartMillis },
            { it.occurrenceKey },
        )

        internal fun filterAndSortUpcomingAlarms(
            alarms: List<ScheduledAlarmEntity>,
            nowMillis: Long,
        ): List<ScheduledAlarmEntity> = alarms
            .filter { it.status != DISMISSED && it.effectiveTriggerMillis > nowMillis }
            .sortedWith(ALARM_ACTIVATION_COMPARATOR)

        internal fun collapseRecurringAlarms(
            sortedUpcomingAlarms: List<ScheduledAlarmEntity>,
        ): List<ScheduledAlarmEntity> {
            val seenRecurringEventIds = mutableSetOf<Long>()
            return sortedUpcomingAlarms.filter { alarm ->
                !alarm.isRecurring || seenRecurringEventIds.add(alarm.eventId)
            }
        }
    }
}
