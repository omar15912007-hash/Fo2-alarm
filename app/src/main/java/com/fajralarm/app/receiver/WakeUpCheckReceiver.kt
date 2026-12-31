package com.fajralarm.app.receiver

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.fajralarm.app.MainActivity
import com.fajralarm.app.R
import com.fajralarm.app.data.AlarmModel
import com.fajralarm.app.data.AlarmRepository
import com.fajralarm.app.data.PendingWakeUpCheck
import com.fajralarm.app.data.SoundCatalog
import com.fajralarm.app.service.AlarmService
import com.fajralarm.app.ui.ringing.AlarmRingingActivity

/**
 * Handles Follow-Up Wake-Up Checks:
 * Fires X minutes after mission completion, launches the on-screen Wake-Up Check UI
 * along with a full-screen Heads-Up notification, and only restarts the alarm siren
 * if 100 seconds expire without user confirmation.
 */
class WakeUpCheckReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "WakeUpCheckReceiver"
        const val ACTION_WAKE_UP_CHECK = "com.fajralarm.app.ACTION_WAKE_UP_CHECK"
        const val ACTION_CONFIRM_AWAKE = "com.fajralarm.app.ACTION_CONFIRM_AWAKE"
        const val ACTION_CANCEL_WAKE_UP_CHECK = "com.fajralarm.app.ACTION_CANCEL_WAKE_UP_CHECK"
        const val ACTION_TIMEOUT_EXPIRED = "com.fajralarm.app.ACTION_TIMEOUT_EXPIRED"

        const val EXTRA_CHECK_DEADLINE_MILLIS = "EXTRA_CHECK_DEADLINE_MILLIS"
        const val EXTRA_IS_WAKE_UP_PREVIEW = "EXTRA_IS_WAKE_UP_PREVIEW"

        const val CHANNEL_ID = "wake_up_check_channel_v4"
        const val NOTIF_ID = 8881
        const val TIMEOUT_SECONDS = 100
        private const val MISSED_CHECK_WINDOW_MS = 15 * 60_000L

        private val wakeLockLock = Any()
        private var wakeLock: PowerManager.WakeLock? = null

        @Volatile
        var onWakeUpCheckConfirmed: ((String) -> Unit)? = null

        fun shouldTriggerWakeUpCheck(alarm: AlarmModel?): Boolean {
            return alarm != null && alarm.isWakeUpCheckEnabled
        }

        fun computeRemainingCheckSeconds(
            deadlineMillis: Long,
            nowMillis: Long = System.currentTimeMillis()
        ): Int {
            if (deadlineMillis <= nowMillis) return 0
            return ((deadlineMillis - nowMillis + 999L) / 1000L).toInt()
        }

        fun getNotificationId(alarmId: String): Int = 8880 + (alarmId.hashCode() and 0x0FFF)

        /**
         * Schedules the initial Wake-Up Check in X minutes via AlarmManager and persists it.
         */
        fun scheduleWakeUpCheck(context: Context, alarm: AlarmModel) {
            if (!alarm.isWakeUpCheckEnabled || alarm.wakeUpCheckMinutes <= 0) return

            val appContext = context.applicationContext
            // Cancel any previous pending intents/notifications without invoking confirm callback
            cancelScheduledIntentsAndNotification(appContext, alarm.id)

            val now = System.currentTimeMillis()
            val triggerTime = now + (alarm.wakeUpCheckMinutes * 60_000L)
            val repository = AlarmRepository(appContext)
            repository.upsertPendingWakeUpCheck(
                PendingWakeUpCheck(
                    alarmId = alarm.id,
                    alarmLabel = alarm.label,
                    scheduledAtMillis = now,
                    triggerAtMillis = triggerTime,
                    activeDeadlineMillis = 0L
                )
            )

            scheduleCheckIntentAt(appContext, alarm.id, triggerTime)
            Log.d(TAG, "Scheduled wake-up check for alarm ${alarm.id} in ${alarm.wakeUpCheckMinutes} min")
        }

        private fun scheduleCheckIntentAt(context: Context, alarmId: String, triggerAtMillis: Long) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val checkIntent = Intent(context, WakeUpCheckReceiver::class.java).apply {
                action = ACTION_WAKE_UP_CHECK
                putExtra("EXTRA_ALARM_ID", alarmId)
            }
            val pending = PendingIntent.getBroadcast(
                context,
                getCheckRequestCode(alarmId),
                checkIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            scheduleExactAlarmClockOrFallback(context, am, triggerAtMillis, pending, alarmId)
        }

        private fun scheduleTimeoutIntentAt(context: Context, alarmId: String, deadlineMillis: Long) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val timeoutIntent = Intent(context, WakeUpCheckReceiver::class.java).apply {
                action = ACTION_TIMEOUT_EXPIRED
                putExtra("EXTRA_ALARM_ID", alarmId)
                putExtra(EXTRA_CHECK_DEADLINE_MILLIS, deadlineMillis)
            }
            val timeoutPending = PendingIntent.getBroadcast(
                context,
                getTimeoutRequestCode(alarmId),
                timeoutIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            scheduleExactTimeoutOrFallback(am, deadlineMillis, timeoutPending)
        }

        private fun scheduleExactAlarmClockOrFallback(
            context: Context,
            am: AlarmManager,
            triggerAtMillis: Long,
            pending: PendingIntent,
            alarmId: String
        ) {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            try {
                if (canExact) {
                    val showIntent = Intent(context, MainActivity::class.java)
                    val showPending = PendingIntent.getActivity(
                        context,
                        getCheckRequestCode(alarmId),
                        showIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val clockInfo = AlarmManager.AlarmClockInfo(triggerAtMillis, showPending)
                    am.setAlarmClock(clockInfo, pending)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
                }
            } catch (se: SecurityException) {
                Log.w(TAG, "Exact alarm restricted; falling back to setAndAllowWhileIdle", se)
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            }
        }

        private fun scheduleExactTimeoutOrFallback(
            am: AlarmManager,
            triggerAtMillis: Long,
            pending: PendingIntent
        ) {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            try {
                if (canExact) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
                }
            } catch (se: SecurityException) {
                Log.w(TAG, "Exact timeout restricted; falling back to setAndAllowWhileIdle", se)
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pending)
            }
        }

        /**
         * Reschedules persisted pending wake-up checks after reboot, package update, or time changes.
         */
        fun reschedulePendingChecks(context: Context) {
            val appContext = context.applicationContext
            val repository = AlarmRepository(appContext)
            val now = System.currentTimeMillis()

            repository.getPendingWakeUpChecks().forEach { pending ->
                val alarm = repository.getAlarmById(pending.alarmId)
                if (!shouldTriggerWakeUpCheck(alarm)) {
                    repository.removePendingWakeUpCheck(pending.alarmId)
                    return@forEach
                }

                when {
                    pending.activeDeadlineMillis > now -> {
                        scheduleTimeoutIntentAt(appContext, pending.alarmId, pending.activeDeadlineMillis)
                    }
                    pending.activeDeadlineMillis > 0L -> {
                        repository.removePendingWakeUpCheck(pending.alarmId)
                    }
                    pending.triggerAtMillis > now -> {
                        scheduleCheckIntentAt(appContext, pending.alarmId, pending.triggerAtMillis)
                    }
                    now - pending.triggerAtMillis <= MISSED_CHECK_WINDOW_MS -> {
                        val triggerIntent = Intent(appContext, WakeUpCheckReceiver::class.java).apply {
                            action = ACTION_WAKE_UP_CHECK
                            putExtra("EXTRA_ALARM_ID", pending.alarmId)
                        }
                        appContext.sendBroadcast(triggerIntent)
                    }
                    else -> {
                        repository.removePendingWakeUpCheck(pending.alarmId)
                    }
                }
            }
        }

        /**
         * Cancels only the pending timeout PendingIntent, notification, and WakeLock
         * without invoking [onWakeUpCheckConfirmed] (used when UI timeout already fired).
         */
        fun cancelPendingTimeoutOnly(context: Context, alarmId: String) {
            val appContext = context.applicationContext
            AlarmRepository(appContext).removePendingWakeUpCheck(alarmId)

            val am = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val timeoutIntent = Intent(appContext, WakeUpCheckReceiver::class.java).apply {
                action = ACTION_TIMEOUT_EXPIRED
            }
            val timeoutPending = PendingIntent.getBroadcast(
                appContext,
                getTimeoutRequestCode(alarmId),
                timeoutIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(timeoutPending)
            timeoutPending.cancel()

            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(getNotificationId(alarmId))
            nm.cancel(NOTIF_ID)
            releaseWakeLock()
        }

        private fun cancelScheduledIntentsAndNotification(context: Context, alarmId: String) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

            // 1. Cancel initial check
            val checkIntent = Intent(context, WakeUpCheckReceiver::class.java).apply {
                action = ACTION_WAKE_UP_CHECK
            }
            val checkPending = PendingIntent.getBroadcast(
                context,
                getCheckRequestCode(alarmId),
                checkIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(checkPending)
            checkPending.cancel()

            // 2. Cancel timeout check
            val timeoutIntent = Intent(context, WakeUpCheckReceiver::class.java).apply {
                action = ACTION_TIMEOUT_EXPIRED
            }
            val timeoutPending = PendingIntent.getBroadcast(
                context,
                getTimeoutRequestCode(alarmId),
                timeoutIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(timeoutPending)
            timeoutPending.cancel()

            // 3. Cancel confirm intent
            val confirmIntent = Intent(context, WakeUpCheckReceiver::class.java).apply {
                action = ACTION_CONFIRM_AWAKE
            }
            val confirmPending = PendingIntent.getBroadcast(
                context,
                getConfirmRequestCode(alarmId),
                confirmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(confirmPending)

            // 4. Dismiss per-alarm notification and legacy static notification ID
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(getNotificationId(alarmId))
            nm.cancel(NOTIF_ID)
        }

        /**
         * Cancels all pending wake-up checks and timeouts for an alarm ID and notifies open UI.
         */
        fun cancelWakeUpCheck(context: Context, alarmId: String) {
            val appContext = context.applicationContext
            AlarmRepository(appContext).removePendingWakeUpCheck(alarmId)
            cancelScheduledIntentsAndNotification(appContext, alarmId)
            releaseWakeLock()
            onWakeUpCheckConfirmed?.invoke(alarmId)
            Log.d(TAG, "Cancelled all wake-up checks for alarm $alarmId")
        }

        private fun getCheckRequestCode(alarmId: String): Int = (alarmId + "_check").hashCode()
        private fun getConfirmRequestCode(alarmId: String): Int = (alarmId + "_confirm").hashCode()
        private fun getTimeoutRequestCode(alarmId: String): Int = (alarmId + "_timeout").hashCode()
        private fun getFullScreenRequestCode(alarmId: String): Int = (alarmId + "_fullscreen").hashCode()

        private fun acquireWakeLock(context: Context) {
            synchronized(wakeLockLock) {
                try {
                    if (wakeLock == null) {
                        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
                        wakeLock = pm.newWakeLock(
                            PowerManager.PARTIAL_WAKE_LOCK,
                            "Fo2App:WakeUpCheckLock"
                        )
                    }
                    if (wakeLock?.isHeld != true) {
                        wakeLock?.acquire(110_000L) // 110s max safety timeout
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error acquiring wake lock", e)
                }
            }
        }

        private fun releaseWakeLock() {
            synchronized(wakeLockLock) {
                try {
                    if (wakeLock?.isHeld == true) {
                        wakeLock?.release()
                    }
                    wakeLock = null
                } catch (e: Exception) {
                    Log.e(TAG, "Error releasing wake lock", e)
                }
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val alarmId = intent.getStringExtra("EXTRA_ALARM_ID") ?: ""
        Log.d(TAG, "onReceive action=$action, alarmId=$alarmId")

        when (action) {
            ACTION_CANCEL_WAKE_UP_CHECK, ACTION_CONFIRM_AWAKE -> {
                cancelWakeUpCheck(context, alarmId)
            }

            ACTION_WAKE_UP_CHECK -> {
                val repository = AlarmRepository(context)
                val alarm = repository.getAlarmById(alarmId)
                if (!shouldTriggerWakeUpCheck(alarm)) {
                    cancelWakeUpCheck(context, alarmId)
                    return
                }
                val activeAlarm = alarm!!

                val now = System.currentTimeMillis()
                val deadlineMillis = now + (TIMEOUT_SECONDS * 1000L)
                repository.upsertPendingWakeUpCheck(
                    PendingWakeUpCheck(
                        alarmId = alarmId,
                        alarmLabel = activeAlarm.label,
                        scheduledAtMillis = now,
                        triggerAtMillis = now,
                        activeDeadlineMillis = deadlineMillis
                    )
                )

                acquireWakeLock(context)
                createChannel(context)

                // 1. Prepare Full-Screen Wake-Up Check Activity Intent
                val wakeUpActivityIntent = Intent(context, AlarmRingingActivity::class.java).apply {
                    putExtra("EXTRA_ALARM_ID", alarmId)
                    putExtra("EXTRA_IS_WAKE_UP_CHECK", true)
                    putExtra(EXTRA_CHECK_DEADLINE_MILLIS, deadlineMillis)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    )
                }
                val fullScreenPending = PendingIntent.getActivity(
                    context,
                    getFullScreenRequestCode(alarmId),
                    wakeUpActivityIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                // 2. Prepare "I'm Awake" Action Intent
                val confirmIntent = Intent(context, WakeUpCheckReceiver::class.java).apply {
                    this.action = ACTION_CONFIRM_AWAKE
                    putExtra("EXTRA_ALARM_ID", alarmId)
                }
                val confirmPending = PendingIntent.getBroadcast(
                    context,
                    getConfirmRequestCode(alarmId),
                    confirmIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                // 3. High-Priority Full-Screen & Heads-Up Notification with Action Button
                val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_alarm)
                    .setContentTitle("Wake-Up Check · ${activeAlarm.label.ifBlank { "Fo2" }}")
                    .setContentText("Are you still awake? Tap 'I'm Awake' within $TIMEOUT_SECONDS seconds or the alarm will ring!")
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setFullScreenIntent(fullScreenPending, true)
                    .setContentIntent(fullScreenPending)
                    .setAutoCancel(true)
                    .setOngoing(true)
                    .addAction(R.drawable.ic_stat_alarm, "I'm Awake", confirmPending)
                    .build()

                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(getNotificationId(alarmId), notification)

                // 4. Launch the Wake-Up Check screen directly on top of the display
                try {
                    context.startActivity(wakeUpActivityIntent)
                } catch (e: Exception) {
                    Log.w(TAG, "Direct Wake-Up Check activity launch deferred to fullScreenIntent", e)
                }

                // 5. Schedule 100-Second Timeout via AlarmManager (Tracked & Cancellable)
                scheduleTimeoutIntentAt(context.applicationContext, alarmId, deadlineMillis)
            }

            ACTION_TIMEOUT_EXPIRED -> {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val repository = AlarmRepository(context)

                // Guard 1: Do not clobber any currently ringing alarm
                if (AlarmService.isAlarmCurrentlyRinging) {
                    repository.removePendingWakeUpCheck(alarmId)
                    nm.cancel(getNotificationId(alarmId))
                    nm.cancel(NOTIF_ID)
                    releaseWakeLock()
                    return
                }

                // Guard 2: Ignore stale timeout if user already confirmed or cancelled
                if (repository.getPendingWakeUpCheck(alarmId) == null) {
                    nm.cancel(getNotificationId(alarmId))
                    nm.cancel(NOTIF_ID)
                    releaseWakeLock()
                    return
                }

                // User did NOT confirm within 100 seconds! Clear check state and sound the siren.
                repository.removePendingWakeUpCheck(alarmId)
                nm.cancel(getNotificationId(alarmId))
                nm.cancel(NOTIF_ID)
                releaseWakeLock()

                val alarm = repository.getAlarmById(alarmId)
                val serviceIntent = Intent(context, AlarmService::class.java).apply {
                    putExtra("EXTRA_ALARM_ID", alarmId)
                    putExtra("EXTRA_SOUND_RES", SoundCatalog.sanitizeSoundId(alarm?.soundResName))
                    putExtra(
                        "EXTRA_LABEL",
                        if (alarm?.label?.isNotBlank() == true) "${alarm.label} (Check Failed)" else "Wake-Up Check Failed!"
                    )
                    putExtra("EXTRA_VIBRATE", alarm?.isVibrate ?: true)
                    putExtra("EXTRA_VOLUME", alarm?.volume ?: 1.0f)
                    putExtra("EXTRA_LOUD_BOOST", alarm?.isLoudBoostEnabled ?: true)
                    putExtra("EXTRA_IS_WAKE_UP_RETRIGGER", true)
                }
                ContextCompat.startForegroundService(context, serviceIntent)

                try {
                    val ringIntent = Intent(context, AlarmRingingActivity::class.java).apply {
                        putExtra("EXTRA_ALARM_ID", alarmId)
                        putExtra("EXTRA_IS_WAKE_UP_CHECK", false)
                        putExtra("EXTRA_IS_WAKE_UP_RETRIGGER", true)
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        )
                    }
                    context.startActivity(ringIntent)
                } catch (e: Exception) {
                    Log.w(TAG, "Direct activity launch deferred to fullScreenIntent", e)
                }
            }
        }
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Wake-Up Check Verification",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Follow-up verification check to prevent falling back asleep"
                setSound(soundUri, audioAttrs)
                setBypassDnd(true)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }
}
