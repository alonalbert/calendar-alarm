package com.calendaralarm.alarm

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.NotificationManager.IMPORTANCE_DEFAULT
import android.app.NotificationManager.IMPORTANCE_HIGH
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.content.Context
import android.content.Context.NOTIFICATION_SERVICE
import android.content.Intent
import android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.TIRAMISU
import android.text.format.DateFormat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationCompat.BigTextStyle
import androidx.core.app.NotificationCompat.Builder
import androidx.core.app.NotificationCompat.CATEGORY_ALARM
import androidx.core.app.NotificationCompat.CATEGORY_REMINDER
import androidx.core.app.NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
import androidx.core.app.NotificationCompat.PRIORITY_DEFAULT
import androidx.core.app.NotificationCompat.PRIORITY_MAX
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.calendaralarm.R
import com.calendaralarm.alarm.AlarmExtras.ACTION_CANCEL_PRE_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_DISMISS_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_SNOOZE_ALARM
import com.calendaralarm.alarm.AlarmExtras.ACTION_SNOOZE_PRE_ALARM
import com.calendaralarm.alarm.AlarmExtras.EXTRA_EVENT_START_MILLIS
import com.calendaralarm.alarm.AlarmExtras.EXTRA_EVENT_TITLE
import com.calendaralarm.alarm.AlarmExtras.EXTRA_OCCURRENCE_KEY
import com.calendaralarm.alarm.AlarmExtras.EXTRA_REQUEST_CODE
import com.calendaralarm.alarm.AlarmExtras.EXTRA_RULE_NAME
import com.calendaralarm.alarm.AlarmExtras.EXTRA_SNOOZE_DURATION_MINUTES
import com.calendaralarm.data.db.ScheduledAlarmEntity
import com.calendaralarm.ui.MainActivity
import com.calendaralarm.ui.ringing.AlarmRingingActivity
import java.util.Date

