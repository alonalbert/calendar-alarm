package com.calendaralarm.alarm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
import android.media.AudioAttributes
import android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.RingtoneManager.TYPE_ALARM
import android.media.RingtoneManager.TYPE_NOTIFICATION
import android.media.RingtoneManager.TYPE_RINGTONE
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.Q
import android.os.Build.VERSION_CODES.S
import android.os.Build.VERSION_CODES.TIRAMISU
import android.os.IBinder
import android.os.PowerManager
import android.os.PowerManager.PARTIAL_WAKE_LOCK
import android.os.PowerManager.WakeLock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.net.toUri
import com.calendaralarm.alarm.AlarmExtras.ACTION_START_PLAYBACK
import com.calendaralarm.alarm.AlarmExtras.ACTION_STOP_PLAYBACK
import com.calendaralarm.alarm.AlarmExtras.EXTRA_EVENT_START_MILLIS
import com.calendaralarm.alarm.AlarmExtras.EXTRA_EVENT_TITLE
import com.calendaralarm.alarm.AlarmExtras.EXTRA_OCCURRENCE_KEY
import com.calendaralarm.alarm.AlarmExtras.EXTRA_REQUEST_CODE
import com.calendaralarm.alarm.AlarmExtras.EXTRA_RINGTONE_URI
import com.calendaralarm.alarm.AlarmExtras.EXTRA_RULE_NAME
import com.calendaralarm.alarm.AlarmExtras.EXTRA_SNOOZE_DURATION_MINUTES
import com.calendaralarm.alarm.AlarmNotifications.Companion.FOREGROUND_RINGING_NOTIFICATION_ID
import com.calendaralarm.data.db.AlarmStatus.DISMISSED
import com.calendaralarm.data.db.ScheduledAlarmDao
import com.calendaralarm.data.settings.SettingsRepository
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

data class ActiveAlarmState(
    val occurrenceKey: String,
    val eventTitle: String,
    val eventStartMillis: Long,
    val ruleName: String,
    val requestCode: Int,
    val snoozeDurationMinutes: Int? = null,
)

/**
 * Foreground service that drives alarm playback on Android's Alarm audio channel (USAGE_ALARM),
 * manages WakeLock, audio focus, crescendo volume ramp, vibration, and auto-silence timeout.
 */
class AlarmPlaybackService : Service() {

    private val notifications: AlarmNotifications by inject()
    private val settingsRepository: SettingsRepository by inject()
    private val scheduledAlarmDao: ScheduledAlarmDao by inject()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var mediaPlayer: MediaPlayer? = null
    private var wakeLock: WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var crescendoJob: Job? = null
    private var autoSilenceJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_PLAYBACK -> {
                stopPlaybackAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START_PLAYBACK, null -> {
                val occurrenceKey = intent?.getStringExtra(EXTRA_OCCURRENCE_KEY)
                val eventTitle = intent?.getStringExtra(EXTRA_EVENT_TITLE) ?: "Calendar Alarm"
                val eventStartMillis = intent?.getLongExtra(EXTRA_EVENT_START_MILLIS, 0L) ?: 0L
                val ruleName = intent?.getStringExtra(EXTRA_RULE_NAME).orEmpty()
                val ringtoneUriString = intent?.getStringExtra(EXTRA_RINGTONE_URI)
                val requestCode = intent?.getIntExtra(EXTRA_REQUEST_CODE, 1) ?: 1
                val snoozeDurationMinutes = intent?.getIntExtra(EXTRA_SNOOZE_DURATION_MINUTES, -1)
                    ?.takeIf { it > 0 }

                if (occurrenceKey == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                val activeState = ActiveAlarmState(
                    occurrenceKey = occurrenceKey,
                    eventTitle = eventTitle,
                    eventStartMillis = eventStartMillis,
                    ruleName = ruleName,
                    requestCode = requestCode,
                    snoozeDurationMinutes = snoozeDurationMinutes,
                )
                _activeAlarm.value = activeState

                if (!notifications.canPostNotifications()) {
                    Log.w(TAG, "Starting ringing foreground service while notifications are disabled; ringing notification and full-screen UI will be suppressed by Android")
                }

                val notification = notifications.buildRingingNotification(
                    occurrenceKey = occurrenceKey,
                    eventTitle = eventTitle,
                    eventStartMillis = eventStartMillis,
                    ruleName = ruleName,
                    requestCode = requestCode,
                    snoozeDurationMinutes = snoozeDurationMinutes,
                )

                if (SDK_INT >= Q) {
                    startForeground(
                        FOREGROUND_RINGING_NOTIFICATION_ID,
                        notification,
                        FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                    )
                } else {
                    startForeground(
                        FOREGROUND_RINGING_NOTIFICATION_ID,
                        notification,
                    )
                }

                startAlarmPlayback(ringtoneUriString, activeState)
            }
        }
        return START_NOT_STICKY
    }

