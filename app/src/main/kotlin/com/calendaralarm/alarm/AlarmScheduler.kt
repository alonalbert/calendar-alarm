package com.calendaralarm.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.calendaralarm.data.db.ScheduledAlarmEntity
import com.calendaralarm.ui.MainActivity

interface AlarmScheduler {
    fun canScheduleExactAlarms(): Boolean
    fun scheduleAlarm(alarm: ScheduledAlarmEntity)
    fun scheduleSnoozeAlarm(alarm: ScheduledAlarmEntity, snoozeTriggerMillis: Long)
    fun schedulePreAlarmNotification(alarm: ScheduledAlarmEntity, preAlarmTriggerMillis: Long)
    fun showPreAlarmNow(alarm: ScheduledAlarmEntity): Boolean
    fun cancelAllFor(alarm: ScheduledAlarmEntity)
}

class AndroidAlarmScheduler(
    private val context: Context,
    private val notifications: AlarmNotifications,
) : AlarmScheduler {

    private val alarmManager: AlarmManager
        get() = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    override fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
                    AlarmManager.RTC_WAKEUP,
                    preAlarmTriggerMillis,
                    pendingIntent,
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    preAlarmTriggerMillis,
                    pendingIntent,
                )
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm permission denied for pre-alarm; falling back to inexact", e)
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                preAlarmTriggerMillis,
                pendingIntent,
            )
        }
    }

    override fun showPreAlarmNow(alarm: ScheduledAlarmEntity): Boolean {
        return notifications.showPreAlarmNotification(alarm)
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
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        try {
            if (canScheduleExactAlarms()) {
                val alarmClockInfo = AlarmManager.AlarmClockInfo(triggerMillis, showIntent)
                alarmManager.setAlarmClock(alarmClockInfo, operationIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerMillis,
                    operationIntent,
                )
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm permission denied for alarm clock; falling back to inexact", e)
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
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
            action = AlarmExtras.ACTION_ALARM_TRIGGER
            putExtra(AlarmExtras.EXTRA_OCCURRENCE_KEY, alarm.occurrenceKey)
            putExtra(AlarmExtras.EXTRA_EVENT_TITLE, alarm.eventTitle)
            putExtra(AlarmExtras.EXTRA_EVENT_START_MILLIS, alarm.instanceStartMillis)
            putExtra(AlarmExtras.EXTRA_ALARM_TRIGGER_MILLIS, alarm.alarmTriggerMillis)
            putExtra(AlarmExtras.EXTRA_RULE_NAME, alarm.matchedRuleName)
            putExtra(AlarmExtras.EXTRA_RINGTONE_URI, alarm.ringtoneUri)
            putExtra(AlarmExtras.EXTRA_REQUEST_CODE, alarm.requestCode)
            putExtra(AlarmExtras.EXTRA_IS_SNOOZE, isSnooze)
        }
        val reqCode = if (isSnooze) alarm.requestCode + SNOOZE_CODE_OFFSET else alarm.requestCode
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildPreAlarmPendingIntent(alarm: ScheduledAlarmEntity): PendingIntent {
        val intent = Intent(context, PreAlarmReceiver::class.java).apply {
            action = AlarmExtras.ACTION_PRE_ALARM_TRIGGER
            putExtra(AlarmExtras.EXTRA_OCCURRENCE_KEY, alarm.occurrenceKey)
            putExtra(AlarmExtras.EXTRA_REQUEST_CODE, alarm.requestCode)
        }
        return PendingIntent.getBroadcast(
            context,
            alarm.requestCode + PRE_ALARM_CODE_OFFSET,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "AndroidAlarmScheduler"
        private const val PRE_ALARM_CODE_OFFSET = 500_000_000
        private const val SNOOZE_CODE_OFFSET = 1_000_000_000
    }
}
