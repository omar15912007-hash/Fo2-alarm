package com.fajralarm.app

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.fajralarm.app.data.AlarmModel
import com.fajralarm.app.data.AlarmRepository
import com.fajralarm.app.data.MissionType
import com.fajralarm.app.data.PendingWakeUpCheck
import com.fajralarm.app.data.SoundCatalog
import com.fajralarm.app.receiver.AlarmScheduler
import com.fajralarm.app.receiver.WakeUpCheckReceiver
import com.fajralarm.app.service.AlarmService
import com.fajralarm.app.ui.components.TwinBellAlarmClockLogo
import com.fajralarm.app.ui.ringing.AlarmRingingActivity
import com.fajralarm.app.ui.screens.*
import com.fajralarm.app.ui.theme.*
import com.fajralarm.app.updater.AppUpdateManager
import com.fajralarm.app.updater.GlassmorphicUpdateDialog
import com.fajralarm.app.updater.UpdateManifest
import com.fajralarm.app.updater.UpdateState
import com.google.gson.Gson
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

enum class MainTab(val title: String, val icon: ImageVector) {
    ALARMS("Alarm", Icons.Default.Alarm),
    MISSIONS("Mission", Icons.Default.Extension),
    HISTORY("Morning", Icons.Default.WbSunny),
    SETTINGS("Setting", Icons.Default.Settings)
}

private sealed class AppScreenState {
    data object Main : AppScreenState()
    data object AddAlarm : AppScreenState()
    data class EditAlarm(val alarm: AlarmModel) : AppScreenState()
}

class MainActivity : ComponentActivity() {

    private var onAppResume: (() -> Unit)? = null