    private fun startAlarmPlayback(ringtoneUriString: String?, alarmState: ActiveAlarmState) {
        stopAudioAndVibration()
        acquireWakeLock()

        serviceScope.launch {
            val settings = settingsRepository.getSettings()
            requestAlarmAudioFocus()
            startMediaPlayer(ringtoneUriString, gradualVolume = settings.gradualVolumeEnabled)
            if (settings.vibrateEnabled) {
                startVibration()
            }

            autoSilenceJob?.cancel()
            autoSilenceJob = launch {
                val autoSilence = settings.autoSilenceDuration.coerceAtLeast(1.minutes)
                delay(autoSilence)
                Log.i(TAG, "Auto-silencing alarm ${alarmState.occurrenceKey} after $autoSilence")
                scheduledAlarmDao.updateStatus(alarmState.occurrenceKey, DISMISSED)
                notifications.showMissedAlarmNotification(
                    eventTitle = alarmState.eventTitle,
                    eventStartMillis = alarmState.eventStartMillis,
                    requestCode = alarmState.requestCode,
                )
                stopPlaybackAndSelf()
            }
        }
    }

    private fun startMediaPlayer(ringtoneUriString: String?, gradualVolume: Boolean) {
        val primaryUri = ringtoneUriString?.takeIf { it.isNotBlank() }?.toUri()
        val fallbackUri = RingtoneManager.getDefaultUri(TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(TYPE_RINGTONE)

        val candidates = listOfNotNull(primaryUri, fallbackUri).distinct()
        val alarmAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(CONTENT_TYPE_SONIFICATION)
            .build()

        for (uri in candidates) {
            try {
                val player = MediaPlayer().apply {
                    setAudioAttributes(alarmAttributes)
                    setDataSource(this@AlarmPlaybackService, uri)
                    isLooping = true
                    prepare()
                    if (gradualVolume) {
                        setVolume(0.08f, 0.08f)
                    } else {
                        setVolume(1.0f, 1.0f)
                    }
                    start()
                }
                mediaPlayer = player
                if (gradualVolume) {
                    startCrescendo(player)
                }
                return
            } catch (e: Exception) {
                Log.w(TAG, "Failed to play alarm URI $uri, trying fallback", e)
            }
        }
    }

    private fun startCrescendo(player: MediaPlayer) {
        crescendoJob?.cancel()
        crescendoJob = serviceScope.launch {
            val steps = 30
            for (step in 1..steps) {
                delay(1.seconds)
                val volume = (0.08f + (0.92f * step / steps)).coerceAtMost(1.0f)
                try {
                    if (player.isPlaying) {
                        player.setVolume(volume, volume)
                    } else {
                        break
                    }
                } catch (_: IllegalStateException) {
                    break
                }
            }
        }
    }

    private fun requestAlarmAudioFocus() {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(CONTENT_TYPE_SONIFICATION)
            .build()
        val focusRequest = AudioFocusRequest.Builder(AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(false)
            .build()
        audioFocusRequest = focusRequest
        audioManager.requestAudioFocus(focusRequest)
    }

    private fun abandonAlarmAudioFocus() {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        audioFocusRequest = null
    }

    private fun startVibration() {
        val vibrator = getVibrator() ?: return
        if (!vibrator.hasVibrator()) return
        val pattern = longArrayOf(0L, 500L, 500L)
        val effect = VibrationEffect.createWaveform(pattern, 0)
        if (SDK_INT >= TIRAMISU) {
            val attrs = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_ALARM)
                .build()
            vibrator.vibrate(effect, attrs)
        } else {
            @Suppress("DEPRECATION")
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(CONTENT_TYPE_SONIFICATION)
                .build()
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, attrs)
        }
    }

    private fun stopVibration() {
        getVibrator()?.cancel()
    }

    private fun getVibrator(): Vibrator? {
        return if (SDK_INT >= S) {
            val manager = getSystemService(VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PARTIAL_WAKE_LOCK,
            "CalendarAlarm:AlarmPlaybackWakeLock",
        ).apply {
            setReferenceCounted(false)
            acquire(15.minutes.inWholeMilliseconds)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
    }

    private fun stopAudioAndVibration() {
        crescendoJob?.cancel()
        crescendoJob = null
        autoSilenceJob?.cancel()
        autoSilenceJob = null

        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
            } catch (_: IllegalStateException) {
            }
            try {
                player.release()
            } catch (_: Exception) {
            }
        }
        mediaPlayer = null
        stopVibration()
        abandonAlarmAudioFocus()
        releaseWakeLock()
    }

    private fun stopPlaybackAndSelf() {
        stopAudioAndVibration()
        _activeAlarm.value = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopAudioAndVibration()
        _activeAlarm.value = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AlarmPlaybackService"

        private val _activeAlarm = MutableStateFlow<ActiveAlarmState?>(null)
        val activeAlarm: StateFlow<ActiveAlarmState?> = _activeAlarm.asStateFlow()

        fun stop(context: Context) {
            val intent = Intent(context, AlarmPlaybackService::class.java).apply {
                action = ACTION_STOP_PLAYBACK
            }
            context.startService(intent)
        }
    }
}
