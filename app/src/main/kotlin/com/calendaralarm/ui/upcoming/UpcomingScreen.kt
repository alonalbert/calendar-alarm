package com.calendaralarm.ui.upcoming

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.Intent.ACTION_VIEW
import android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME
import android.provider.CalendarContract.EXTRA_EVENT_END_TIME
import android.provider.CalendarContract.Events
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Toast
import android.widget.Toast.LENGTH_SHORT
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Arrangement.SpaceBetween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment.Companion.Center
import androidx.compose.ui.Alignment.Companion.CenterHorizontally
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow.Companion.Ellipsis
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle.Event.ON_RESUME
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendaralarm.data.db.AlarmStatus.CANCELLED_BY_USER
import com.calendaralarm.data.db.AlarmStatus.RINGING
import com.calendaralarm.data.db.AlarmStatus.SNOOZED
import com.calendaralarm.data.db.ScheduledAlarmEntity
import com.calendaralarm.ui.theme.AppIcons.Alarm
import com.calendaralarm.ui.theme.AppIcons.Repeat
import com.calendaralarm.ui.theme.AppIcons.Snooze
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpcomingScreen(
    viewModel: UpcomingViewModel,
    onRequestCalendarPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onNavigateToRules: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(30.seconds)
        }
    }

    val nextActiveAlarm = remember(state.nextActiveAlarm, nowMillis) {
        state.nextActiveAlarm?.takeIf { it.isActive && it.effectiveTriggerMillis > nowMillis }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Calendar Alarm") },
                actions = {
                    if (state.isSyncing) {
                        Box(
                            modifier = Modifier.padding(end = 16.dp),
                            contentAlignment = Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                    } else {
                        IconButton(onClick = { viewModel.syncNow() }) {
                            Icon(
                                imageVector = Rounded.Refresh,
                                contentDescription = "Sync calendar now",
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.hasCalendarPermission) {
                item {
                    PermissionBannerCard(
                        title = "Calendar access required",
                        description = "Grant access to your Google Calendar so Calendar Alarm can match events against your rules and schedule alarms automatically.",
                        actionLabel = "Grant Calendar Access",
                        onAction = onRequestCalendarPermission,
                    )
                }
            }

            if (!state.hasNotificationPermission) {
                item {
                    PermissionBannerCard(
                        title = "Notification access required",
                        description = "Allow notifications so Calendar Alarm can display pre-alarm notices and ringing alarm controls when alarms fire.",
                        actionLabel = "Allow Notifications",
                        onAction = onRequestNotificationPermission,
                        isWarning = true,
                    )
                }
            }

            if (state.hasCalendarPermission && !state.canScheduleExactAlarms) {
                item {
                    PermissionBannerCard(
                        title = "Exact alarm permission recommended",
                        description = "Allow Alarms & Reminders in system settings so your calendar alarms fire on time even in Doze mode.",
                        actionLabel = "Open Alarm Settings",
                        onAction = onOpenExactAlarmSettings,
                        isWarning = true,
                    )
                }
            }

            item {
                NextAlarmHeroCard(
                    nextAlarm = nextActiveAlarm,
                    nowMillis = nowMillis,
                    lastSyncMessage = state.lastSyncMessage,
                )
            }

            if (state.hasCalendarPermission && state.ruleCount == 0) {
                item {
                    EmptyStateCard(
                        title = "No event rules yet",
                        subtitle = "Create a title-matching rule (for example, \"Standup\" or \"Flight\") to turn matching Google Calendar events into alarms.",
                        actionLabel = "Create First Rule",
                        onAction = onNavigateToRules,
                    )
                }
            } else if (state.hasCalendarPermission && state.alarms.isEmpty()) {
                item {
                    EmptyStateCard(
                        title = "No matching upcoming events",
                        subtitle = "No upcoming non-all-day events matched your enabled rules (events you RSVP'd No to are automatically ignored).",
                        actionLabel = "Manage Rules",
                        onAction = onNavigateToRules,
                    )
                }
            } else {
                items(
                    items = state.alarms,
                    key = { it.occurrenceKey },
                ) { alarm ->
                    UpcomingAlarmCard(
                        alarm = alarm,
                        onToggleEnabled = { enabled ->
                            viewModel.toggleOccurrenceEnabled(alarm, enabled)
                        },
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun NextAlarmHeroCard(
    nextAlarm: ScheduledAlarmEntity?,
    nowMillis: Long,
    lastSyncMessage: String?,
) {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
        ) {
            Row(
                verticalAlignment = CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Alarm,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = if (nextAlarm != null) "Next calendar alarm" else "All clear",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (nextAlarm != null) {
                val countdown = formatCountdown((nextAlarm.effectiveTriggerMillis - nowMillis).milliseconds)
                val triggerTime = DateFormat.getTimeFormat(context).format(Date(nextAlarm.effectiveTriggerMillis))
                Text(
                    text = countdown,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${nextAlarm.eventTitle} • $triggerTime",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = Ellipsis,
                )
            } else {
                Text(
                    text = "No upcoming alarms",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!lastSyncMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = lastSyncMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun UpcomingAlarmCard(
    alarm: ScheduledAlarmEntity,
    onToggleEnabled: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val isEnabled = alarm.isActive
    val alarmTime = remember(alarm.effectiveTriggerMillis) {
        DateFormat.getTimeFormat(context).format(Date(alarm.effectiveTriggerMillis))
    }
    val eventStartTime = remember(alarm.instanceStartMillis) {
        DateFormat.getTimeFormat(context).format(Date(alarm.instanceStartMillis))
    }
    val dateLabel = remember(alarm.instanceStartMillis) {
        formatRelativeDate(alarm.instanceStartMillis)
    }
    val preAlarmTime = remember(alarm.effectivePreAlarmTriggerMillis) {
        alarm.effectivePreAlarmTriggerMillis?.let { DateFormat.getTimeFormat(context).format(Date(it)) }
    }

    Card(
        onClick = { openCalendarEvent(context, alarm) },
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isEnabled) 1f else 0.6f),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = SpaceBetween,
                verticalAlignment = CenterVertically,
            ) {
                Row(
                    verticalAlignment = CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = alarm.matchedRuleName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = Ellipsis,
                    )
                    if (alarm.isRecurring) {
                        Icon(
                            imageVector = Repeat,
                            contentDescription = "Recurring event",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (alarm.status == SNOOZED) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Snooze,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    text = "Snoozed",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }

                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = SpaceBetween,
                verticalAlignment = CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = alarmTime,
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = alarm.eventTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Event starts at $eventStartTime (${alarm.leadTime.inWholeMinutes}m before)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (preAlarmTime != null && isEnabled) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            verticalAlignment = CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Rounded.Notifications,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Pre-alarm notice at $preAlarmTime",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (alarm.status == CANCELLED_BY_USER) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Skipped for this occurrence",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Switch(
                    checked = isEnabled,
                    onCheckedChange = onToggleEnabled,
                    enabled = alarm.status != RINGING,
                )
            }
        }
    }
}

@Composable
private fun PermissionBannerCard(
    title: String,
    description: String,
    actionLabel: String,
    onAction: () -> Unit,
    isWarning: Boolean = false,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isWarning) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (isWarning) Rounded.Warning else Rounded.DateRange,
                    contentDescription = null,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun EmptyStateCard(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

private fun formatCountdown(remaining: Duration): String {
    if (remaining <= 1.minutes) return "In less than 1 min"
    return remaining.toComponents { days, hours, minutes, _, _ ->
        buildString {
            append("In ")
            if (days > 0) append("${days}d ")
            if (hours > 0) append("${hours}h ")
            if (minutes > 0 || (days == 0L && hours == 0)) append("${minutes}m")
        }.trim()
    }
}

private fun formatRelativeDate(timeMillis: Long): String {
    return when {
        DateUtils.isToday(timeMillis) -> "Today"
        DateUtils.isToday(timeMillis - 1.days.inWholeMilliseconds) -> "Tomorrow"
        else -> SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(timeMillis))
    }
}

private fun openCalendarEvent(context: Context, alarm: ScheduledAlarmEntity) {
    val eventUri = ContentUris.withAppendedId(Events.CONTENT_URI, alarm.eventId)
    val intent = Intent(ACTION_VIEW).apply {
        data = eventUri
        putExtra(EXTRA_EVENT_BEGIN_TIME, alarm.instanceStartMillis)
        putExtra(EXTRA_EVENT_END_TIME, alarm.instanceEndMillis)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No calendar app found", LENGTH_SHORT).show()
    }
}