    override fun onResume() {
        super.onResume()
        onAppResume?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        val repository = AlarmRepository(this)

        setContent {
            FajrAlarmTheme {
                var alarms by remember { mutableStateOf(repository.getAllAlarms()) }
                var pendingWakeUpChecks by remember { mutableStateOf(repository.getPendingWakeUpChecks()) }
                var globalSettings by remember { mutableStateOf(repository.getGlobalSettings()) }
                var currentTab by remember { mutableStateOf(MainTab.ALARMS) }
                var activeScreen by remember { mutableStateOf<AppScreenState>(AppScreenState.Main) }
                var startupUpdateManifest by remember { mutableStateOf<UpdateManifest?>(null) }
                var showOnboarding by remember { mutableStateOf(!repository.hasCompletedOnboarding()) }
                val permissionTick = rememberPermissionRefreshTick()
                var gateManualTick by remember { mutableIntStateOf(0) }
                val gateTick = permissionTick + gateManualTick

                val isAccessibilityActive = remember(gateTick) {
                    PermissionStatusHelper.isAccessibilityServiceEnabled(this@MainActivity)
                }
                val isDeviceAdminActive = remember(gateTick) {
                    PermissionStatusHelper.isDeviceAdminActive(this@MainActivity)
                }
                val mustBlockForRestrictedSettings =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        globalSettings.isRestrictedSettingsGateRequired() &&
                        !isAccessibilityActive

                val gateDeviceAdminLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) {
                    gateManualTick++
                }

                DisposableEffect(Unit) {
                    onAppResume = {
                        alarms = repository.getAllAlarms()
                        pendingWakeUpChecks = repository.getPendingWakeUpChecks()
                        globalSettings = repository.getGlobalSettings()
                        gateManualTick++
                    }
                    onDispose {
                        onAppResume = null
                    }
                }

                LaunchedEffect(Unit) {
                    val updateResult = AppUpdateManager.checkUpdate()
                    if (updateResult is UpdateState.UpdateAvailable) {
                        startupUpdateManifest = updateResult.manifest
                    }
                }

                if (mustBlockForRestrictedSettings) {
                    RestrictedSettingsGateScreen(
                        isAccessibilityActive = isAccessibilityActive,
                        isDeviceAdminActive = isDeviceAdminActive,
                        onOpenAppInfo = { PermissionStatusHelper.openAppDetails(this@MainActivity) },
                        onOpenAccessibility = { PermissionStatusHelper.openAccessibilitySettings(this@MainActivity) },
                        onActivateDeviceAdmin = {
                            runCatching {
                                gateDeviceAdminLauncher.launch(
                                    PermissionStatusHelper.buildDeviceAdminIntent(this@MainActivity)
                                )
                            }.onFailure {
                                PermissionStatusHelper.openDeviceAdminSettings(this@MainActivity)
                            }
                        },
                        onOpenDeviceAdminList = { PermissionStatusHelper.openDeviceAdminSettings(this@MainActivity) }
                    )
                    return@FajrAlarmTheme
                }

                AnimatedContent(
                    targetState = activeScreen,
                    transitionSpec = {
                        if (targetState is AppScreenState.Main) {
                            (slideInVertically(
                                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy),
                                initialOffsetY = { -it / 5 }
                            ) + fadeIn()).togetherWith(
                                slideOutVertically(
                                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy),
                                    targetOffsetY = { it }
                                ) + fadeOut()
                            )
                        } else {
                            (slideInVertically(
                                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy),
                                initialOffsetY = { it }
                            ) + fadeIn()).togetherWith(
                                slideOutVertically(
                                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy),
                                    targetOffsetY = { -it / 5 }
                                ) + fadeOut()
                            )
                        }
                    },
                    label = "screenTransition"
                ) { screenState ->
                    when (screenState) {
                        is AppScreenState.AddAlarm -> {
                            AlarmEditorScreen(
                                onDismiss = { activeScreen = AppScreenState.Main },
                                onSave = { newAlarm ->
                                    val cleanAlarm = newAlarm.copy(
                                        isEnabled = true,
                                        currentSnoozeCount = 0
                                    )
                                    repository.saveOrUpdateAlarm(cleanAlarm)
                                    AlarmScheduler.scheduleAlarm(this@MainActivity, cleanAlarm)
                                    alarms = repository.getAllAlarms()
                                    Toast.makeText(
                                        this@MainActivity,
                                        formatCompactRemainingTime(cleanAlarm.hour, cleanAlarm.minute, cleanAlarm.daysOfWeek),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    activeScreen = AppScreenState.Main
                                }
                            )
                        }

                        is AppScreenState.EditAlarm -> {
                            AlarmEditorScreen(
                                initialAlarm = screenState.alarm,
                                onDismiss = { activeScreen = AppScreenState.Main },
                                onSave = { updated ->
                                    // Always enable and reschedule on Save (Alarmy behavior)
                                    val cleanAlarm = updated.copy(
                                        isEnabled = true,
                                        currentSnoozeCount = 0
                                    )
                                    repository.saveOrUpdateAlarm(cleanAlarm)
                                    AlarmScheduler.scheduleAlarm(this@MainActivity, cleanAlarm)
                                    if (!cleanAlarm.isWakeUpCheckEnabled) {
                                        WakeUpCheckReceiver.cancelWakeUpCheck(this@MainActivity, cleanAlarm.id)
                                    }
                                    alarms = repository.getAllAlarms()
                                    pendingWakeUpChecks = repository.getPendingWakeUpChecks()
                                    Toast.makeText(
                                        this@MainActivity,
                                        formatCompactRemainingTime(cleanAlarm.hour, cleanAlarm.minute, cleanAlarm.daysOfWeek),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    activeScreen = AppScreenState.Main
                                },
                                onDelete = {
                                    AlarmScheduler.cancelAlarm(this@MainActivity, screenState.alarm.id)
                                    WakeUpCheckReceiver.cancelWakeUpCheck(this@MainActivity, screenState.alarm.id)
                                    repository.deleteAlarm(screenState.alarm.id)
                                    alarms = repository.getAllAlarms()
                                    pendingWakeUpChecks = repository.getPendingWakeUpChecks()
                                    activeScreen = AppScreenState.Main
                                }
                            )
                        }

                        is AppScreenState.Main -> {
                            Scaffold(
                                bottomBar = {
                                    Column {
                                        HorizontalDivider(color = AlarmyDivider, thickness = 1.dp)
                                        NavigationBar(
                                            containerColor = AlarmyCardDisabled,
                                            contentColor = TextWhite,
                                            tonalElevation = 0.dp
                                        ) {
                                            MainTab.entries.forEach { tab ->
                                                val isSelected = currentTab == tab
                                                NavigationBarItem(
                                                    selected = isSelected,
                                                    onClick = { currentTab = tab },
                                                    icon = {
                                                        Icon(
                                                            imageVector = tab.icon,
                                                            contentDescription = tab.title,
                                                            tint = if (isSelected) AlarmyRed else TextMuted
                                                        )
                                                    },
                                                    label = {
                                                        Text(
                                                            text = tab.title,
                                                            fontSize = 11.sp,
                                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                            color = if (isSelected) AlarmyRed else TextMuted,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    },
                                                    colors = NavigationBarItemDefaults.colors(
                                                        indicatorColor = Color.Transparent
                                                    )
                                                )
                                            }
                                        }
                                    }
                                },
                                floatingActionButton = {
                                    if (currentTab == MainTab.ALARMS) {
                                        val fabInteraction = remember { MutableInteractionSource() }
                                        FloatingActionButton(
                                            onClick = { activeScreen = AppScreenState.AddAlarm },
                                            interactionSource = fabInteraction,
                                            containerColor = AlarmyRed,
                                            contentColor = TextWhite,
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .size(58.dp)
                                                .bouncyPress(fabInteraction)
                                        ) {
                                            Icon(
                                                Icons.Default.Add,
                                                contentDescription = "Add Alarm",
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    }
                                },
                                containerColor = AlarmyBackground
                            ) { innerPadding ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                ) {
                                    AnimatedContent(
                                        targetState = currentTab,
                                        transitionSpec = {
                                            fadeIn().togetherWith(fadeOut())
                                        },
                                        label = "tabTransition"
                                    ) { tab ->
                                        when (tab) {
                                            MainTab.ALARMS -> {
                                                AlarmsTabContent(
                                                    alarms = alarms,
                                                    pendingWakeUpChecks = pendingWakeUpChecks,
                                                    onConfirmWakeUpCheck = { alarmId ->
                                                        WakeUpCheckReceiver.cancelWakeUpCheck(this@MainActivity, alarmId)
                                                        pendingWakeUpChecks = repository.getPendingWakeUpChecks()
                                                        Toast.makeText(this@MainActivity, "Wake-Up Check confirmed!", Toast.LENGTH_SHORT).show()
                                                    },
                                                    onRefreshPendingChecks = {
                                                        pendingWakeUpChecks = repository.getPendingWakeUpChecks()
                                                    },
                                                    onAlarmClick = { activeScreen = AppScreenState.EditAlarm(it) },
                                                    onToggle = { alarm, isEnabled ->
                                                        val updated = alarm.copy(isEnabled = isEnabled, currentSnoozeCount = 0)
                                                        repository.saveOrUpdateAlarm(updated)
                                                        if (isEnabled) {
                                                            AlarmScheduler.scheduleAlarm(this@MainActivity, updated)
                                                            Toast.makeText(
                                                                this@MainActivity,
                                                                formatCompactRemainingTime(updated.hour, updated.minute, updated.daysOfWeek),
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        } else {
                                                            AlarmScheduler.cancelAlarm(this@MainActivity, updated.id)
                                                            WakeUpCheckReceiver.cancelWakeUpCheck(this@MainActivity, updated.id)
                                                        }
                                                        alarms = repository.getAllAlarms()
                                                        pendingWakeUpChecks = repository.getPendingWakeUpChecks()
                                                    },
                                                    onDuplicate = { alarm ->
                                                        val copyAlarm = alarm.copy(
                                                            id = UUID.randomUUID().toString(),
                                                            currentSnoozeCount = 0,
                                                            isEnabled = true
                                                        )
                                                        repository.saveOrUpdateAlarm(copyAlarm)
                                                        AlarmScheduler.scheduleAlarm(this@MainActivity, copyAlarm)
                                                        alarms = repository.getAllAlarms()
                                                        Toast.makeText(this@MainActivity, "Alarm duplicated", Toast.LENGTH_SHORT).show()
                                                    },
                                                    onPreview = { alarm ->
                                                        testAlarmNow(alarm)
                                                    },
                                                    onDelete = { alarm ->
                                                        AlarmScheduler.cancelAlarm(this@MainActivity, alarm.id)
                                                        WakeUpCheckReceiver.cancelWakeUpCheck(this@MainActivity, alarm.id)
                                                        repository.deleteAlarm(alarm.id)
                                                        alarms = repository.getAllAlarms()
                                                        pendingWakeUpChecks = repository.getPendingWakeUpChecks()
                                                    },
                                                    onCreateAlarm = { activeScreen = AppScreenState.AddAlarm }
                                                )
                                            }

                                            MainTab.MISSIONS -> {
                                                MissionsPreviewTab()
                                            }

                                            MainTab.HISTORY -> {
                                                HistoryStatsTab(repository = repository)
                                            }

                                            MainTab.SETTINGS -> {
                                                GlobalSettingsTab(
                                                    repository = repository,
                                                    onTestShield = { testAlarmNow(alarms.firstOrNull()) },
                                                    onSettingsChanged = {
                                                        globalSettings = repository.getGlobalSettings()
                                                        gateManualTick++
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (showOnboarding) {
                    FirstTimeOnboardingDialog(
                        onComplete = {
                            repository.setCompletedOnboarding(true)
                            showOnboarding = false
                        }
                    )
                }

                startupUpdateManifest?.let { manifest ->
                    GlassmorphicUpdateDialog(
                        manifest = manifest,
                        onDismiss = { startupUpdateManifest = null }
                    )
                }
            }
        }
    }

    private fun testAlarmNow(alarm: AlarmModel?) {
        val target = alarm ?: AlarmModel(hour = 7, minute = 0, label = "Alarm Preview")
        val targetJson = Gson().toJson(target)
        val serviceIntent = Intent(this, AlarmService::class.java).apply {
            putExtra("EXTRA_ALARM_ID", target.id)
            putExtra("EXTRA_SOUND_RES", SoundCatalog.sanitizeSoundId(target.soundResName))
            putExtra("EXTRA_LABEL", target.label)
            putExtra("EXTRA_GENTLE_MINUTES", target.gentleWakeUpMinutes)
            putExtra("EXTRA_VIBRATE", target.isVibrate)
            putExtra("EXTRA_VOLUME", target.volume)
            putExtra("EXTRA_LOUD_BOOST", target.isLoudBoostEnabled)
            putExtra("EXTRA_IS_PREVIEW", true)
            putExtra("EXTRA_ALARM_JSON", targetJson)
        }
        ContextCompat.startForegroundService(this, serviceIntent)

        val ringIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            putExtra("EXTRA_ALARM_ID", target.id)
            putExtra("EXTRA_IS_PREVIEW", true)
            putExtra("EXTRA_IS_WAKE_UP_CHECK", false)
            putExtra("EXTRA_ALARM_JSON", targetJson)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(ringIntent)
    }
}

@Composable
fun AlarmsTabContent(
    alarms: List<AlarmModel>,
    pendingWakeUpChecks: List<PendingWakeUpCheck> = emptyList(),
    onConfirmWakeUpCheck: (String) -> Unit = {},
    onRefreshPendingChecks: () -> Unit = {},
    onAlarmClick: (AlarmModel) -> Unit,
    onToggle: (AlarmModel, Boolean) -> Unit,
    onDuplicate: (AlarmModel) -> Unit,
    onPreview: (AlarmModel) -> Unit,
    onDelete: (AlarmModel) -> Unit,
    onCreateAlarm: () -> Unit = {}
) {
    // Live 15-second ticker so countdown updates automatically
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            nowMillis = System.currentTimeMillis()
            onRefreshPendingChecks()
        }
    }

    val activePendingChecks = remember(pendingWakeUpChecks, nowMillis) {
        pendingWakeUpChecks.filter { check ->
            when {
                check.activeDeadlineMillis > 0L -> check.activeDeadlineMillis >= nowMillis
                else -> check.triggerAtMillis + (15 * 60_000L) >= nowMillis
            }
        }
    }

    val earliestAlarm = remember(alarms, nowMillis) {
        alarms
            .filter { it.isEnabled }
            .minByOrNull { AlarmScheduler.computeNextTriggerMillis(it.hour, it.minute, it.daysOfWeek, nowMillis) }
    }

    val heroTitle = remember(earliestAlarm, nowMillis) {
        if (earliestAlarm != null) {
            formatCompactRemainingTime(earliestAlarm.hour, earliestAlarm.minute, earliestAlarm.daysOfWeek, nowMillis)
        } else {
            "All alarms are off"
        }
    }

    val heroSubtitle = remember(earliestAlarm, nowMillis) {
        if (earliestAlarm != null) {
            val triggerMillis = AlarmScheduler.computeNextTriggerMillis(
                earliestAlarm.hour,
                earliestAlarm.minute,
                earliestAlarm.daysOfWeek,
                nowMillis
            )
            formatNextAlarmDateTime(triggerMillis, nowMillis)
        } else {
            "Tap + to add an alarm"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        // Alarmy Signature Top Hero Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 18.dp, bottom = 18.dp)
        ) {
            Text(
                text = heroTitle,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = if (earliestAlarm != null) TextWhite else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = heroSubtitle,
                fontSize = 13.sp,
                color = TextMuted
            )
        }

        if (activePendingChecks.isNotEmpty()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                activePendingChecks.forEach { check ->
                    val statusText = if (check.activeDeadlineMillis > 0L) {
                        val secsLeft = WakeUpCheckReceiver.computeRemainingCheckSeconds(check.activeDeadlineMillis, nowMillis)
                        "Active countdown · ${secsLeft}s left"
                    } else {
                        val minsLeft = ((check.triggerAtMillis - nowMillis).coerceAtLeast(0L) + 59_999L) / 60_000L
                        if (minsLeft <= 1L) "Check starting soon" else "Check in ${minsLeft} min"
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = AlarmyRedSoft,
                        border = BorderStroke(1.dp, AlarmyRed.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Visibility,
                                    contentDescription = null,
                                    tint = AlarmyRed,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Wake-Up Check Pending · ${check.alarmLabel.ifBlank { "Alarm" }}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TextWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = statusText,
                                        fontSize = 11.sp,
                                        color = TextSecondary
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = { onConfirmWakeUpCheck(check.alarmId) },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "I'm Awake",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AlarmyDeepBackground
                                )
                            }
                        }
                    }
                }
            }
        }

        if (alarms.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = 80.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Alarm,
                        contentDescription = null,
                        tint = TextMuted.copy(alpha = 0.6f),
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "No alarms yet",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextWhite
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Create your first alarm with a wake-up mission.",
                        fontSize = 13.sp,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = onCreateAlarm,
                        colors = ButtonDefaults.buttonColors(containerColor = AlarmyRed),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = TextWhite, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Alarm", color = TextWhite, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 100.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(alarms, key = { it.id }) { alarm ->
                    AlarmItemCard(
                        alarm = alarm,
                        onClick = { onAlarmClick(alarm) },
                        onToggle = { isChecked -> onToggle(alarm, isChecked) },
                        onPreview = { onPreview(alarm) },
                        onDuplicate = { onDuplicate(alarm) },
                        onDelete = { onDelete(alarm) }
                    )
                }
            }
        }
    }
}

@Composable
fun AlarmItemCard(
    alarm: AlarmModel,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onPreview: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val isPm = alarm.hour >= 12
    val hour12 = when {
        alarm.hour == 0 -> 12
        alarm.hour > 12 -> alarm.hour - 12
        else -> alarm.hour
    }
    val amPmString = if (isPm) "PM" else "AM"
    val repeatSummary = remember(alarm.daysOfWeek) { formatRepeatSummary(alarm.daysOfWeek) }
    val headerText = if (alarm.label.isNotBlank()) "$repeatSummary · ${alarm.label}" else repeatSummary
    val missionSummary = remember(alarm) { formatMissionSummary(alarm) }
    val missionIcon = remember(alarm.missionType) { missionIconFor(alarm.missionType) }
    val isCustomSound = SoundCatalog.isCustomSound(alarm.soundResName)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .alarmyCard(shape = RoundedCornerShape(16.dp), isActive = alarm.isEnabled)
            .bouncyClickable(pressedScale = 0.985f) { onClick() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 14.dp)
        ) {
            // Top Row: Repeat · Label + 3-dot Menu
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = headerText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (alarm.isEnabled) TextSecondary else TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Alarm options",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = AlarmySurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("Preview", color = TextWhite) },
                            leadingIcon = {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = TextSecondary)
                            },
                            onClick = {
                                menuExpanded = false
                                onPreview()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Duplicate", color = TextWhite) },
                            leadingIcon = {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, tint = TextSecondary)
                            },
                            onClick = {
                                menuExpanded = false
                                onDuplicate()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete", color = DangerRed) },
                            leadingIcon = {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = DangerRed)
                            },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }

            // Middle Row: Large Tabular Time + Alarmy Switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = String.format("%02d:%02d", hour12, alarm.minute),
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (alarm.isEnabled) TextWhite else TextMuted,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = amPmString,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (alarm.isEnabled) TextSecondary else TextSubtle,
                        modifier = Modifier.padding(bottom = 7.dp)
                    )
                }

                Switch(
                    checked = alarm.isEnabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextWhite,
                        checkedTrackColor = AlarmyRed,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = AlarmySurfaceElevated,
                        uncheckedBorderColor = Color.Transparent
                    )
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Bottom Row: Compact Mission Chip + optional badges
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (alarm.isEnabled && alarm.missionType != MissionType.NONE) AlarmyRedSoft else AlarmySurfaceElevated
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = missionIcon,
                            contentDescription = null,
                            tint = if (alarm.isEnabled && alarm.missionType != MissionType.NONE) AlarmyRed else TextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = missionSummary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (alarm.isEnabled && alarm.missionType != MissionType.NONE) AlarmyRed else TextSecondary
                        )
                    }
                }

                if (alarm.isWakeUpCheckEnabled) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = "Wake-Up Check enabled",
                        tint = if (alarm.isEnabled) TextSecondary else TextSubtle,
                        modifier = Modifier.size(15.dp)
                    )
                }

                if (isCustomSound) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = "Custom ringtone",
                        tint = if (alarm.isEnabled) TextSecondary else TextSubtle,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

