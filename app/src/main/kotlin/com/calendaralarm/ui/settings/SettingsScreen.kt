package com.calendaralarm.ui.settings

import android.Manifest.permission.POST_NOTIFICATIONS
import android.annotation.SuppressLint
import android.app.Activity.RESULT_OK
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context.ALARM_SERVICE
import android.content.Context.NOTIFICATION_SERVICE
import android.content.Context.POWER_SERVICE
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.media.RingtoneManager
import android.media.RingtoneManager.ACTION_RINGTONE_PICKER
import android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI
import android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI
import android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT
import android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT
import android.media.RingtoneManager.EXTRA_RINGTONE_TITLE
import android.media.RingtoneManager.EXTRA_RINGTONE_TYPE
import android.media.RingtoneManager.TYPE_ALARM
import android.net.Uri
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.S
import android.os.Build.VERSION_CODES.TIRAMISU
import android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
import android.os.PowerManager
import android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT
import android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
import android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType.Companion.Number
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle.Event.ON_RESUME
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.calendaralarm.ui.theme.AppIcons.MusicNote
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import androidx.core.net.toUri

private data class NumberDialogSpec(
    val title: String,
    val label: String,
    val currentValue: Int,
    val minValue: Int,
    val maxValue: Int,
    val onConfirm: (Int) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    permissionRefreshTick: Int,
    onRequestCalendarPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = state.settings

    var numberDialog by remember { mutableStateOf<NumberDialogSpec?>(null) }
    var resumeTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == ON_RESUME) {
                resumeTick++
                viewModel.refreshCalendars()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshCalendars()
    }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = StartActivityForResult(),
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val pickedUri: Uri? = if (SDK_INT >= TIRAMISU) {
                result.data?.getParcelableExtra(EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(EXTRA_RINGTONE_PICKED_URI)
            }
            if (pickedUri != null) {
                val title = RingtoneManager.getRingtone(context, pickedUri)?.getTitle(context)
                    ?: "Custom ringtone"
                viewModel.updateDefaultRingtone(pickedUri.toString(), title)
            } else {
                viewModel.updateDefaultRingtone(null, "System default alarm")
            }
        }
    }

    val hasNotificationPerm = remember(resumeTick, permissionRefreshTick, state.hasCalendarPermission) {
        val hasRuntimePermission = if (SDK_INT >= TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                POST_NOTIFICATIONS,
            ) == PERMISSION_GRANTED
        } else {
            true
        }
        hasRuntimePermission && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    val canExactAlarm = remember(resumeTick, permissionRefreshTick, state.hasCalendarPermission) {
        if (SDK_INT >= S) {
            (context.getSystemService(ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        } else {
            true
        }
    }
    val canFullScreen = remember(resumeTick, permissionRefreshTick, state.hasCalendarPermission) {
        if (SDK_INT >= UPSIDE_DOWN_CAKE) {
            (context.getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .canUseFullScreenIntent()
        } else {
            true
        }
    }
    val ignoringBatteryOpt = remember(resumeTick, permissionRefreshTick, state.hasCalendarPermission) {
        (context.getSystemService(POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Settings") })
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Section 1: Global Alarm Defaults
            item {
                SettingsSectionCard(title = "Global Alarm Defaults") {
                    SettingsRow(
                        title = "Default reminder time",
                        subtitle = "${settings.defaultLeadTime.inWholeMinutes} minutes before event start",
                        onClick = {
                            numberDialog = NumberDialogSpec(
                                title = "Default Reminder Time",
                                label = "Minutes before event start",
                                currentValue = settings.defaultLeadTime.inWholeMinutes.toInt(),
                                minValue = 0,
                                maxValue = 1440,
                                onConfirm = { viewModel.updateDefaultLeadTime(it.minutes) },
                            )
                        },
                    )
                    HorizontalDivider()
                    SettingsRow(
                        title = "Default pre-alarm notification",
                        subtitle = if (settings.defaultPreAlarmNotification == Duration.ZERO) {
                            "Disabled (overridable per rule)"
                        } else {
                            "${settings.defaultPreAlarmNotification.inWholeMinutes} minutes before alarm fires"
                        },
                        onClick = {
                            numberDialog = NumberDialogSpec(
                                title = "Pre-Alarm Notification",
                                label = "Minutes before alarm (0 = off)",
                                currentValue = settings.defaultPreAlarmNotification.inWholeMinutes.toInt(),
                                minValue = 0,
                                maxValue = 1440,
                                onConfirm = { viewModel.updateDefaultPreAlarmNotification(it.minutes) },
                            )
                        },
                    )
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val pickerIntent = Intent(ACTION_RINGTONE_PICKER).apply {
                                    putExtra(EXTRA_RINGTONE_TYPE, TYPE_ALARM)
                                    putExtra(EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                    putExtra(EXTRA_RINGTONE_SHOW_SILENT, false)
                                    putExtra(EXTRA_RINGTONE_TITLE, "Default Alarm Ringtone")
                                    val current = settings.defaultRingtoneUri?.toUri()
                                        ?: RingtoneManager.getDefaultUri(TYPE_ALARM)
                                    putExtra(EXTRA_RINGTONE_EXISTING_URI, current)
                                }
                                ringtonePickerLauncher.launch(pickerIntent)
                            }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = SpaceBetween,
                        verticalAlignment = CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Default alarm ringtone", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = settings.defaultRingtoneTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Section 2: Alarm Behavior (Google Clock-style)
            item {
                SettingsSectionCard(title = "Alarm Behavior") {
                    SettingsRow(
                        title = "Snooze length",
                        subtitle = "${settings.snoozeDuration.inWholeMinutes} minutes",
                        onClick = {
                            numberDialog = NumberDialogSpec(
                                title = "Snooze Length",
                                label = "Minutes",
                                currentValue = settings.snoozeDuration.inWholeMinutes.toInt(),
                                minValue = 1,
                                maxValue = 60,
                                onConfirm = { viewModel.updateSnoozeDuration(it.minutes) },
                            )
                        },
                    )
                    HorizontalDivider()
                    SettingsRow(
                        title = "Silence after",
                        subtitle = "${settings.autoSilenceDuration.inWholeMinutes} minutes",
                        onClick = {
                            numberDialog = NumberDialogSpec(
                                title = "Auto-Silence After",
                                label = "Minutes",
                                currentValue = settings.autoSilenceDuration.inWholeMinutes.toInt(),
                                minValue = 1,
                                maxValue = 60,
                                onConfirm = { viewModel.updateAutoSilenceDuration(it.minutes) },
                            )
                        },
                    )
                    HorizontalDivider()
                    SettingsSwitchRow(
                        title = "Vibrate on alarm",
                        subtitle = "Uses Android alarm vibration channel",
                        checked = settings.vibrateEnabled,
                        onCheckedChange = viewModel::updateVibrateEnabled,
                    )
                    HorizontalDivider()
                    SettingsSwitchRow(
                        title = "Gradually increase volume",
                        subtitle = "Ramp alarm volume smoothly over 30 seconds",
                        checked = settings.gradualVolumeEnabled,
                        onCheckedChange = viewModel::updateGradualVolumeEnabled,
                    )
                    HorizontalDivider()
                    SettingsRow(
                        title = "Sync lookahead window",
                        subtitle = "Next ${settings.lookaheadWindow.inWholeDays} days (recurring events mirror their RRULE)",
                        onClick = {
                            numberDialog = NumberDialogSpec(
                                title = "Lookahead Window",
                                label = "Days ahead to schedule",
                                currentValue = settings.lookaheadWindow.inWholeDays.toInt(),
                                minValue = 1,
                                maxValue = 60,
                                onConfirm = { viewModel.updateLookaheadWindow(it.days) },
                            )
                        },
                    )
                }
            }

            // Section 3: Monitored Calendars
            item {
                SettingsSectionCard(title = "Monitored Calendars") {
                    if (!state.hasCalendarPermission) {
                        Text(
                            text = "Grant calendar permission to choose which calendars are monitored.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (state.calendars.isEmpty()) {
                        Text(
                            text = "No calendars found on this device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = SpaceBetween,
                            verticalAlignment = CenterVertically,
                        ) {
                            Text(
                                text = if (settings.selectedCalendarIds == null) {
                                    "Default: all visible Google Calendars"
                                } else {
                                    "Custom selection (${settings.selectedCalendarIds.size} selected)"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (settings.selectedCalendarIds != null) {
                                TextButton(onClick = viewModel::resetCalendarsToGoogleDefault) {
                                    Text("Reset")
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        state.calendars.forEachIndexed { index, cal ->
                            val isSelected = if (settings.selectedCalendarIds == null) {
                                cal.isGoogleCalendar && cal.isVisible
                            } else {
                                cal.id in settings.selectedCalendarIds
                            }
                            if (index > 0) HorizontalDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.toggleCalendar(cal.id, !isSelected) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(Color(cal.color)),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = cal.displayName.ifBlank { cal.accountName },
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    val tag = if (cal.isGoogleCalendar) "Google" else cal.accountType
                                    Text(
                                        text = "${cal.accountName} • $tag",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { checked -> viewModel.toggleCalendar(cal.id, checked) },
                                )
                            }
                        }
                    }
                }
            }

            // Section 4: Permissions & Reliability
            item {
                SettingsSectionCard(title = "Permissions & Reliability") {
                    PermissionStatusRow(
                        title = "Calendar access",
                        granted = state.hasCalendarPermission,
                        actionLabel = "Grant",
                        onAction = onRequestCalendarPermission,
                    )
                    HorizontalDivider()
                    PermissionStatusRow(
                        title = "Notifications",
                        granted = hasNotificationPerm,
                        actionLabel = "Grant",
                        onAction = onRequestNotificationPermission,
                    )
                    HorizontalDivider()
                    PermissionStatusRow(
                        title = "Alarms & reminders (exact)",
                        granted = canExactAlarm,
                        actionLabel = "Settings",
                        onAction = {
                            if (SDK_INT >= S) {
                                val intent = Intent(ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                    data = "package:${context.packageName}".toUri()
                                }
                                context.startActivity(intent)
                            }
                        },
                    )
                    if (SDK_INT >= UPSIDE_DOWN_CAKE) {
                        HorizontalDivider()
                        PermissionStatusRow(
                            title = "Full-screen alarm screen",
                            granted = canFullScreen,
                            actionLabel = "Settings",
                            onAction = {
                                val intent = Intent(ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                                    data = "package:${context.packageName}".toUri()
                                }
                                context.startActivity(intent)
                            },
                        )
                    }
                    HorizontalDivider()
                    PermissionStatusRow(
                        title = "Unrestricted background battery",
                        granted = ignoringBatteryOpt,
                        actionLabel = "Allow",
                        onAction = {
                            @SuppressLint("BatteryLife")
                            val intent = Intent(ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = "package:${context.packageName}".toUri()
                            }
                            context.startActivity(intent)
                        },
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    numberDialog?.let { spec ->
        var text by remember(spec) { mutableStateOf(spec.currentValue.toString()) }
        AlertDialog(
            onDismissRequest = { numberDialog = null },
            title = { Text(spec.title) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { input -> text = input.filter { it.isDigit() } },
                    label = { Text(spec.label) },
                    keyboardOptions = KeyboardOptions(keyboardType = Number),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = text.toIntOrNull()?.coerceIn(spec.minValue, spec.maxValue)
                        if (parsed != null) {
                            spec.onConfirm(parsed)
                        }
                        numberDialog = null
                    },
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { numberDialog = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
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
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = SpaceBetween,
        verticalAlignment = CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = SpaceBetween,
        verticalAlignment = CenterVertically,
    ) {
        Row(
            verticalAlignment = CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = if (granted) Rounded.CheckCircle else Rounded.Warning,
                contentDescription = null,
                tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(20.dp),
            )
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
        }
        if (granted) {
            Text(
                text = "Active",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            OutlinedButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
