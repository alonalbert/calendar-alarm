package com.calendaralarm.alarm

import android.app.AlarmManager
import android.app.AlarmManager.AlarmClockInfo
import android.app.AlarmManager.RTC_WAKEUP
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.PendingIntent.FLAG_UPDATE_CURRENT
import android.content.Context
import android.content.Context.ALARM_SERVICE
import android.content.Intent
import android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.S
import android.util.Log
import com.calendaralarm.alarm.AlarmExtras.ACTION_ALARM_TRIGGER
import com.calendaralarm.alarm.AlarmExtras.ACTION_PRE_ALARM_TRIGGER
import com.calendaralarm.alarm.AlarmExtras.EXTRA_EVENT_START_MILLIS
import com.calendaralarm.alarm.AlarmExtras.EXTRA_EVENT_TITLE
import com.calendaralarm.alarm.AlarmExtras.EXTRA_OCCURRENCE_KEY
import com.calendaralarm.alarm.AlarmExtras.EXTRA_REQUEST_CODE
import com.calendaralarm.alarm.AlarmExtras.EXTRA_RINGTONE_URI
import com.calendaralarm.alarm.AlarmExtras.EXTRA_RULE_NAME
import com.calendaralarm.alarm.AlarmExtras.EXTRA_SNOOZE_DURATION_MINUTES
import com.calendaralarm.data.db.ScheduledAlarmEntity
import com.calendaralarm.ui.MainActivity

interface AlarmScheduler {
    fun canScheduleExactAlarms(): Boolean
    fun scheduleAlarm(alarm: ScheduledAlarmEntity)
    fun scheduleSnoozeAlarm(alarm: ScheduledAlarmEntity, snoozeTriggerMillis: Long)
    fun schedulePreAlarmNotification(alarm: ScheduledAlarmEntity, preAlarmTriggerMillis: Long)
    fun showPreAlarmNow(alarm: ScheduledAlarmEntity): Boolean
    fun cancelPreAlarmNotification(requestCode: Int)
    fun cancelAllFor(alarm: ScheduledAlarmEntity)
}

class AndroidAlarmScheduler(
    private val context: Context,
    private val notifications: AlarmNotifications,
) : AlarmScheduler {

    private val alarmManager: AlarmManager
        get() = context.getSystemService(ALARM_SERVICE) as AlarmManager

    override fun canScheduleExactAlarms(): Boolean {
        return if (SDK_INT >= S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    override fun scheduleAlarm(alarm: ScheduledAlarmEntity) {
        scheduleAlarmClockInternal(
            alarm = alarm,
            triggerMillis = alarm.alarmTriggerMillis,
            isSnooze = false,
        )
    }

    override fun scheduleSnoozeAlarm(alarm: ScheduledAlarmEntity, snoozeTriggerMillis: Long) {
        scheduleAlarmClockInternal(
            alarm = alarm,
            triggerMillis = snoozeTriggerMillis,
            isSnooze = true,
        )
    }

    override fun schedulePreAlarmNotification(
        alarm: ScheduledAlarmEntity,
        preAlarmTriggerMillis: Long,
    ) {
        val pendingIntent = buildPreAlarmPendingIntent(alarm)
        try {
            if (canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(
                    RTC_WAKEUP,
                    preAlarmTriggerMillis,
                    pendingIntent,
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    RTC_WAKEUP,
                    preAlarmTriggerMillis,
                    pendingIntent,
                )
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm permission denied for pre-alarm; falling back to inexact", e)
            alarmManager.setAndAllowWhileIdle(
                RTC_WAKEUP,
                preAlarmTriggerMillis,
                pendingIntent,
            )
        }
    }

    override fun showPreAlarmNow(alarm: ScheduledAlarmEntity): Boolean {
        return notifications.showPreAlarmNotification(alarm)
    }

    override fun cancelPreAlarmNotification(requestCode: Int) {
        notifications.cancelPreAlarmNotification(requestCode)
    }

    override fun cancelAllFor(alarm: ScheduledAlarmEntity) {
        alarmManager.cancel(buildAlarmPendingIntent(alarm, isSnooze = false))
        alarmManager.cancel(buildAlarmPendingIntent(alarm, isSnooze = true))
        alarmManager.cancel(buildPreAlarmPendingIntent(alarm))
        notifications.cancelPreAlarmNotification(alarm.requestCode)
    }

    private fun scheduleAlarmClockInternal(
        alarm: ScheduledAlarmEntity,
        triggerMillis: Long,
        isSnooze: Boolean,
    ) {
        val operationIntent = buildAlarmPendingIntent(alarm, isSnooze)
        val showIntent = PendingIntent.getActivity(
            context,
            alarm.requestCode,
            Intent(context, MainActivity::class.java).apply {
                flags = FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_CLEAR_TOP
            },
            FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
        )

        try {
            if (canScheduleExactAlarms()) {
                val alarmClockInfo = AlarmClockInfo(triggerMillis, showIntent)
                alarmManager.setAlarmClock(alarmClockInfo, operationIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(
                    RTC_WAKEUP,
                    triggerMillis,
                    operationIntent,
                )
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm permission denied for alarm clock; falling back to inexact", e)
            alarmManager.setAndAllowWhileIdle(
                RTC_WAKEUP,
                triggerMillis,
                operationIntent,
            )
        }
    }

    private fun buildAlarmPendingIntent(
        alarm: ScheduledAlarmEntity,
        isSnooze: Boolean,
    ): PendingIntent {
        val intent = Intent(context, AlarmTriggerReceiver::class.java).apply {
            action = ACTION_ALARM_TRIGGER
            putExtra(EXTRA_OCCURRENCE_KEY, alarm.occurrenceKey)
            putExtra(EXTRA_EVENT_TITLE, alarm.eventTitle)
            putExtra(EXTRA_EVENT_START_MILLIS, alarm.instanceStartMillis)
            putExtra(EXTRA_RULE_NAME, alarm.matchedRuleName)
            putExtra(EXTRA_RINGTONE_URI, alarm.ringtoneUri)
            putExtra(EXTRA_REQUEST_CODE, alarm.requestCode)
            alarm.snoozeDurationMinutes?.let { putExtra(EXTRA_SNOOZE_DURATION_MINUTES, it) }
        }
        val reqCode = if (isSnooze) alarm.requestCode + SNOOZE_CODE_OFFSET else alarm.requestCode
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
        )
    }

    private fun buildPreAlarmPendingIntent(alarm: ScheduledAlarmEntity): PendingIntent {
        val intent = Intent(context, PreAlarmReceiver::class.java).apply {
            action = ACTION_PRE_ALARM_TRIGGER
            putExtra(EXTRA_OCCURRENCE_KEY, alarm.occurrenceKey)
        }
        return PendingIntent.getBroadcast(
            context,
            alarm.requestCode + PRE_ALARM_CODE_OFFSET,
            intent,
            FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "AndroidAlarmScheduler"
        private const val PRE_ALARM_CODE_OFFSET = 500_000_000
        private const val SNOOZE_CODE_OFFSET = 1_000_000_000
    }
}