fun formatNextAlarmDateTime(triggerMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val tomorrowCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
    val targetCal = Calendar.getInstance().apply { timeInMillis = triggerMillis }
    val timeStr = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(triggerMillis))

    val isToday = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
        nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
    val isTomorrow = tomorrowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
        tomorrowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)

    val dayLabel = when {
        isToday -> "Today"
        isTomorrow -> "Tomorrow"
        else -> SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(triggerMillis))
    }
    return "$dayLabel, $timeStr"
}

private fun formatRepeatSummary(daysOfWeek: List<Int>): String {
    if (daysOfWeek.isEmpty()) return "Once"
    val sorted = daysOfWeek.distinct().sorted()
    if (sorted == listOf(1, 2, 3, 4, 5, 6, 7)) return "Every day"
    if (sorted == listOf(2, 3, 4, 5, 6)) return "Weekdays"
    if (sorted == listOf(1, 7)) return "Weekends"
    val names = mapOf(
        1 to "Sun", 2 to "Mon", 3 to "Tue",
        4 to "Wed", 5 to "Thu", 6 to "Fri", 7 to "Sat"
    )
    return sorted.mapNotNull { names[it] }.joinToString(", ")
}

private fun formatMissionSummary(alarm: AlarmModel): String {
    return when (alarm.missionType) {
        MissionType.NONE -> "Off"
        MissionType.MATH -> {
            val diff = when (alarm.mathDifficulty) {
                1 -> "V.Easy"
                2 -> "Easy"
                3 -> "Normal"
                4 -> "Hard"
                else -> "V.Hard"
            }
            "Math · $diff ×${alarm.mathQuestionsCount}"
        }
        MissionType.SHAKE -> "Shake ×${alarm.shakeTargetCount}"
        MissionType.MEMORY_MATRIX -> "Memory ${alarm.memoryGridSize}×${alarm.memoryGridSize}"
        MissionType.TYPING -> "Typing"
        MissionType.STEPS -> "Walk ${alarm.stepTargetCount}"
        MissionType.SQUAT -> "Squat ${alarm.squatTargetCount}"
    }
}

