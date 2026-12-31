package com.fajralarm.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.fajralarm.app.R
import com.fajralarm.app.data.AlarmRepository
import com.fajralarm.app.data.SoundCatalog
import com.fajralarm.app.ui.ringing.AlarmRingingActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AlarmService : Service() {

    private var mediaPlayer: MediaPlayer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var vibrator: Vibrator? = null
    private var isMuted: Boolean = false
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var volumeLockJob: Job? = null
    private var gentleWakeJob: Job? = null
    private var antiDismissWatchdogJob: Job? = null
    private var serviceWakeLock: PowerManager.WakeLock? = null
    private var currentAlarmId: String = ""
    private var currentSoundResName: String = "siren"
    private var currentLabel: String = "Wake Up"
    private var targetVolume: Float = 1.0f
    private var currentEffectiveVolume: Float = 1.0f
    private var currentLoudBoost: Boolean = true
    private var currentIsVibrate: Boolean = true
    private var currentIsPreview: Boolean = false
    private var currentIsWakeUpRetrigger: Boolean = false
    private var currentAlarmJson: String? = null

    companion object {
        private const val TAG = "AlarmService"
        const val CHANNEL_ID = "alarm_urgent_channel_v2"
        const val NOTIFICATION_ID = 9991
        const val ACTION_PAUSE_AUDIO = "ACTION_PAUSE_AUDIO"
        const val ACTION_RESUME_AUDIO = "ACTION_RESUME_AUDIO"
        const val ACTION_STOP_ALARM = "ACTION_STOP_ALARM"

        @Volatile
        var isAlarmCurrentlyRinging = false
            private set

        @Volatile
        var activeAlarmId: String = ""
            private set

        @Volatile
        var activeIsPreview: Boolean = false
            private set

        @Volatile
        var activeIsWakeUpRetrigger: Boolean = false
            private set

        @Volatile
        var activeAlarmJson: String? = null
            private set

        @Volatile
        var isActivityInForeground = false

        /**
         * Immediately clears ringing state synchronously to prevent watchdog race conditions,
         * then stops the foreground service reliably.
         */
        fun stopAlarmNow(context: Context) {
            isAlarmCurrentlyRinging = false
            activeAlarmId = ""
            activeIsPreview = false
            activeIsWakeUpRetrigger = false
            activeAlarmJson = null
            val appContext = context.applicationContext
            runCatching {
                appContext.stopService(Intent(appContext, AlarmService::class.java))
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            if (!isAlarmCurrentlyRinging) {
                stopSelf()
                return START_NOT_STICKY
            }
            return START_STICKY
        }

        when (intent.action) {
            ACTION_PAUSE_AUDIO -> {
                pauseAudio()
                return START_STICKY
            }
            ACTION_RESUME_AUDIO -> {
                resumeAudio()
                return START_STICKY
            }
            ACTION_STOP_ALARM -> {
                stopAlarm()
                return START_NOT_STICKY
            }
        }

        val alarmId = intent.getStringExtra("EXTRA_ALARM_ID") ?: ""
        val soundResName = intent.getStringExtra("EXTRA_SOUND_RES") ?: "siren"
        val label = intent.getStringExtra("EXTRA_LABEL") ?: "Wake Up"
        val gentleMinutes = intent.getIntExtra("EXTRA_GENTLE_MINUTES", 0)
        val isVibrate = intent.getBooleanExtra("EXTRA_VIBRATE", true)
        val volume = intent.getFloatExtra("EXTRA_VOLUME", 1.0f).coerceIn(0.05f, 1.0f)
        val isLoudBoost = intent.getBooleanExtra("EXTRA_LOUD_BOOST", true)

        currentAlarmId = alarmId
        activeAlarmId = alarmId
        currentSoundResName = soundResName
        currentLabel = label
        targetVolume = volume
        currentEffectiveVolume = volume
        currentLoudBoost = isLoudBoost
        currentIsVibrate = isVibrate
        currentIsPreview = intent.getBooleanExtra("EXTRA_IS_PREVIEW", false)
        currentIsWakeUpRetrigger = intent.getBooleanExtra("EXTRA_IS_WAKE_UP_RETRIGGER", false)
        currentAlarmJson = intent.getStringExtra("EXTRA_ALARM_JSON")
        activeIsPreview = currentIsPreview
        activeIsWakeUpRetrigger = currentIsWakeUpRetrigger
        activeAlarmJson = currentAlarmJson
        isAlarmCurrentlyRinging = true

        // Acquire CPU WakeLock for foreground ringing duration
        if (serviceWakeLock == null || serviceWakeLock?.isHeld != true) {
            try {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                serviceWakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "Fo2App:AlarmServiceLock"
                )
                serviceWakeLock?.acquire(600_000L) // 10 min max timeout
            } catch (e: Exception) {
                Log.e(TAG, "Failed to acquire service WakeLock", e)
            }
        }

        startForeground(NOTIFICATION_ID, buildNotification(label, alarmId))
        startAudioPlayback(soundResName, gentleMinutes, targetVolume, isLoudBoost)

        if (isVibrate) {
            startVibration()
        }

        // Start Volume Lock routine (forces STREAM_ALARM to max every 500ms)
        val repository = AlarmRepository(this)
        val globalSettings = repository.getGlobalSettings()
        if (globalSettings.isVolumeLockEnabled) {
            startVolumeLock()
        }

        // Start Relentless 400ms Anti-Dismiss Watchdog
        if (globalSettings.isPreventTurnOffEnabled) {
            startAntiDismissWatchdog(alarmId)
        }

        return START_STICKY
    }

    private fun startAntiDismissWatchdog(alarmId: String) {
        antiDismissWatchdogJob?.cancel()
        antiDismissWatchdogJob = serviceScope.launch {
            while (isActive && isAlarmCurrentlyRinging) {
                delay(400)
                if (!isActivityInForeground && isAlarmCurrentlyRinging) {
                    try {
                        val ringIntent = Intent(applicationContext, AlarmRingingActivity::class.java).apply {
                            putExtra("EXTRA_ALARM_ID", alarmId)
                            putExtra("EXTRA_IS_PREVIEW", currentIsPreview)
                            putExtra("EXTRA_IS_WAKE_UP_CHECK", false)
                            putExtra("EXTRA_IS_WAKE_UP_RETRIGGER", currentIsWakeUpRetrigger)
                            currentAlarmJson?.let { putExtra("EXTRA_ALARM_JSON", it) }
                            addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                            )
                        }
                        startActivity(ringIntent)
                    } catch (e: Exception) {
                        Log.w(TAG, "Watchdog unable to bring activity to front", e)
                    }
                }
            }
        }
    }

    private fun startAudioPlayback(soundResName: String, gentleMinutes: Int, maxVol: Float, loudBoost: Boolean) {
        try {
            runCatching { loudnessEnhancer?.release() }
            loudnessEnhancer = null
            mediaPlayer?.release()
            mediaPlayer = null

            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener { }
                    .build()
                audioFocusRequest = focusReq
                runCatching { audioManager.requestAudioFocus(focusReq) }
            }

            val repository = AlarmRepository(this)
            val player = SoundCatalog.createPreparedMediaPlayer(
                context = this,
                soundId = soundResName,
                repository = repository,
                useAlarmUsage = true,
                isLooping = true
            ) ?: return
            mediaPlayer = player

            if (loudBoost && player.audioSessionId != 0) {
                runCatching {
                    loudnessEnhancer = LoudnessEnhancer(player.audioSessionId).apply {
                        setTargetGain(1500) // +15dB loudness boost
                        enabled = true
                    }
                }.onFailure {
                    Log.w(TAG, "LoudnessEnhancer not supported on this device", it)
                }
            }

            if (gentleMinutes > 0) {
                // Gentle Wake-Up: Gradually ramp up volume to configured maxVol
                val initialVol = (maxVol * 0.05f).coerceAtLeast(0.02f)
                currentEffectiveVolume = initialVol
                player.setVolume(initialVol, initialVol)
                player.start()
                startGentleFadeIn(gentleMinutes, maxVol)
            } else {
                currentEffectiveVolume = maxVol
                player.setVolume(maxVol, maxVol)
                player.start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start audio playback", e)
        }
    }

    private fun startGentleFadeIn(durationMinutes: Int, maxVol: Float) {
        gentleWakeJob?.cancel()
        gentleWakeJob = serviceScope.launch {
            val totalSteps = 20
            val stepDelayMs = (durationMinutes * 60 * 1000L) / totalSteps
            for (step in 1..totalSteps) {
                delay(stepDelayMs)
                val vol = (step.toFloat() / totalSteps.toFloat()) * maxVol
                currentEffectiveVolume = vol
                if (!isMuted) {
                    mediaPlayer?.setVolume(vol, vol)
                }
            }
        }
    }

    private fun startVolumeLock() {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)

        volumeLockJob?.cancel()
        volumeLockJob = serviceScope.launch {
            while (isActive && isAlarmCurrentlyRinging) {
                try {
                    val current = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
                    if (current < maxVolume) {
                        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVolume, 0)
                    }
                } catch (_: Exception) {
                    // Ignore security restrictions if any
                }
                delay(500)
            }
        }
    }

    private fun startVibration() {
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

        val pattern = longArrayOf(0, 800, 400, 800, 400, 1200)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(pattern, 0)
        }
    }

    fun pauseAudio() {
        isMuted = true
        runCatching { loudnessEnhancer?.enabled = false }
        mediaPlayer?.setVolume(0.0f, 0.0f)
    }

    fun resumeAudio() {
        isMuted = false
        gentleWakeJob?.cancel()
        currentEffectiveVolume = targetVolume
        runCatching { loudnessEnhancer?.enabled = currentLoudBoost }
        mediaPlayer?.setVolume(targetVolume, targetVolume)
    }

    private fun stopAlarm() {
        isAlarmCurrentlyRinging = false
        activeAlarmId = ""
        activeIsPreview = false
        activeIsWakeUpRetrigger = false
        activeAlarmJson = null
        currentIsPreview = false
        currentIsWakeUpRetrigger = false
        currentAlarmJson = null
        volumeLockJob?.cancel()
        gentleWakeJob?.cancel()
        antiDismissWatchdogJob?.cancel()

        // 1. Stop audio playback and release MediaPlayer, AudioFocus & LoudnessEnhancer resources
        runCatching {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
        }
        loudnessEnhancer = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { req ->
                val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                runCatching { audioManager?.abandonAudioFocusRequest(req) }
            }
        }
        audioFocusRequest = null

        try {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    player.stop()
                }
                player.release()
            }
            mediaPlayer = null
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing MediaPlayer", e)
        }

        try {
            vibrator?.cancel()
            vibrator = null
        } catch (e: Exception) {
            Log.e(TAG, "Error cancelling vibrator", e)
        }

        // 2. Release CPU WakeLock
        try {
            if (serviceWakeLock?.isHeld == true) {
                serviceWakeLock?.release()
            }
            serviceWakeLock = null
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing WakeLock", e)
        }

        // 3. Stop foreground and stop self
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (isAlarmCurrentlyRinging) {
            val restartIntent = Intent(applicationContext, AlarmService::class.java).apply {
                putExtra("EXTRA_ALARM_ID", currentAlarmId)
                putExtra("EXTRA_SOUND_RES", currentSoundResName)
                putExtra("EXTRA_LABEL", currentLabel)
                putExtra("EXTRA_VIBRATE", currentIsVibrate)
                putExtra("EXTRA_VOLUME", targetVolume)
                putExtra("EXTRA_LOUD_BOOST", currentLoudBoost)
                putExtra("EXTRA_IS_PREVIEW", currentIsPreview)
                putExtra("EXTRA_IS_WAKE_UP_RETRIGGER", currentIsWakeUpRetrigger)
                currentAlarmJson?.let { putExtra("EXTRA_ALARM_JSON", it) }
            }
            ContextCompat.startForegroundService(applicationContext, restartIntent)
        }
    }

    override fun onDestroy() {
        stopAlarm()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(label: String, alarmId: String): Notification {
        val fullScreenIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            putExtra("EXTRA_ALARM_ID", alarmId)
            putExtra("EXTRA_IS_PREVIEW", currentIsPreview)
            putExtra("EXTRA_IS_WAKE_UP_CHECK", false)
            putExtra("EXTRA_IS_WAKE_UP_RETRIGGER", currentIsWakeUpRetrigger)
            currentAlarmJson?.let { putExtra("EXTRA_ALARM_JSON", it) }
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            0,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(
                if (label.isNotBlank()) "Alarm · $label" else "Alarm"
            )
            .setContentText("Tap to dismiss and complete your wake-up mission")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setOngoing(true)
            .setAutoCancel(false)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Critical Alarm & Wake-Up Service",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High priority full-screen alarms with wake-up missions"
                setSound(null, null)
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }
}
