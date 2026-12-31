package com.fajralarm.app.ui.ringing

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.fajralarm.app.data.AlarmHistoryRecord
import com.fajralarm.app.data.AlarmModel
import com.fajralarm.app.data.AlarmRepository
import com.fajralarm.app.data.AppGlobalSettings
import com.fajralarm.app.data.MissionType
import com.fajralarm.app.data.SoundCatalog
import com.fajralarm.app.receiver.AlarmScheduler
import com.fajralarm.app.receiver.WakeUpCheckReceiver
import com.fajralarm.app.service.AlarmService
import com.fajralarm.app.ui.components.TwinBellAlarmClockLogo
import com.fajralarm.app.ui.ringing.missions.*
import com.fajralarm.app.ui.theme.*
import com.google.gson.Gson
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

fun canSnoozeAlarm(alarm: AlarmModel, isPreview: Boolean): Boolean {
    if (isPreview || !alarm.isSnoozeEnabled) return false
    return alarm.maxSnoozeCount >= 999 || alarm.currentSnoozeCount < alarm.maxSnoozeCount
}

class AlarmRingingActivity : ComponentActivity() {

    private lateinit var repository: AlarmRepository
    private val gson = Gson()
    private val activeAlarmState = mutableStateOf<AlarmModel?>(null)
    private val isPreviewModeState = mutableStateOf(false)
    private val isWakeUpCheckModeState = mutableStateOf(false)
    private val isWakeUpRetriggerState = mutableStateOf(false)
    private val wakeUpDeadlineMillisState = mutableLongStateOf(0L)
    private val triggerNonceState = mutableIntStateOf(0)
    private val globalSettingsState = mutableStateOf(AppGlobalSettings())
    private var wakeUpConfirmCallback: ((String) -> Unit)? = null
    private var startTimeMillis: Long = 0L