private fun missionIconFor(type: MissionType): ImageVector = when (type) {
    MissionType.NONE -> Icons.Default.NotificationsActive
    MissionType.MATH -> Icons.Default.Calculate
    MissionType.SHAKE -> Icons.Default.Vibration
    MissionType.MEMORY_MATRIX -> Icons.Default.GridView
    MissionType.TYPING -> Icons.Default.Keyboard
    MissionType.STEPS -> Icons.AutoMirrored.Filled.DirectionsWalk
    MissionType.SQUAT -> Icons.Default.FitnessCenter
}

@Composable
fun FirstTimeOnboardingDialog(
    onComplete: () -> Unit
) {
    val context = LocalContext.current
    val permissionTick = rememberPermissionRefreshTick()

    val hasExactAlarm = remember(permissionTick) {
        PermissionStatusHelper.hasExactAlarmPermission(context)
    }
    val isIgnoringBattery = remember(permissionTick) {
        PermissionStatusHelper.isIgnoringBatteryOptimizations(context)
    }
    val canDrawOverlays = remember(permissionTick) {
        PermissionStatusHelper.canDrawOverlays(context)
    }
    val hasNotifications = remember(permissionTick) {
        PermissionStatusHelper.hasNotificationPermission(context)
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onComplete,
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.85f),
            shape = RoundedCornerShape(22.dp),
            color = AlarmyCard,
            border = BorderStroke(1.dp, AlarmyDivider)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TwinBellAlarmClockLogo(size = 64.dp, isRinging = false)
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Welcome to Fo2",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextWhite,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Alarm app that stops only after you finish a mission.",
                        fontSize = 13.sp,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "Permissions",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextWhite,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    OnboardingPermissionRow(
                        title = "Exact alarms",
                        desc = "Ring on the exact minute you set.",
                        isGranted = hasExactAlarm,
                        onClick = { PermissionStatusHelper.requestExactAlarm(context) }
                    )
                    OnboardingPermissionRow(
                        title = "Notifications",
                        desc = "Show ringing controls and Wake-Up Check.",
                        isGranted = hasNotifications,
                        onClick = { PermissionStatusHelper.openNotificationSettings(context) }
                    )
                    OnboardingPermissionRow(
                        title = "Unrestricted battery",
                        desc = "Keep scheduled alarms alive in the background.",
                        isGranted = isIgnoringBattery,
                        onClick = { PermissionStatusHelper.requestIgnoreBatteryOptimizations(context) }
                    )
                    OnboardingPermissionRow(
                        title = "Display over other apps",
                        desc = "Open missions over the lock screen.",
                        isGranted = canDrawOverlays,
                        onClick = { PermissionStatusHelper.requestOverlayPermission(context) }
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                val startOnboardingInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = onComplete,
                    interactionSource = startOnboardingInteraction,
                    colors = ButtonDefaults.buttonColors(containerColor = AlarmyBlue),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .bouncyPress(startOnboardingInteraction)
                ) {
                    Text(
                        text = "Continue",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextWhite
                    )
                }
            }
        }
    }
}