class AlarmNotifications(
    private val context: Context,
) {
    private val notificationManager: NotificationManager
        get() = context.getSystemService(NOTIFICATION_SERVICE) as NotificationManager

    fun canPostNotifications(): Boolean {
        val hasRuntimePermission = if (SDK_INT >= TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                POST_NOTIFICATIONS,
            ) == PERMISSION_GRANTED
        } else {
            true
        }
        return hasRuntimePermission && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun ensureChannels() {
        val ringingChannel = NotificationChannel(
            CHANNEL_ALARM_RINGING,
            "Calendar Alarms",
            IMPORTANCE_HIGH,
        ).apply {
            description = "Full-screen calendar alarms ringing on the Alarm audio channel"
            // Sound & vibration are driven directly by AlarmPlaybackService on USAGE_ALARM
            setSound(null, null)
            enableVibration(false)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val preAlarmChannel = NotificationChannel(
            CHANNEL_PRE_ALARM,
            "Upcoming Alarm Notice",
            IMPORTANCE_DEFAULT,
        ).apply {
            description = "Shows shortly before an alarm fires with options to snooze or cancel it"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val missedChannel = NotificationChannel(
            CHANNEL_MISSED_ALARM,
            "Missed Alarms",
            IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifications when a calendar alarm timed out without being dismissed"
        }

        notificationManager.createNotificationChannels(
            listOf(ringingChannel, preAlarmChannel, missedChannel),
        )
    }

    fun buildRingingNotification(
        occurrenceKey: String,
        eventTitle: String,
        eventStartMillis: Long,
        ruleName: String,
        requestCode: Int,
        snoozeDurationMinutes: Int? = null,
    ): Notification {
        ensureChannels()

        val fullScreenIntent = Intent(context, AlarmRingingActivity::class.java).apply {
            flags = FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_NO_USER_ACTION
            putExtra(EXTRA_OCCURRENCE_KEY, occurrenceKey)
            putExtra(EXTRA_EVENT_TITLE, eventTitle)
            putExtra(EXTRA_EVENT_START_MILLIS, eventStartMillis)
            putExtra(EXTRA_RULE_NAME, ruleName)
            putExtra(EXTRA_REQUEST_CODE, requestCode)
            if (snoozeDurationMinutes != null) {
                putExtra(EXTRA_SNOOZE_DURATION_MINUTES, snoozeDurationMinutes)
            }
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            requestCode + OFFSET_FULLSCREEN,
            fullScreenIntent,
            FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
        )

        val snoozeIntent = Intent(context, AlarmActionReceiver::class.java).apply {
            action = ACTION_SNOOZE_ALARM
            putExtra(EXTRA_OCCURRENCE_KEY, occurrenceKey)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode + OFFSET_SNOOZE_ACTION,
            snoozeIntent,
            FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
        )

        val dismissIntent = Intent(context, AlarmActionReceiver::class.java).apply {
            action = ACTION_DISMISS_ALARM
            putExtra(EXTRA_OCCURRENCE_KEY, occurrenceKey)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode + OFFSET_DISMISS_ACTION,
            dismissIntent,
            FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
        )

        val startTimeText = formatTime(eventStartMillis)

        return Builder(context, CHANNEL_ALARM_RINGING)
            .setSmallIcon(R.drawable.ic_alarm_notification)
            .setContentTitle(eventTitle)
            .setContentText("Event starts at $startTimeText")
            .setPriority(PRIORITY_MAX)
            .setCategory(CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setForegroundServiceBehavior(FOREGROUND_SERVICE_IMMEDIATE)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setContentIntent(fullScreenPendingIntent)
            .addAction(0, "Snooze", snoozePendingIntent)
            .addAction(0, "Dismiss", dismissPendingIntent)
            .build()
    }

    fun showPreAlarmNotification(alarm: ScheduledAlarmEntity): Boolean {
        if (!canPostNotifications()) {
            Log.w(TAG, "Cannot show pre-alarm notification for ${alarm.occurrenceKey}: notifications disabled or permission denied")
            return false
        }
        ensureChannels()

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            alarm.requestCode + OFFSET_PRE_ALARM_OPEN,
            openAppIntent,
            FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
        )

        val snoozeIntent = Intent(context, AlarmActionReceiver::class.java).apply {
            action = ACTION_SNOOZE_PRE_ALARM
            putExtra(EXTRA_OCCURRENCE_KEY, alarm.occurrenceKey)
            putExtra(EXTRA_REQUEST_CODE, alarm.requestCode)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            alarm.requestCode + OFFSET_PRE_ALARM_SNOOZE,
            snoozeIntent,
            FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
        )

        val cancelIntent = Intent(context, AlarmActionReceiver::class.java).apply {
            action = ACTION_CANCEL_PRE_ALARM
            putExtra(EXTRA_OCCURRENCE_KEY, alarm.occurrenceKey)
            putExtra(EXTRA_REQUEST_CODE, alarm.requestCode)
        }
        val cancelPendingIntent = PendingIntent.getBroadcast(
            context,
            alarm.requestCode + OFFSET_PRE_ALARM_CANCEL,
            cancelIntent,
            FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
        )

        val alarmTimeText = formatTime(alarm.effectiveTriggerMillis)
        val eventTimeText = formatTime(alarm.instanceStartMillis)

        val notification = Builder(context, CHANNEL_PRE_ALARM)
            .setSmallIcon(R.drawable.ic_alarm_notification)
            .setContentTitle("Upcoming alarm: ${alarm.eventTitle}")
            .setContentText("Alarm at $alarmTimeText • Event starts at $eventTimeText")
            .setStyle(
                BigTextStyle().bigText(
                    "Alarm will ring at $alarmTimeText for \"${alarm.eventTitle}\" (starts at $eventTimeText).",
                ),
            )
            .setCategory(CATEGORY_REMINDER)
            .setPriority(PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppPendingIntent)
            .setOngoing(false)
            .addAction(0, "Snooze", snoozePendingIntent)
            .addAction(0, "Cancel alarm", cancelPendingIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context)
                .notify(preAlarmNotificationId(alarm.requestCode), notification)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "POST_NOTIFICATIONS not granted when showing pre-alarm notification", e)
            false
        }
    }

    fun cancelPreAlarmNotification(requestCode: Int) {
        NotificationManagerCompat.from(context).cancel(preAlarmNotificationId(requestCode))
    }

    fun showMissedAlarmNotification(eventTitle: String, eventStartMillis: Long, requestCode: Int) {
        if (!canPostNotifications()) {
            Log.w(TAG, "Cannot show missed alarm notification: notifications disabled or permission denied")
            return
        }
        ensureChannels()

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            requestCode + OFFSET_MISSED,
            openAppIntent,
            FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
        )

        val notification = Builder(context, CHANNEL_MISSED_ALARM)
            .setSmallIcon(R.drawable.ic_alarm_notification)
            .setContentTitle("Missed calendar alarm")
            .setContentText("$eventTitle (started at ${formatTime(eventStartMillis)})")
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context)
                .notify(missedAlarmNotificationId(requestCode), notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "POST_NOTIFICATIONS not granted when showing missed alarm notification", e)
        }
    }

    private fun formatTime(timeMillis: Long): String =
        DateFormat.getTimeFormat(context).format(Date(timeMillis))

    companion object {
        private const val TAG = "AlarmNotifications"

        const val CHANNEL_ALARM_RINGING = "alarm_ringing"
        const val CHANNEL_PRE_ALARM = "pre_alarm_notice"
        const val CHANNEL_MISSED_ALARM = "alarm_missed"

        const val FOREGROUND_RINGING_NOTIFICATION_ID = 10_001

        private const val OFFSET_FULLSCREEN = 100_000_000
        private const val OFFSET_SNOOZE_ACTION = 200_000_000
        private const val OFFSET_DISMISS_ACTION = 300_000_000
        private const val OFFSET_PRE_ALARM_OPEN = 400_000_000
        private const val OFFSET_PRE_ALARM_CANCEL = 500_000_000
        private const val OFFSET_MISSED = 600_000_000
        private const val OFFSET_PRE_ALARM_SNOOZE = 700_000_000

        fun preAlarmNotificationId(requestCode: Int): Int = 20_000 + (requestCode % 100_000)
        fun missedAlarmNotificationId(requestCode: Int): Int = 120_000 + (requestCode % 100_000)
    }
}