    private fun resolveAlarmFromIntent(intent: Intent?, isNewIntent: Boolean = false) {
        val isPreview = intent?.getBooleanExtra("EXTRA_IS_PREVIEW", false) ?: false
        val isWakeUpCheck = intent?.getBooleanExtra("EXTRA_IS_WAKE_UP_CHECK", false) ?: false
        val isWakeUpRetrigger = intent?.getBooleanExtra("EXTRA_IS_WAKE_UP_RETRIGGER", false) ?: false
        val alarmJson = intent?.getStringExtra("EXTRA_ALARM_JSON")
        val alarmId = intent?.getStringExtra("EXTRA_ALARM_ID") ?: ""

        val resolved = if (!alarmJson.isNullOrBlank()) {
            runCatching { gson.fromJson(alarmJson, AlarmModel::class.java) }.getOrNull()
        } else {
            null
        } ?: repository.getAlarmById(alarmId) ?: AlarmModel(id = alarmId.ifBlank { "default" }, label = "Wake Up")

        val sanitized = resolved.copy(soundResName = SoundCatalog.sanitizeSoundId(resolved.soundResName))

        val resolvedDeadline = if (isWakeUpCheck) {
            val fromIntent = intent?.getLongExtra(WakeUpCheckReceiver.EXTRA_CHECK_DEADLINE_MILLIS, 0L) ?: 0L
            when {
                fromIntent > 0L -> fromIntent
                else -> {
                    val savedDeadline = repository.getPendingWakeUpCheck(sanitized.id)?.activeDeadlineMillis ?: 0L
                    if (savedDeadline > 0L) savedDeadline
                    else System.currentTimeMillis() + (WakeUpCheckReceiver.TIMEOUT_SECONDS * 1000L)
                }
            }
        } else {
            0L
        }

        // Preserve active mission/check progress when watchdog, accessibility, or notification refocuses this screen
        if (isNewIntent &&
            activeAlarmState.value?.id == sanitized.id &&
            isWakeUpCheckModeState.value == isWakeUpCheck &&
            isPreviewModeState.value == isPreview &&
            isWakeUpRetriggerState.value == isWakeUpRetrigger
        ) {
            if (isWakeUpCheck && resolvedDeadline > 0L) {
                wakeUpDeadlineMillisState.longValue = resolvedDeadline
            }
            return
        }

        startTimeMillis = System.currentTimeMillis()
        globalSettingsState.value = repository.getGlobalSettings()
        isPreviewModeState.value = isPreview
        isWakeUpCheckModeState.value = isWakeUpCheck
        isWakeUpRetriggerState.value = isWakeUpRetrigger
        wakeUpDeadlineMillisState.longValue = resolvedDeadline
        activeAlarmState.value = sanitized
        triggerNonceState.intValue++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::repository.isInitialized) {
            resolveAlarmFromIntent(intent, isNewIntent = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 1. Full-Screen Lock Screen & Wake-up Flags
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
            km.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        // 2. Anti-Dismissal: Block Back Navigation completely
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Prevent dismiss via back button while ringing or checking wake-up
            }
        })

        repository = AlarmRepository(this)
        resolveAlarmFromIntent(intent)

        // Listen for notification "I'm Awake" action while Wake-Up Check screen is open
        val callback: (String) -> Unit = { confirmedAlarmId ->
            if (isWakeUpCheckModeState.value &&
                (confirmedAlarmId.isBlank() || confirmedAlarmId == activeAlarmState.value?.id)
            ) {
                runOnUiThread { finish() }
            }
        }
        wakeUpConfirmCallback = callback
        WakeUpCheckReceiver.onWakeUpCheckConfirmed = callback

        setContent {
            FajrAlarmTheme {
                val targetAlarm = activeAlarmState.value ?: AlarmModel(label = "Wake Up")
                val isPreview = isPreviewModeState.value
                val isWakeUpCheckMode = isWakeUpCheckModeState.value
                val triggerNonce = triggerNonceState.intValue
                val globalSettings = globalSettingsState.value
                val isUnlimitedMutes = globalSettings.maxQuickMutes == -1
                val totalMuteLimitSecs = globalSettings.missionTimeLimitSeconds.coerceAtLeast(10)

                if (isWakeUpCheckMode) {
                    val deadlineMillis = wakeUpDeadlineMillisState.longValue.takeIf { it > 0L }
                        ?: (System.currentTimeMillis() + (WakeUpCheckReceiver.TIMEOUT_SECONDS * 1000L))
                    val totalSecs = WakeUpCheckReceiver.computeRemainingCheckSeconds(
                        deadlineMillis,
                        startTimeMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
                    ).coerceAtLeast(1)

                    WakeUpCheckScreen(
                        alarm = targetAlarm,
                        deadlineMillis = deadlineMillis,
                        totalSeconds = if (isPreview) totalSecs else WakeUpCheckReceiver.TIMEOUT_SECONDS,
                        triggerNonce = triggerNonce,
                        isPreview = isPreview,
                        onConfirmAwake = {
                            if (isPreview) {
                                Toast.makeText(
                                    this@AlarmRingingActivity,
                                    "Wake-Up Check preview confirmed!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                WakeUpCheckReceiver.cancelWakeUpCheck(this@AlarmRingingActivity, targetAlarm.id)
                                Toast.makeText(
                                    this@AlarmRingingActivity,
                                    "Wake-Up Check confirmed!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            finish()
                        },
                        onTimeoutExpired = {
                            if (isPreview) {
                                Toast.makeText(
                                    this@AlarmRingingActivity,
                                    "Preview: Check timed out — alarm would re-ring",
                                    Toast.LENGTH_SHORT
                                ).show()
                                finish()
                            } else {
                                // Cancel pending broadcast timeout before starting alarm to prevent double-fire
                                WakeUpCheckReceiver.cancelPendingTimeoutOnly(this@AlarmRingingActivity, targetAlarm.id)
                                startTimeMillis = System.currentTimeMillis()
                                isWakeUpCheckModeState.value = false
                                isWakeUpRetriggerState.value = true
                                triggerNonceState.intValue++
                                val serviceIntent = Intent(this@AlarmRingingActivity, AlarmService::class.java).apply {
                                    putExtra("EXTRA_ALARM_ID", targetAlarm.id)
                                    putExtra("EXTRA_SOUND_RES", SoundCatalog.sanitizeSoundId(targetAlarm.soundResName))
                                    putExtra("EXTRA_LABEL", "${targetAlarm.label} (Check Failed)")
                                    putExtra("EXTRA_VIBRATE", targetAlarm.isVibrate)
                                    putExtra("EXTRA_VOLUME", targetAlarm.volume)
                                    putExtra("EXTRA_LOUD_BOOST", targetAlarm.isLoudBoostEnabled)
                                    putExtra("EXTRA_IS_WAKE_UP_RETRIGGER", true)
                                }
                                ContextCompat.startForegroundService(this@AlarmRingingActivity, serviceIntent)
                            }
                        }
                    )
                } else {
                    var isMissionActive by remember(targetAlarm.id, triggerNonce) {
                        mutableStateOf(false)
                    }
                    var isMuted by remember(targetAlarm.id, triggerNonce) { mutableStateOf(false) }
                    var activeMuteTotalSecs by remember(targetAlarm.id, triggerNonce) {
                        mutableIntStateOf(totalMuteLimitSecs)
                    }
                    var remainingMuteUses by remember(targetAlarm.id, triggerNonce) {
                        mutableIntStateOf(if (isUnlimitedMutes) 9999 else globalSettings.maxQuickMutes)
                    }
                    var missionTimeoutRemaining by remember(targetAlarm.id, triggerNonce) {
                        mutableIntStateOf(totalMuteLimitSecs)
                    }

                    LaunchedEffect(isMissionActive, isMuted, triggerNonce) {
                        if (isMissionActive && isMuted) {
                            if (missionTimeoutRemaining <= 0) {
                                missionTimeoutRemaining = activeMuteTotalSecs
                            }
                            while (missionTimeoutRemaining > 0) {
                                delay(1000)
                                missionTimeoutRemaining--
                            }
                            resumeSiren()
                            isMuted = false
                        }
                    }

                    Scaffold(containerColor = AlarmyDeepBackground) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (!isMissionActive) {
                                RingingAlarmLandingScreen(
                                    alarm = targetAlarm,
                                    canSnooze = canSnoozeAlarm(targetAlarm, isPreview) && !isWakeUpRetriggerState.value,
                                    onPrimaryAction = {
                                        if (targetAlarm.missionType == MissionType.NONE) {
                                            onMissionCompleted(targetAlarm)
                                        } else {
                                            isMissionActive = true
                                            if (targetAlarm.muteDuringMission && globalSettings.isMuteAudioDuringMissionEnabled) {
                                                activeMuteTotalSecs = totalMuteLimitSecs
                                                missionTimeoutRemaining = totalMuteLimitSecs
                                                pauseSiren()
                                                isMuted = true
                                            }
                                        }
                                    },
                                    onSnooze = {
                                        handleSnooze(targetAlarm)
                                    }
                                )
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .statusBarsPadding()
                                ) {
                                    if (isMuted) {
                                        val progress by animateFloatAsState(
                                            targetValue = (missionTimeoutRemaining.toFloat() / activeMuteTotalSecs.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
                                            label = "muteTimer"
                                        )
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(AlarmyCard)
                                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.VolumeMute,
                                                        contentDescription = null,
                                                        tint = AlarmyRed,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = "Muted · ${missionTimeoutRemaining}s",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = TextWhite
                                                    )
                                                }
                                                Text(
                                                    text = "Resumes if idle",
                                                    fontSize = 11.sp,
                                                    color = TextSecondary
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            GlowingGradientProgressBar(
                                                progress = progress,
                                                height = 5.dp
                                            )
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                    ) {
                                        val resetInactivityTimer = {
                                            if (activeMuteTotalSecs == totalMuteLimitSecs) {
                                                missionTimeoutRemaining = totalMuteLimitSecs
                                            }
                                        }
                                        when (targetAlarm.missionType) {
                                            MissionType.MATH -> {
                                                MathMissionView(
                                                    difficulty = targetAlarm.mathDifficulty,
                                                    totalQuestions = targetAlarm.mathQuestionsCount,
                                                    onSuccess = { onMissionCompleted(targetAlarm) },
                                                    onUserInteraction = resetInactivityTimer
                                                )
                                            }
                                            MissionType.SHAKE -> {
                                                ShakeMissionView(
                                                    targetShakes = targetAlarm.shakeTargetCount,
                                                    sensitivityLevel = targetAlarm.shakeSensitivity,
                                                    onSuccess = { onMissionCompleted(targetAlarm) },
                                                    onUserInteraction = resetInactivityTimer
                                                )
                                            }
                                            MissionType.MEMORY_MATRIX -> {
                                                MemoryMatrixMissionView(
                                                    gridDimension = targetAlarm.memoryGridSize,
                                                    onSuccess = { onMissionCompleted(targetAlarm) },
                                                    onUserInteraction = resetInactivityTimer
                                                )
                                            }
                                            MissionType.TYPING -> {
                                                TypingMissionView(
                                                    targetQuote = targetAlarm.typingQuote,
                                                    onSuccess = { onMissionCompleted(targetAlarm) },
                                                    onUserInteraction = resetInactivityTimer
                                                )
                                            }
                                            MissionType.STEPS -> {
                                                WalkStepsMissionView(
                                                    targetCount = targetAlarm.stepTargetCount,
                                                    onSuccess = { onMissionCompleted(targetAlarm) },
                                                    onUserInteraction = resetInactivityTimer
                                                )
                                            }
                                            MissionType.SQUAT -> {
                                                SquatExerciseMissionView(
                                                    targetCount = targetAlarm.squatTargetCount,
                                                    onSuccess = { onMissionCompleted(targetAlarm) },
                                                    onUserInteraction = resetInactivityTimer
                                                )
                                            }
                                            MissionType.NONE -> {
                                                LaunchedEffect(targetAlarm.id, triggerNonce) {
                                                    onMissionCompleted(targetAlarm)
                                                }
                                            }
                                        }
                                    }

                                    // Bottom Temporary Mute Bar
                                    Surface(
                                        color = AlarmyCard,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .navigationBarsPadding()
                                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                                .height(52.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (isUnlimitedMutes) "Quick mutes: ∞" else "Quick mutes left: $remainingMuteUses",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = TextSecondary
                                            )

                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                if (isMuted && missionTimeoutRemaining > 0) {
                                                    CircularCountdownMuteRing(
                                                        progress = (missionTimeoutRemaining.toFloat() / activeMuteTotalSecs.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f),
                                                        secondsRemaining = missionTimeoutRemaining,
                                                        enabled = false,
                                                        onClick = {}
                                                    )
                                                }

                                                val muteEnabled = (isUnlimitedMutes || remainingMuteUses > 0) && !isMuted
                                                val muteInteraction = remember { MutableInteractionSource() }
                                                OutlinedButton(
                                                    onClick = {
                                                        if (isUnlimitedMutes || remainingMuteUses > 0) {
                                                            if (!isUnlimitedMutes) remainingMuteUses--
                                                            activeMuteTotalSecs = 10
                                                            missionTimeoutRemaining = 10
                                                            pauseSiren()
                                                            isMuted = true
                                                        }
                                                    },
                                                    enabled = muteEnabled,
                                                    interactionSource = muteInteraction,
                                                    shape = RoundedCornerShape(12.dp),
                                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextWhite),
                                                    border = BorderStroke(1.dp, if (muteEnabled) AlarmyRed else AlarmyDivider),
                                                    modifier = Modifier.bouncyPress(muteInteraction)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.VolumeMute,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(
                                                        text = if (isMuted) "Muted" else "Mute 10s",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AlarmService.isActivityInForeground = true
    }

    override fun onPause() {
        super.onPause()
        AlarmService.isActivityInForeground = false
    }

    override fun onDestroy() {
        if (wakeUpConfirmCallback != null && WakeUpCheckReceiver.onWakeUpCheckConfirmed === wakeUpConfirmCallback) {
            WakeUpCheckReceiver.onWakeUpCheckConfirmed = null
        }
        wakeUpConfirmCallback = null
        super.onDestroy()
    }

    private fun pauseSiren() {
        if (!AlarmService.isAlarmCurrentlyRinging) return
        val intent = Intent(this, AlarmService::class.java).apply {
            action = AlarmService.ACTION_PAUSE_AUDIO
        }
        runCatching { startService(intent) }
    }

    private fun resumeSiren() {
        if (!AlarmService.isAlarmCurrentlyRinging) return
        val intent = Intent(this, AlarmService::class.java).apply {
            action = AlarmService.ACTION_RESUME_AUDIO
        }
        runCatching { startService(intent) }
    }

    private fun stopAlarmService() {
        AlarmService.stopAlarmNow(this)
    }

    private fun handleSnooze(alarm: AlarmModel) {
        if (!canSnoozeAlarm(alarm, isPreviewModeState.value)) return

        stopAlarmService()
        WakeUpCheckReceiver.cancelWakeUpCheck(this, alarm.id)

        if (repository.getAlarmById(alarm.id) != null) {
            val updatedSnoozeAlarm = alarm.copy(currentSnoozeCount = alarm.currentSnoozeCount + 1)
            repository.saveOrUpdateAlarm(updatedSnoozeAlarm)
        }

        val triggerAtMillis = System.currentTimeMillis() + (alarm.snoozeIntervalMinutes * 60_000L)
        AlarmScheduler.scheduleSnooze(this, alarm.id, triggerAtMillis)

        val timeTakenSec = ((System.currentTimeMillis() - startTimeMillis) / 1000).toInt()
        repository.addHistoryRecord(
            AlarmHistoryRecord(
                alarmId = alarm.id,
                alarmLabel = alarm.label,
                missionType = alarm.missionType,
                timeToSolveSeconds = timeTakenSec,
                wasSnoozed = true,
                isSuccess = false
            )
        )

        finish()
    }

    private fun onMissionCompleted(alarm: AlarmModel) {
        stopAlarmService()

        if (isPreviewModeState.value) {
            finish()
            return
        }

        AlarmScheduler.cancelAlarm(this, alarm.id)

        val existingSavedAlarm = repository.getAlarmById(alarm.id)
        if (existingSavedAlarm != null) {
            if (existingSavedAlarm.daysOfWeek.isEmpty()) {
                val updatedAlarm = existingSavedAlarm.copy(isEnabled = false, currentSnoozeCount = 0)
                repository.saveOrUpdateAlarm(updatedAlarm)
            } else {
                val resetAlarm = existingSavedAlarm.copy(currentSnoozeCount = 0)
                repository.saveOrUpdateAlarm(resetAlarm)
                AlarmScheduler.scheduleAlarm(this, resetAlarm)
            }
        }

        val timeTakenSec = ((System.currentTimeMillis() - startTimeMillis) / 1000).toInt()
        repository.addHistoryRecord(
            AlarmHistoryRecord(
                alarmId = alarm.id,
                alarmLabel = alarm.label,
                missionType = alarm.missionType,
                timeToSolveSeconds = timeTakenSec,
                wasSnoozed = false,
                isSuccess = true
            )
        )

        if (alarm.isWakeUpCheckEnabled && !isWakeUpRetriggerState.value) {
            WakeUpCheckReceiver.scheduleWakeUpCheck(this, alarm)
            Toast.makeText(
                this,
                "Wake-Up Check scheduled in ${alarm.wakeUpCheckMinutes} min",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            WakeUpCheckReceiver.cancelWakeUpCheck(this, alarm.id)
        }

        finish()
    }
}

@Composable
fun WakeUpCheckScreen(
    alarm: AlarmModel,
    deadlineMillis: Long,
    totalSeconds: Int = WakeUpCheckReceiver.TIMEOUT_SECONDS,
    triggerNonce: Int = 0,
    isPreview: Boolean = false,
    onConfirmAwake: () -> Unit,
    onTimeoutExpired: () -> Unit
) {
    val context = LocalContext.current
    val currentOnTimeoutExpired by rememberUpdatedState(onTimeoutExpired)
    var remainingSeconds by remember(alarm.id, triggerNonce, deadlineMillis) {
        mutableIntStateOf(WakeUpCheckReceiver.computeRemainingCheckSeconds(deadlineMillis))
    }

    DisposableEffect(context, alarm.id, triggerNonce) {
        val vibrator = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
        }.getOrNull()

        onDispose {
            runCatching { vibrator?.cancel() }
        }
    }

    // Pulse gentle vibration on entry and every 15s while waiting
    LaunchedEffect(alarm.id, triggerNonce) {
        val vibrator = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
        }.getOrNull()

        while (true) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(longArrayOf(0, 400, 200, 400), -1)
                }
            }
            delay(15_000L)
        }
    }

    // Wall-clock synced countdown (accurate across screen locks / backgrounding)
    LaunchedEffect(alarm.id, triggerNonce, deadlineMillis) {
        var fired = false
        while (!fired) {
            val left = WakeUpCheckReceiver.computeRemainingCheckSeconds(deadlineMillis)
            remainingSeconds = left
            if (left <= 0) {
                fired = true
                currentOnTimeoutExpired()
            } else {
                delay(250L)
            }
        }
    }

    val safeTotal = totalSeconds.coerceAtLeast(1)
    val progress by animateFloatAsState(
        targetValue = (remainingSeconds.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f),
        label = "wakeUpCheckProgress"
    )

    Scaffold(containerColor = AlarmyDeepBackground) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = AlarmyRedSoft,
                    border = BorderStroke(1.dp, AlarmyRed.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = if (isPreview) "WAKE-UP CHECK PREVIEW" else "WAKE-UP CHECK",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AlarmyRed,
                        letterSpacing = 1.4.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Are you awake?",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextWhite,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (alarm.label.isNotBlank()) alarm.label else "Confirm before the alarm rings again",
                    fontSize = 14.sp,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
            }

            Box(
                modifier = Modifier.size(230.dp),
                contentAlignment = Alignment.Center
            ) {
                PulsingNeonAura(baseSize = 200.dp)
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxSize(),
                    strokeWidth = 10.dp,
                    color = AlarmyRed,
                    trackColor = AlarmySurfaceElevated
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TwinBellAlarmClockLogo(
                        size = 68.dp,
                        isRinging = true
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${remainingSeconds}s",
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextWhite,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = "REMAINING",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextSecondary,
                        letterSpacing = 1.4.sp
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                        .alarmyCard(shape = RoundedCornerShape(16.dp)),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Tap below before the timer ends or the alarm will ring again.",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        GlowingGradientProgressBar(
                            progress = progress,
                            height = 6.dp
                        )
                    }
                }

                val confirmInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = onConfirmAwake,
                    interactionSource = confirmInteraction,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .bouncyPress(confirmInteraction)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = AlarmyDeepBackground,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "I'm awake",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = AlarmyDeepBackground
                    )
                }
            }
        }
    }
}