@Composable
fun RestrictedSettingsGateScreen(
    isAccessibilityActive: Boolean,
    isDeviceAdminActive: Boolean,
    onOpenAppInfo: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onActivateDeviceAdmin: () -> Unit,
    onOpenDeviceAdminList: () -> Unit
) {
    Scaffold(containerColor = AlarmyBackground) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    TwinBellAlarmClockLogo(size = 76.dp, isRinging = false)
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Setup required",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextWhite,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Android blocks alarm protection for apps installed outside Google Play. Complete steps 1 and 2 to unlock Fo2.",
                        fontSize = 13.sp,
                        color = TextSecondary,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center
                    )
                }

                // Step 1 — Allow restricted settings (real sequential step)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = AlarmyCard,
                    border = BorderStroke(1.dp, AlarmyDivider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "1. Allow restricted settings",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextWhite
                        )
                        Text(
                            text = "If the option isn't visible yet, tap Open Accessibility once and select Fo2 first. Then open App Info, tap the menu (⋮) in the top right, and select Allow restricted settings.",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            lineHeight = 18.sp
                        )
                        OutlinedButton(
                            onClick = onOpenAppInfo,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, AlarmyBlue.copy(alpha = 0.6f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AlarmyTeal),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open App Info", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Step 2 — Turn on Alarm Shield (verifies unlock)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = AlarmyCard,
                    border = BorderStroke(
                        1.dp,
                        if (isAccessibilityActive) EmeraldGreen.copy(alpha = 0.6f) else AlarmyDivider
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "2. Turn on Alarm Shield",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextWhite
                            )
                            Surface(
                                color = if (isAccessibilityActive) EmeraldGreen.copy(alpha = 0.16f) else AmberWarning.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = if (isAccessibilityActive) "Active" else "Required",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isAccessibilityActive) EmeraldGreen else AmberWarning,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Text(
                            text = "Open Accessibility, go to Downloaded apps, and turn on Alarm Shield (Anti-Dismissal). Fo2 unlocks automatically once enabled.",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            lineHeight = 18.sp
                        )
                        Button(
                            onClick = onOpenAccessibility,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AlarmyBlue),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open Accessibility", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextWhite)
                        }
                    }
                }

                // Step 3 — Recommended Prevent Uninstall (Device Admin)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = AlarmyCard,
                    border = BorderStroke(
                        1.dp,
                        if (isDeviceAdminActive) EmeraldGreen.copy(alpha = 0.6f) else AlarmyDivider
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "3. Prevent uninstall",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextWhite
                            )
                            Surface(
                                color = if (isDeviceAdminActive) EmeraldGreen.copy(alpha = 0.16f) else AlarmySurfaceElevated,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = if (isDeviceAdminActive) "Active" else "Recommended",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isDeviceAdminActive) EmeraldGreen else TextSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Text(
                            text = "Blocks deleting Fo2 so active alarms cannot be bypassed.",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            lineHeight = 18.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onActivateDeviceAdmin,
                                enabled = !isDeviceAdminActive,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (isDeviceAdminActive) EmeraldGreen.copy(alpha = 0.4f) else AlarmyBlue.copy(alpha = 0.6f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextWhite),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (isDeviceAdminActive) "Device Admin active" else "Activate Device Admin",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (!isDeviceAdminActive) {
                                TextButton(onClick = onOpenDeviceAdminList) {
                                    Text("System list", fontSize = 12.sp, color = AlarmyTeal)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = AlarmySurfaceElevated,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isAccessibilityActive) {
                        "Alarm Shield is active. Unlocking Fo2..."
                    } else {
                        "Waiting for Alarm Shield. Fo2 unlocks automatically."
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isAccessibilityActive) EmeraldGreen else TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }
        }
    }
}

@Composable
private fun OnboardingPermissionRow(
    title: String,
    desc: String,
    isGranted: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = if (isGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = null,
                tint = if (isGranted) EmeraldGreen else AmberWarning,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextWhite)
                Text(desc, fontSize = 11.sp, color = TextMuted)
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (!isGranted) {
            OutlinedButton(
                onClick = onClick,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AlarmyTeal),
                border = BorderStroke(1.dp, AlarmyBlue.copy(alpha = 0.5f))
            ) {
                Text("Allow", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Surface(
                color = EmeraldGreen.copy(alpha = 0.15f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = "Active",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = EmeraldGreen,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
