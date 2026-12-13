package com.calendaralarm.ui.ringing

import android.app.KeyguardManager
import android.content.Intent
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.O_MR1
import android.os.Bundle
import android.text.format.DateFormat
import android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
import android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Arrangement.SpaceBetween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment.Companion.CenterHorizontally
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign.Companion.Center
import androidx.compose.ui.text.style.TextOverflow.Companion.Ellipsis
import androidx.compose.ui.unit.dp
import com.calendaralarm.alarm.AlarmActionReceiver
import com.calendaralarm.alarm.AlarmExtras.ACTION_DISMISS_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_SNOOZE_ALARM
import com.calendaralarm.alarm.AlarmExtras.EXTRA_EVENT_START_MILLIS
import com.calendaralarm.alarm.AlarmExtras.EXTRA_EVENT_TITLE
import com.calendaralarm.alarm.AlarmExtras.EXTRA_OCCURRENCE_KEY
import com.calendaralarm.alarm.AlarmExtras.EXTRA_RULE_NAME
import com.calendaralarm.alarm.AlarmExtras.EXTRA_SNOOZE_DURATION_MINUTES
import com.calendaralarm.alarm.AlarmPlaybackService
import com.calendaralarm.data.settings.SettingsRepository
import com.calendaralarm.ui.theme.AppIcons.AlarmOff
import com.calendaralarm.ui.theme.AppIcons.Snooze
import com.calendaralarm.ui.theme.CalendarAlarmTheme
import kotlinx.coroutines.delay
import org.koin.android.ext.android.inject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Full-screen lock-screen alarm UI styled after Google Clock.
 * Displays live digital time, calendar event details, a slide-to-snooze/stop control,
 * and accessible button controls.
 */
class AlarmRingingActivity : ComponentActivity() {

    private val settingsRepository: SettingsRepository by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWindow()
        enableEdgeToEdge()

        val initialOccurrenceKey = intent.getStringExtra(EXTRA_OCCURRENCE_KEY).orEmpty()
        val initialTitle = intent.getStringExtra(EXTRA_EVENT_TITLE) ?: "Calendar Alarm"
        val initialEventStart = intent.getLongExtra(EXTRA_EVENT_START_MILLIS, 0L)
        val initialRuleName = intent.getStringExtra(EXTRA_RULE_NAME).orEmpty()
        val initialSnoozeMinutes = intent.getIntExtra(EXTRA_SNOOZE_DURATION_MINUTES, -1)
            .takeIf { it > 0 }

        setContent {
            CalendarAlarmTheme(forceDark = true) {
                val activeAlarm by AlarmPlaybackService.activeAlarm.collectAsState()
                val settings by settingsRepository.settingsFlow.collectAsState(initial = null)

                val occurrenceKey = activeAlarm?.occurrenceKey ?: initialOccurrenceKey
                val title = activeAlarm?.eventTitle ?: initialTitle
                val eventStartMillis = activeAlarm?.eventStartMillis ?: initialEventStart
                val ruleName = activeAlarm?.ruleName ?: initialRuleName
                val snoozeOverride = (activeAlarm?.snoozeDurationMinutes ?: initialSnoozeMinutes)?.minutes
                val snoozeDuration = snoozeOverride ?: settings?.snoozeDuration ?: 5.minutes

                // Auto-close if dismissed/snoozed from the notification shade or auto-silenced
                var sawActiveAlarm by remember { mutableStateOf(activeAlarm != null) }
                LaunchedEffect(activeAlarm) {
                    if (activeAlarm != null) {
                        sawActiveAlarm = true
                    } else if (sawActiveAlarm) {
                        finishAndRemoveTask()
                    }
                }

                AlarmRingingScreen(
                    eventTitle = title,
                    eventStartMillis = eventStartMillis,
                    ruleName = ruleName,
                    snoozeDuration = snoozeDuration,
                    onSnooze = {
                        sendAlarmAction(ACTION_SNOOZE_ALARM, occurrenceKey)
                        finishAndRemoveTask()
                    },
                    onDismiss = {
                        sendAlarmAction(ACTION_DISMISS_ALARM, occurrenceKey)
                        finishAndRemoveTask()
                    },
                )
            }
        }
    }

    private fun configureLockScreenWindow() {
        if (SDK_INT >= O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val keyguardManager = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
            keyguardManager.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                FLAG_SHOW_WHEN_LOCKED or
                    FLAG_TURN_SCREEN_ON or
                    FLAG_DISMISS_KEYGUARD,
            )
        }
        window.addFlags(FLAG_KEEP_SCREEN_ON)
    }

    private fun sendAlarmAction(action: String, occurrenceKey: String) {
        val broadcast = Intent(this, AlarmActionReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_OCCURRENCE_KEY, occurrenceKey)
        }
        sendBroadcast(broadcast)
    }
}

@Composable
private fun AlarmRingingScreen(
    eventTitle: String,
    eventStartMillis: Long,
    ruleName: String,
    snoozeDuration: Duration,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1.seconds)
        }
    }

    val currentTimeText = remember(nowMillis) {
        DateFormat.getTimeFormat(context).format(Date(nowMillis))
    }
    val currentDateText = remember(nowMillis / 1.minutes.inWholeMilliseconds) {
        SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(Date(nowMillis))
    }
    val eventStartText = remember(eventStartMillis) {
        if (eventStartMillis > 0L) {
            "Starts at ${DateFormat.getTimeFormat(context).format(Date(eventStartMillis))}"
        } else {
            ""
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 32.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = CenterHorizontally,
                verticalArrangement = SpaceBetween,
            ) {
                // Top: Current date + huge Google Clock digital time
                Column(
                    horizontalAlignment = CenterHorizontally,
                    modifier = Modifier.padding(top = 24.dp),
                ) {
                    Text(
                        text = currentDateText,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = currentTimeText,
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }

                // Middle: Calendar Event Card
                Column(
                    horizontalAlignment = CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                ) {
                    if (ruleName.isNotBlank()) {
                        AssistChip(
                            onClick = {},
                            enabled = false,
                            label = { Text(ruleName) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Rounded.DateRange,
                                    contentDescription = null,
                                )
                            },
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    Text(
                        text = eventTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = Center,
                        maxLines = 3,
                        overflow = Ellipsis,
                    )

                    if (eventStartText.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = eventStartText,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                // Bottom: Google Clock slide pill + accessible quick action buttons
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SlideAlarmControl(
                        onSnooze = onSnooze,
                        onDismiss = onDismiss,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onSnooze,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(26.dp),
                        ) {
                            Icon(Snooze, contentDescription = null)
                            Spacer(modifier = Modifier.padding(4.dp))
                            Text("Snooze ${snoozeDuration.inWholeMinutes}m")
                        }

                        Button(
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(26.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            Icon(AlarmOff, contentDescription = null)
                            Spacer(modifier = Modifier.padding(4.dp))
                            Text("Dismiss")
                        }
                    }
                }
            }
        }
    }
}