@Composable
fun RingingAlarmLandingScreen(
    alarm: AlarmModel,
    canSnooze: Boolean,
    onPrimaryAction: () -> Unit,
    onSnooze: () -> Unit
) {
    var nowDate by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            nowDate = Date()
        }
    }
    val currentTime = remember(nowDate) {
        SimpleDateFormat("hh:mm", Locale.getDefault()).format(nowDate)
    }
    val amPm = remember(nowDate) {
        SimpleDateFormat("a", Locale.getDefault()).format(nowDate)
    }
    val dateLine = remember(nowDate) {
        SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(nowDate)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AlarmyDeepBackground)
            .statusBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Date, Massive Tabular Clock & Label
        Column(
            modifier = Modifier.padding(top = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = dateLine,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = currentTime,
                    fontSize = 76.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextWhite,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = amPm,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 14.dp)
                )
            }
            if (alarm.label.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = alarm.label,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextWhite.copy(alpha = 0.9f),
                    textAlign = TextAlign.Center
                )
            }
        }

        // Subtle Center Pulsing Ring
        Box(
            modifier = Modifier.size(190.dp),
            contentAlignment = Alignment.Center
        ) {
            PulsingNeonAura(baseSize = 170.dp)
            TwinBellAlarmClockLogo(
                size = 112.dp,
                isRinging = true
            )
        }

        // Alarmy Bottom Controls: Subtle Snooze Pill + Full-Width Crimson Red Button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (canSnooze) {
                val snoozeInteraction = remember { MutableInteractionSource() }
                val snoozeLabel = if (alarm.maxSnoozeCount < 999) {
                    val remaining = (alarm.maxSnoozeCount - alarm.currentSnoozeCount).coerceAtLeast(1)
                    "Snooze · ${alarm.snoozeIntervalMinutes} min ($remaining left)"
                } else {
                    "Snooze · ${alarm.snoozeIntervalMinutes} min"
                }
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = AlarmyCard,
                    border = BorderStroke(1.dp, AlarmyDivider),
                    modifier = Modifier
                        .bouncyPress(snoozeInteraction)
                ) {
                    TextButton(
                        onClick = onSnooze,
                        interactionSource = snoozeInteraction,
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            Icons.Default.Snooze,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = snoozeLabel,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextWhite
                        )
                    }
                }
            }

            val primaryInteraction = remember { MutableInteractionSource() }
            Button(
                onClick = onPrimaryAction,
                interactionSource = primaryInteraction,
                colors = ButtonDefaults.buttonColors(containerColor = AlarmyRed),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .bouncyPress(primaryInteraction)
            ) {
                Text(
                    text = if (alarm.missionType == MissionType.NONE) {
                        "Dismiss"
                    } else {
                        "Dismiss · ${alarm.missionType.displayName}"
                    },
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextWhite
                )
            }
        }
    }
}
