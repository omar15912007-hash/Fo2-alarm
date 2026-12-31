package com.fajralarm.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.fajralarm.app.data.AlarmModel
import com.fajralarm.app.data.AlarmRepository
import com.fajralarm.app.data.MissionType
import com.fajralarm.app.data.SoundCatalog
import com.fajralarm.app.receiver.WakeUpCheckReceiver
import com.fajralarm.app.service.AlarmService
import com.fajralarm.app.ui.ringing.AlarmRingingActivity
import com.fajralarm.app.ui.theme.*
import com.google.gson.Gson
import kotlinx.coroutines.delay

@Composable
fun AlarmEditorScreen(
    initialAlarm: AlarmModel? = null,
    onDismiss: () -> Unit,
    onSave: (AlarmModel) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val repository = remember(context) { AlarmRepository(context) }
    val haptic = LocalHapticFeedback.current

    val initial24Hr = initialAlarm?.hour ?: 7
    var hour12 by remember {
        val h = initial24Hr % 12
        mutableIntStateOf(if (h == 0) 12 else h)
    }
    var isAm by remember { mutableStateOf(initial24Hr < 12) }
    var minute by remember { mutableIntStateOf(initialAlarm?.minute ?: 0) }

    var label by remember { mutableStateOf(initialAlarm?.label ?: "") }
    var selectedMission by remember { mutableStateOf(initialAlarm?.missionType ?: MissionType.MATH) }
    var soundName by remember { mutableStateOf(SoundCatalog.sanitizeSoundId(initialAlarm?.soundResName)) }
    var volume by remember { mutableFloatStateOf(initialAlarm?.volume ?: 1.0f) }
    var isLoudBoost by remember { mutableStateOf(initialAlarm?.isLoudBoostEnabled ?: true) }
    var gentleWakeMinutes by remember { mutableIntStateOf(initialAlarm?.gentleWakeUpMinutes ?: 0) }
    var isVibrate by remember { mutableStateOf(initialAlarm?.isVibrate ?: true) }

    // Mission settings
    var mathDifficulty by remember { mutableIntStateOf(initialAlarm?.mathDifficulty ?: 2) }
    var mathCount by remember { mutableIntStateOf(initialAlarm?.mathQuestionsCount ?: 3) }
    var targetShakes by remember { mutableIntStateOf(initialAlarm?.shakeTargetCount ?: 30) }
    var shakeSensitivity by remember { mutableIntStateOf(initialAlarm?.shakeSensitivity ?: 2) }
    var memoryGridSize by remember { mutableIntStateOf(initialAlarm?.memoryGridSize ?: 3) }
    var typingQuote by remember { mutableStateOf(initialAlarm?.typingQuote ?: "I am awake, energized, and ready for today!") }
    var stepCount by remember { mutableIntStateOf(initialAlarm?.stepTargetCount ?: 20) }
    var squatCount by remember { mutableIntStateOf(initialAlarm?.squatTargetCount ?: 15) }

    // Repeat Days
    var selectedDays by remember { mutableStateOf(initialAlarm?.daysOfWeek ?: emptyList()) }

    // Snooze
    var isSnoozeEnabled by remember { mutableStateOf(initialAlarm?.isSnoozeEnabled ?: true) }
    var snoozeInterval by remember { mutableIntStateOf(initialAlarm?.snoozeIntervalMinutes ?: 5) }
    var maxSnoozeCount by remember { mutableIntStateOf(initialAlarm?.maxSnoozeCount ?: 3) }

    // Wake-Up Check
    var isWakeUpCheckEnabled by remember { mutableStateOf(initialAlarm?.isWakeUpCheckEnabled ?: false) }
    var wakeUpCheckMinutes by remember { mutableIntStateOf(initialAlarm?.wakeUpCheckMinutes ?: 15) }

    // Mute while solving mission
    var muteDuringMission by remember { mutableStateOf(initialAlarm?.muteDuringMission ?: true) }

    var showSoundSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var soundPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isSoundPreviewing by remember { mutableStateOf(false) }

    fun stopSoundPreview() {
        soundPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
        soundPlayer = null
        isSoundPreviewing = false
    }

    val activityPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    DisposableEffect(Unit) {
        onDispose { stopSoundPreview() }
    }

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    val current24Hour = when {
        isAm && hour12 == 12 -> 0
        isAm -> hour12
        !isAm && hour12 == 12 -> 12
        else -> hour12 + 12
    }
    val remainingTimeText = remember(current24Hour, minute, selectedDays, nowMillis) {
        formatCompactRemainingTime(current24Hour, minute, selectedDays, nowMillis)
    }

    val resolvedSoundName = remember(soundName, showSoundSheet) {
        SoundCatalog.resolveDisplayName(context, soundName, repository)
    }

    fun buildCurrentAlarm(): AlarmModel {
        val cleanQuote = typingQuote.trim().ifEmpty { "I am awake, energized, and ready for today!" }
        return (initialAlarm ?: AlarmModel(hour = current24Hour, minute = minute)).copy(
            hour = current24Hour,
            minute = minute,
            label = label.trim(),
            isEnabled = true,
            daysOfWeek = selectedDays,
            missionType = selectedMission,
            mathDifficulty = mathDifficulty,
            mathQuestionsCount = mathCount,
            shakeTargetCount = targetShakes,
            shakeSensitivity = shakeSensitivity,
            memoryGridSize = memoryGridSize,
            typingQuote = cleanQuote,
            stepTargetCount = stepCount,
            squatTargetCount = squatCount,
            soundResName = SoundCatalog.sanitizeSoundId(soundName),
            volume = volume,
            isLoudBoostEnabled = isLoudBoost,
            gentleWakeUpMinutes = gentleWakeMinutes,
            isVibrate = isVibrate,
            isSnoozeEnabled = isSnoozeEnabled,
            snoozeIntervalMinutes = snoozeInterval,
            maxSnoozeCount = maxSnoozeCount,
            isWakeUpCheckEnabled = isWakeUpCheckEnabled,
            wakeUpCheckMinutes = wakeUpCheckMinutes,
            muteDuringMission = muteDuringMission
        )
    }

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AlarmyBackground)
                    .statusBarsPadding()
                    .height(58.dp)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    stopSoundPreview()
                    onDismiss()
                }) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel", tint = TextWhite)
                }

                Text(
                    text = remainingTimeText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextWhite
                )

                TextButton(
                    onClick = {
                        stopSoundPreview()
                        val preview = buildCurrentAlarm()
                        val previewJson = Gson().toJson(preview)
                        val sIntent = Intent(context, AlarmService::class.java).apply {
                            putExtra("EXTRA_ALARM_ID", preview.id)
                            putExtra("EXTRA_SOUND_RES", preview.soundResName)
                            putExtra("EXTRA_LABEL", preview.label)
                            putExtra("EXTRA_GENTLE_MINUTES", preview.gentleWakeUpMinutes)
                            putExtra("EXTRA_VIBRATE", preview.isVibrate)
                            putExtra("EXTRA_VOLUME", preview.volume)
                            putExtra("EXTRA_LOUD_BOOST", preview.isLoudBoostEnabled)
                            putExtra("EXTRA_IS_PREVIEW", true)
                            putExtra("EXTRA_ALARM_JSON", previewJson)
                        }
                        ContextCompat.startForegroundService(context, sIntent)

                        val rIntent = Intent(context, AlarmRingingActivity::class.java).apply {
                            putExtra("EXTRA_ALARM_ID", preview.id)
                            putExtra("EXTRA_IS_PREVIEW", true)
                            putExtra("EXTRA_IS_WAKE_UP_CHECK", false)
                            putExtra("EXTRA_ALARM_JSON", previewJson)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(rIntent)
                    }
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Preview",
                        tint = AlarmyRed,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("Preview", color = AlarmyRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        },
        bottomBar = {
            Surface(color = AlarmyBackground, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Button(
                        onClick = {
                            stopSoundPreview()
                            onSave(buildCurrentAlarm())
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AlarmyRed)
                    ) {
                        Text(
                            text = "Save",
                            color = TextWhite,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        },
        containerColor = AlarmyBackground
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Wheel Time Picker
            WheelTimePicker(
                hour12 = hour12,
                minute = minute,
                isAm = isAm,
                onHourChanged = { hour12 = it },
                onMinuteChanged = { minute = it },
                onAmPmChanged = { isAm = it }
            )

            // 2. Repeat Card
            val dayLabels = listOf("S", "M", "T", "W", "T", "F", "S")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alarmyCard(shape = RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Repeat", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextWhite)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val allDays = listOf(1, 2, 3, 4, 5, 6, 7)
                        val weekdays = listOf(2, 3, 4, 5, 6)
                        QuickPresetText("Daily", selectedDays.sorted() == allDays) {
                            selectedDays = if (selectedDays.sorted() == allDays) emptyList() else allDays
                        }
                        QuickPresetText("Weekdays", selectedDays.sorted() == weekdays) {
                            selectedDays = if (selectedDays.sorted() == weekdays) emptyList() else weekdays
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    dayLabels.forEachIndexed { index, labelText ->
                        val dayNum = index + 1
                        val isSelected = selectedDays.contains(dayNum)
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) AlarmyRed else AlarmySurfaceElevated)
                                .bouncyClickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedDays = if (isSelected) {
                                        selectedDays.filter { it != dayNum }
                                    } else {
                                        selectedDays + dayNum
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = labelText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) TextWhite else TextSecondary
                            )
                        }
                    }
                }
            }

            // 3. Mission Card (Alarmy Horizontal Tiles)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alarmyCard(shape = RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mission", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextWhite)
                    Text(
                        text = selectedMission.displayName,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selectedMission == MissionType.NONE) TextMuted else AlarmyRed
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                val missionOptions = listOf(
                    Triple(MissionType.NONE, "Off", Icons.Default.NotificationsActive),
                    Triple(MissionType.MATH, "Math", Icons.Default.Calculate),
                    Triple(MissionType.SHAKE, "Shake", Icons.Default.Vibration),
                    Triple(MissionType.MEMORY_MATRIX, "Memory", Icons.Default.GridView),
                    Triple(MissionType.TYPING, "Typing", Icons.Default.Keyboard),
                    Triple(MissionType.STEPS, "Walk", Icons.AutoMirrored.Filled.DirectionsWalk),
                    Triple(MissionType.SQUAT, "Squat", Icons.Default.FitnessCenter)
                )

                fun selectMission(type: MissionType) {
                    selectedMission = type
                    if (type == MissionType.STEPS &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED
                    ) {
                        activityPermissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    missionOptions.forEach { (type, title, iconVector) ->
                        val isSelected = selectedMission == type
                        Column(
                            modifier = Modifier
                                .width(72.dp)
                                .height(72.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) AlarmyRedSoft else AlarmySurfaceElevated)
                                .border(
                                    1.dp,
                                    if (isSelected) AlarmyRed else Color.Transparent,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable { selectMission(type) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = iconVector,
                                contentDescription = title,
                                tint = if (isSelected) AlarmyRed else TextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = title,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) TextWhite else TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (selectedMission != MissionType.NONE) {
                    HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 12.dp))
                }

                when (selectedMission) {
                    MissionType.MATH -> {
                        Text("Difficulty", fontSize = 12.sp, color = TextSecondary)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(1 to "V.Easy", 2 to "Easy", 3 to "Normal", 4 to "Hard", 5 to "V.Hard").forEach { (lvl, name) ->
                                AlarmyChip(name, mathDifficulty == lvl) { mathDifficulty = lvl }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Problems: $mathCount", fontSize = 12.sp, color = TextSecondary)
                        Slider(
                            value = mathCount.toFloat(),
                            onValueChange = { mathCount = it.toInt() },
                            valueRange = 1f..20f,
                            steps = 18,
                            colors = SliderDefaults.colors(thumbColor = AlarmyRed, activeTrackColor = AlarmyRed, inactiveTrackColor = AlarmySurfaceElevated)
                        )
                    }

                    MissionType.SHAKE -> {
                        Text("Sensitivity", fontSize = 12.sp, color = TextSecondary)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(1 to "Low", 2 to "Medium", 3 to "High").forEach { (lvl, name) ->
                                AlarmyChip(name, shakeSensitivity == lvl) { shakeSensitivity = lvl }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Shakes: $targetShakes", fontSize = 12.sp, color = TextSecondary)
                        Slider(
                            value = targetShakes.toFloat(),
                            onValueChange = { targetShakes = it.toInt() },
                            valueRange = 5f..100f,
                            steps = 18,
                            colors = SliderDefaults.colors(thumbColor = AlarmyRed, activeTrackColor = AlarmyRed, inactiveTrackColor = AlarmySurfaceElevated)
                        )
                    }

                    MissionType.MEMORY_MATRIX -> {
                        Text("Grid Size", fontSize = 12.sp, color = TextSecondary)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(3 to "3×3", 4 to "4×4", 5 to "5×5").forEach { (dim, name) ->
                                AlarmyChip(name, memoryGridSize == dim) { memoryGridSize = dim }
                            }
                        }
                    }

                    MissionType.TYPING -> {
                        val presets = listOf(
                            "I am awake and ready for today!",
                            "No snooze, get up now!",
                            "Success starts with early mornings",
                            "الحمد لله الذي أحيانا بعد ما أماتنا"
                        )
                        Text("Quick presets", fontSize = 12.sp, color = TextSecondary)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            presets.forEach { preset ->
                                AlarmyChip(
                                    label = preset,
                                    selected = typingQuote.trim() == preset,
                                    onClick = { typingQuote = preset }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Phrase to type", fontSize = 12.sp, color = TextSecondary)
                            Text("${typingQuote.trim().length} chars", fontSize = 11.sp, color = TextMuted)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedTextField(
                            value = typingQuote,
                            onValueChange = { typingQuote = it },
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextWhite,
                                unfocusedTextColor = TextWhite,
                                focusedBorderColor = AlarmyRed,
                                unfocusedBorderColor = AlarmyDivider,
                                focusedContainerColor = AlarmyBackground,
                                unfocusedContainerColor = AlarmyBackground
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }

                    MissionType.STEPS -> {
                        Text("Target Steps: $stepCount", fontSize = 12.sp, color = TextSecondary)
                        Slider(
                            value = stepCount.toFloat(),
                            onValueChange = { stepCount = it.toInt() },
                            valueRange = 5f..100f,
                            steps = 18,
                            colors = SliderDefaults.colors(thumbColor = AlarmyRed, activeTrackColor = AlarmyRed, inactiveTrackColor = AlarmySurfaceElevated)
                        )
                    }

                    MissionType.SQUAT -> {
                        Text("Target Squats: $squatCount", fontSize = 12.sp, color = TextSecondary)
                        Slider(
                            value = squatCount.toFloat(),
                            onValueChange = { squatCount = it.toInt() },
                            valueRange = 5f..50f,
                            steps = 44,
                            colors = SliderDefaults.colors(thumbColor = AlarmyRed, activeTrackColor = AlarmyRed, inactiveTrackColor = AlarmySurfaceElevated)
                        )
                    }

                    MissionType.NONE -> Unit
                }
            }

            // 4. Sound & Volume Card (Alarmy style)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alarmyCard(shape = RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                // Inline Volume Slider + Vibrate toggle button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Slider(
                        value = volume,
                        onValueChange = {
                            volume = it
                            if (isSoundPreviewing) {
                                soundPlayer?.setVolume(it, it)
                            }
                        },
                        valueRange = 0.1f..1.0f,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = AlarmyRed,
                            activeTrackColor = AlarmyRed,
                            inactiveTrackColor = AlarmySurfaceElevated
                        )
                    )
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (isVibrate) AlarmyRedSoft else AlarmySurfaceElevated)
                            .clickable { isVibrate = !isVibrate },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Vibration,
                            contentDescription = "Toggle vibration",
                            tint = if (isVibrate) AlarmyRed else TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 10.dp))

                // Tappable Sound Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            stopSoundPreview()
                            showSoundSheet = true
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sound", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextWhite)
                        Text(
                            text = resolvedSoundName,
                            fontSize = 12.sp,
                            color = AlarmyRed,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                if (isSoundPreviewing) {
                                    stopSoundPreview()
                                } else {
                                    val player = SoundCatalog.createPreparedMediaPlayer(
                                        context = context,
                                        soundId = soundName,
                                        repository = repository,
                                        useAlarmUsage = false,
                                        isLooping = true
                                    )
                                    if (player != null) {
                                        runCatching {
                                            player.setVolume(volume, volume)
                                            player.start()
                                            soundPlayer = player
                                            isSoundPreviewing = true
                                        }.onFailure {
                                            runCatching { player.release() }
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (isSoundPreviewing) AlarmyRed else AlarmySurfaceElevated)
                        ) {
                            Icon(
                                imageVector = if (isSoundPreviewing) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = "Preview sound",
                                tint = TextWhite,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = TextMuted
                        )
                    }
                }

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 8.dp))

                EditorSwitchRow(
                    title = "Extra Loud Boost",
                    checked = isLoudBoost,
                    onCheckedChange = { isLoudBoost = it }
                )

                EditorSwitchRow(
                    title = "Mute While Solving Mission",
                    checked = muteDuringMission,
                    onCheckedChange = { muteDuringMission = it }
                )

                Spacer(modifier = Modifier.height(6.dp))
                Text("Gentle Wake-Up", fontSize = 12.sp, color = TextSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0 to "Off", 1 to "1 min", 2 to "2 min", 5 to "5 min").forEach { (mins, name) ->
                        AlarmyChip(name, gentleWakeMinutes == mins) { gentleWakeMinutes = mins }
                    }
                }
            }

            // 5. Snooze Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alarmyCard(shape = RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                EditorSwitchRow(
                    title = "Snooze",
                    checked = isSnoozeEnabled,
                    onCheckedChange = { isSnoozeEnabled = it }
                )
                if (isSnoozeEnabled) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Interval", fontSize = 12.sp, color = TextSecondary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1, 3, 5, 10, 15).forEach { interval ->
                            AlarmyChip("${interval}m", snoozeInterval == interval) { snoozeInterval = interval }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Max count", fontSize = 12.sp, color = TextSecondary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1 to "1×", 2 to "2×", 3 to "3×", 5 to "5×", 999 to "∞").forEach { (cnt, title) ->
                            AlarmyChip(title, maxSnoozeCount == cnt) { maxSnoozeCount = cnt }
                        }
                    }
                }
            }

            // 6. Wake-Up Check Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alarmyCard(shape = RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                EditorSwitchRow(
                    title = "Wake-Up Check",
                    subtitle = "Confirm you're still awake after X minutes",
                    checked = isWakeUpCheckEnabled,
                    onCheckedChange = { isWakeUpCheckEnabled = it }
                )
                if (isWakeUpCheckEnabled) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1, 3, 5, 10, 15, 20, 30).forEach { mins ->
                            AlarmyChip("${mins}m", wakeUpCheckMinutes == mins) { wakeUpCheckMinutes = mins }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Custom (1–30 min)", fontSize = 12.sp, color = TextSecondary)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = { if (wakeUpCheckMinutes > 1) wakeUpCheckMinutes-- },
                                enabled = wakeUpCheckMinutes > 1,
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(AlarmySurfaceElevated, CircleShape)
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "Decrease", tint = if (wakeUpCheckMinutes > 1) TextWhite else TextMuted)
                            }
                            Text(
                                text = "$wakeUpCheckMinutes min",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = AlarmyRed
                            )
                            IconButton(
                                onClick = { if (wakeUpCheckMinutes < 30) wakeUpCheckMinutes++ },
                                enabled = wakeUpCheckMinutes < 30,
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(AlarmySurfaceElevated, CircleShape)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Increase", tint = if (wakeUpCheckMinutes < 30) TextWhite else TextMuted)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            stopSoundPreview()
                            val previewAlarm = buildCurrentAlarm()
                            val checkIntent = Intent(context, AlarmRingingActivity::class.java).apply {
                                putExtra("EXTRA_ALARM_ID", previewAlarm.id)
                                putExtra("EXTRA_IS_WAKE_UP_CHECK", true)
                                putExtra("EXTRA_IS_PREVIEW", true)
                                putExtra("EXTRA_ALARM_JSON", Gson().toJson(previewAlarm))
                                putExtra(
                                    WakeUpCheckReceiver.EXTRA_CHECK_DEADLINE_MILLIS,
                                    System.currentTimeMillis() + 15_000L
                                )
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(checkIntent)
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AlarmyRed.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AlarmyRed),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Test Wake-Up Check (15s)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 7. Label Input
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                singleLine = true,
                maxLines = 1,
                placeholder = { Text("Label (e.g. Work, Fajr, Gym)", color = TextMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextWhite,
                    unfocusedTextColor = TextWhite,
                    focusedBorderColor = AlarmyRed,
                    unfocusedBorderColor = AlarmyDivider,
                    focusedContainerColor = AlarmyCard,
                    unfocusedContainerColor = AlarmyCard
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            // 8. Delete text button (when editing)
            if (initialAlarm != null && onDelete != null) {
                TextButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = DangerRed, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Delete Alarm", color = DangerRed, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }

        if (showSoundSheet) {
            SoundPickerSheet(
                currentSound = soundName,
                onSoundSelected = {
                    soundName = it
                    showSoundSheet = false
                },
                onDismiss = { showSoundSheet = false }
            )
        }

        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                title = { Text("Delete Alarm", color = TextWhite) },
                text = { Text("Are you sure you want to delete this alarm?", color = TextSecondary) },
                confirmButton = {
                    TextButton(onClick = {
                        showDeleteConfirm = false
                        onDelete?.invoke()
                    }) {
                        Text("Delete", color = DangerRed, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text("Cancel", color = TextWhite)
                    }
                },
                containerColor = AlarmyCard
            )
        }
    }
}

@Composable
private fun QuickPresetText(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) AlarmyRedSoft else AlarmySurfaceElevated,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) AlarmyRed else TextSecondary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun AlarmyChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = AlarmyRed,
            selectedLabelColor = TextWhite,
            containerColor = AlarmySurfaceElevated,
            labelColor = TextSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = Color.Transparent,
            selectedBorderColor = AlarmyRed
        )
    )
}

@Composable
private fun EditorSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextWhite)
            if (subtitle != null) {
                Text(subtitle, fontSize = 11.sp, color = TextMuted)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = TextWhite,
                checkedTrackColor = AlarmyRed,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = AlarmySurfaceElevated,
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}
