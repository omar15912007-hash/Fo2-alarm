package com.fajralarm.app.ui.screens

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fajralarm.app.BuildConfig
import com.fajralarm.app.data.AlarmRepository
import com.fajralarm.app.data.AppGlobalSettings
import com.fajralarm.app.data.SoundCatalog
import com.fajralarm.app.receiver.AlarmDeviceAdminReceiver
import com.fajralarm.app.service.AlarmAccessibilityService
import com.fajralarm.app.ui.theme.*
import com.fajralarm.app.updater.AppUpdateManager
import com.fajralarm.app.updater.GlassmorphicUpdateDialog
import com.fajralarm.app.updater.UpdateManifest
import com.fajralarm.app.updater.UpdateState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Centralized, resilient permission verification & deep-link launcher utility.
 * Handles OEM quirks and delayed AppOp/DeviceIdle state propagation on Android 12–15+.
 */
object PermissionStatusHelper {

    fun hasExactAlarmPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am?.canScheduleExactAlarms() ?: true
        } else {
            true
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } else {
            true
        }
    }

    fun canDrawOverlays(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    fun isDeviceAdminActive(context: Context): Boolean {
        return runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            val compName = ComponentName(context, AlarmDeviceAdminReceiver::class.java)
            dpm?.isAdminActive(compName) ?: false
        }.getOrDefault(false)
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            val enabledList = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).orEmpty()
            val targetClass = AlarmAccessibilityService::class.java.name
            val targetShortClass = ".service.AlarmAccessibilityService"
            if (enabledList.any { info ->
                    val si = info.resolveInfo?.serviceInfo
                    si?.packageName == context.packageName &&
                        (si.name == targetClass || si.name.endsWith("AlarmAccessibilityService"))
                }
            ) {
                return@runCatching true
            }

            val colonSplitter = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val fullId1 = "${context.packageName}/$targetClass"
            val fullId2 = "${context.packageName}/$targetShortClass"
            colonSplitter.split(':').any {
                it.equals(fullId1, ignoreCase = true) || it.equals(fullId2, ignoreCase = true)
            }
        }.getOrDefault(false)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.canUseFullScreenIntent() ?: true
        } else {
            true
        }
    }

    fun requestExactAlarm(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }.onFailure {
                openAppDetails(context)
            }
        }
    }

    fun requestIgnoreBatteryOptimizations(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }.onFailure {
                runCatching {
                    val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(fallback)
                }.onFailure {
                    openAppDetails(context)
                }
            }
        }
    }

    fun requestOverlayPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }.onFailure {
                openAppDetails(context)
            }
        }
    }

    fun buildDeviceAdminIntent(context: Context): Intent {
        val comp = ComponentName(context, AlarmDeviceAdminReceiver::class.java)
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, comp)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Prevents uninstalling Fo2 while alarms are active"
            )
        }
    }

    fun removeDeviceAdmin(context: Context): Boolean {
        return runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return@runCatching false
            val comp = ComponentName(context, AlarmDeviceAdminReceiver::class.java)
            if (dpm.isAdminActive(comp)) {
                dpm.removeActiveAdmin(comp)
            }
            true
        }.getOrDefault(false)
    }

    fun openDeviceAdminSettings(context: Context) {
        runCatching {
            val intent = Intent().apply {
                component = ComponentName(
                    "com.android.settings",
                    "com.android.settings.DeviceAdminSettings"
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            runCatching {
                val securityIntent = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(securityIntent)
            }.onFailure {
                openAppDetails(context)
            }
        }
    }

    fun requestDeviceAdmin(context: Context) {
        runCatching {
            val intent = buildDeviceAdminIntent(context)
            if (context is Activity) {
                context.startActivity(intent)
            } else {
                openDeviceAdminSettings(context)
            }
        }.onFailure {
            openDeviceAdminSettings(context)
        }
    }

    fun openAccessibilitySettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            openAppDetails(context)
        }
    }

    fun openNotificationSettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            openAppDetails(context)
        }
    }

    fun requestFullScreenIntentPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }.onFailure {
                openNotificationSettings(context)
            }
        }
    }

    fun openAppDetails(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}

/**
 * Multi-stage reactive refresh tick for permission states:
 * Refreshes immediately on ON_RESUME, plus delayed ticks at 250ms, 600ms, and 1200ms
 * to catch asynchronous AppOps / PowerManager commits when system permission dialogs close.
 */
@Composable
fun rememberPermissionRefreshTick(): Int {
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                tick++
                scope.launch {
                    delay(300)
                    tick++
                    delay(500)
                    tick++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return tick
}

@Composable
fun GlobalSettingsTab(
    repository: AlarmRepository,
    onTestShield: () -> Unit,
    onSettingsChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(repository.getGlobalSettings()) }
    var showSoundPicker by remember { mutableStateOf(false) }
    var currentTestSound by remember { mutableStateOf("siren") }

    // OTA Updater State
    var isCheckingUpdates by remember { mutableStateOf(false) }
    var updateDialogManifest by remember { mutableStateOf<UpdateManifest?>(null) }
    var updateInfoBanner by remember { mutableStateOf<String?>(null) }

    fun updateSettings(newSettings: AppGlobalSettings) {
        settings = newSettings
        repository.saveGlobalSettings(newSettings)
        onSettingsChanged()
    }

    val permissionRefreshTick = rememberPermissionRefreshTick()
    var manualRefreshTick by remember { mutableIntStateOf(0) }
    val effectiveTick = permissionRefreshTick + manualRefreshTick

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        manualRefreshTick++
        coroutineScope.launch {
            delay(300)
            manualRefreshTick++
        }
    }

    fun launchDeviceAdminActivation() {
        runCatching {
            deviceAdminLauncher.launch(PermissionStatusHelper.buildDeviceAdminIntent(context))
        }.onFailure {
            PermissionStatusHelper.openDeviceAdminSettings(context)
        }
    }

    val hasExactAlarm = remember(effectiveTick) {
        PermissionStatusHelper.hasExactAlarmPermission(context)
    }
    val isIgnoringBattery = remember(effectiveTick) {
        PermissionStatusHelper.isIgnoringBatteryOptimizations(context)
    }
    val canDrawOverlays = remember(effectiveTick) {
        PermissionStatusHelper.canDrawOverlays(context)
    }
    val isDeviceAdmin = remember(effectiveTick) {
        PermissionStatusHelper.isDeviceAdminActive(context)
    }
    val isAccessibilityEnabled = remember(effectiveTick) {
        PermissionStatusHelper.isAccessibilityServiceEnabled(context)
    }
    val hasNotifications = remember(effectiveTick) {
        PermissionStatusHelper.hasNotificationPermission(context)
    }
    val canFullScreenIntent = remember(effectiveTick) {
        PermissionStatusHelper.canUseFullScreenIntent(context)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        // Top Header (clean typographic, no decorative circle badge)
        Text(
            text = "Settings",
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextWhite,
            modifier = Modifier
                .statusBarsPadding()
                .padding(top = 8.dp, bottom = 16.dp)
        )

        // App Updates Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .glassCard(shape = RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "App updates",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextWhite
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Installed version v${BuildConfig.VERSION_NAME}",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }

                    val checkUpdateInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = {
                            if (!isCheckingUpdates) {
                                isCheckingUpdates = true
                                updateInfoBanner = null
                                coroutineScope.launch {
                                    val result = AppUpdateManager.checkUpdate()
                                    isCheckingUpdates = false
                                    when (result) {
                                        is UpdateState.UpdateAvailable -> {
                                            updateDialogManifest = result.manifest
                                        }
                                        is UpdateState.UpToDate -> {
                                            updateInfoBanner = "Up to date (v${BuildConfig.VERSION_NAME})"
                                        }
                                        is UpdateState.Error -> {
                                            updateInfoBanner = "Check failed: ${result.message}"
                                        }
                                        else -> {}
                                    }
                                }
                            }
                        },
                        enabled = !isCheckingUpdates,
                        interactionSource = checkUpdateInteraction,
                        colors = ButtonDefaults.buttonColors(containerColor = AlarmyBlue),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.bouncyPress(checkUpdateInteraction)
                    ) {
                        if (isCheckingUpdates) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = TextWhite
                            )
                        } else {
                            Text("Check", fontSize = 12.sp, color = TextWhite, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (updateInfoBanner != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = AlarmyBackground,
                        border = androidx.compose.foundation.BorderStroke(1.dp, AlarmyDivider),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (updateInfoBanner?.startsWith("Up to date") == true) Icons.Default.CheckCircle else Icons.Default.Info,
                                contentDescription = null,
                                tint = if (updateInfoBanner?.startsWith("Up to date") == true) EmeraldGreen else AmberWarning,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = updateInfoBanner ?: "",
                                fontSize = 12.sp,
                                color = TextWhite
                            )
                        }
                    }
                }
            }
        }

        // Alarm Sounds Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp)
                .glassCard(shape = RoundedCornerShape(16.dp))
                .clickable { showSoundPicker = true },
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Alarm sounds",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextWhite
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${SoundCatalog.builtInSounds.size} built-in sounds and custom audio",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                OutlinedButton(
                    onClick = { showSoundPicker = true },
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, AlarmyBlue.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AlarmyTeal),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text("Browse", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Anti-cheat Section
        Text(
            text = "Anti-cheat",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, AlarmyDivider),
            colors = CardDefaults.cardColors(containerColor = DarkSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Volume Lock Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Lock alarm volume",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextWhite
                        )
                        Text(
                            text = "Keeps alarm volume at 100% while ringing.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.isVolumeLockEnabled,
                        onCheckedChange = {
                            updateSettings(settings.copy(isVolumeLockEnabled = it))
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextWhite,
                            checkedTrackColor = PrimaryBlue,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = CardBackground
                        )
                    )
                }

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 12.dp))

                // Screen shield
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Screen shield",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextWhite
                        )
                        Text(
                            text = "Brings the alarm screen back if minimized.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.isPreventTurnOffEnabled,
                        onCheckedChange = {
                            updateSettings(settings.copy(isPreventTurnOffEnabled = it))
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextWhite,
                            checkedTrackColor = PrimaryBlue,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = CardBackground
                        )
                    )
                }

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 12.dp))

                // Prevent Uninstall (Device Admin)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Prevent uninstall",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextWhite
                        )
                        Text(
                            text = "Blocks deleting Fo2 via Device Admin.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                        if (!isDeviceAdmin) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Open system Device Admin list",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = VividCyan,
                                modifier = Modifier.clickable {
                                    PermissionStatusHelper.openDeviceAdminSettings(context)
                                }
                            )
                        }
                    }
                    Switch(
                        checked = isDeviceAdmin,
                        onCheckedChange = { enable ->
                            if (enable) {
                                launchDeviceAdminActivation()
                            } else {
                                PermissionStatusHelper.removeDeviceAdmin(context)
                                manualRefreshTick++
                                coroutineScope.launch {
                                    delay(300)
                                    manualRefreshTick++
                                }
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextWhite,
                            checkedTrackColor = PrimaryBlue,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = CardBackground
                        )
                    )
                }

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 12.dp))

                // Require Restricted Settings Gate
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Require Restricted Settings",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextWhite
                        )
                        Text(
                            text = "Blocks app access on Android 13+ until Alarm Shield is active.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.isRestrictedSettingsGateRequired(),
                        onCheckedChange = {
                            updateSettings(settings.copy(requireRestrictedSettingsGate = it))
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextWhite,
                            checkedTrackColor = PrimaryBlue,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = CardBackground
                        )
                    )
                }

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 12.dp))

                // Mute Audio During Mission Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Mute during mission",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextWhite
                        )
                        Text(
                            text = "Silences the alarm while you solve the mission.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.isMuteAudioDuringMissionEnabled,
                        onCheckedChange = {
                            updateSettings(settings.copy(isMuteAudioDuringMissionEnabled = it))
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextWhite,
                            checkedTrackColor = PrimaryBlue,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = CardBackground
                        )
                    )
                }

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 12.dp))

                // Max Quick Mutes
                Text(
                    text = "Quick mutes",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextWhite
                )
                Text(
                    text = "Allowed 10-second pauses per alarm.",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1 to "1×", 2 to "2×", 3 to "3×", 5 to "5×", -1 to "Unlimited").forEach { (mutes, label) ->
                        FilterChip(
                            selected = settings.maxQuickMutes == mutes,
                            onClick = {
                                updateSettings(settings.copy(maxQuickMutes = mutes))
                            },
                            label = { Text(label, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = PrimaryBlue,
                                selectedLabelColor = TextWhite,
                                containerColor = CardBackground,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 12.dp))

                // Idle timeout
                Text(
                    text = "Idle timeout",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextWhite
                )
                Text(
                    text = "Unmutes the alarm if no touch happens within this time.",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(10, 15, 20, 30, 60).forEach { sec ->
                        FilterChip(
                            selected = settings.missionTimeLimitSeconds == sec,
                            onClick = {
                                updateSettings(settings.copy(missionTimeLimitSeconds = sec))
                            },
                            label = { Text("${sec}s", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = PrimaryBlue,
                                selectedLabelColor = TextWhite,
                                containerColor = CardBackground,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Permissions Section
        Text(
            text = "Permissions",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, AlarmyDivider),
            colors = CardDefaults.cardColors(containerColor = DarkSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                PermissionCheckRow(
                    title = "Exact alarms",
                    subtitle = "Rings on the exact minute you set.",
                    isGranted = hasExactAlarm,
                    onGrantClick = { PermissionStatusHelper.requestExactAlarm(context) }
                )

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 8.dp))

                PermissionCheckRow(
                    title = "Notifications",
                    subtitle = "Required for alarm and Wake-Up Check alerts.",
                    isGranted = hasNotifications,
                    onGrantClick = { PermissionStatusHelper.openNotificationSettings(context) }
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 8.dp))

                    PermissionCheckRow(
                        title = "Full-screen alerts",
                        subtitle = "Shows alarms over the lock screen.",
                        isGranted = canFullScreenIntent,
                        onGrantClick = { PermissionStatusHelper.requestFullScreenIntentPermission(context) }
                    )
                }

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 8.dp))

                PermissionCheckRow(
                    title = "Unrestricted battery",
                    subtitle = "Stops the system from killing scheduled alarms.",
                    isGranted = isIgnoringBattery,
                    onGrantClick = { PermissionStatusHelper.requestIgnoreBatteryOptimizations(context) }
                )

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 8.dp))

                PermissionCheckRow(
                    title = "Display over other apps",
                    subtitle = "Opens missions directly over any screen.",
                    isGranted = canDrawOverlays,
                    onGrantClick = { PermissionStatusHelper.requestOverlayPermission(context) }
                )

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 8.dp))

                PermissionCheckRow(
                    title = "Alarm Shield (Accessibility)",
                    subtitle = "Blocks force-stop and uninstall while ringing.",
                    isGranted = isAccessibilityEnabled,
                    onGrantClick = { PermissionStatusHelper.openAccessibilitySettings(context) }
                )

                HorizontalDivider(color = AlarmyDivider, modifier = Modifier.padding(vertical = 8.dp))

                PermissionCheckRow(
                    title = "Device Admin (Prevent uninstall)",
                    subtitle = "Blocks deleting Fo2 while alarms are active.",
                    isGranted = isDeviceAdmin,
                    onGrantClick = { launchDeviceAdminActivation() }
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Restricted settings guide
        Text(
            text = "Restricted settings guide",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSurface),
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                if (isAccessibilityEnabled) EmeraldGreen.copy(alpha = 0.5f) else AlarmyDivider
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Android 13+ sideload unlock",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextWhite
                    )
                    if (isAccessibilityEnabled) {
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
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isAccessibilityEnabled) {
                        "Alarm Shield is active and protecting your alarms."
                    } else {
                        "If Android shows Restricted setting, complete steps 1 and 2."
                    },
                    fontSize = 12.sp,
                    color = if (isAccessibilityEnabled) EmeraldGreen else TextSecondary
                )

                if (!isAccessibilityEnabled) {
                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = { PermissionStatusHelper.openAppDetails(context) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = VividCyan)
                    ) {
                        Text("1. Open App Info (⋮ → Allow restricted settings)", fontSize = 12.sp)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = { PermissionStatusHelper.openAccessibilitySettings(context) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = VividCyan)
                    ) {
                        Text("2. Open Accessibility (Turn on Alarm Shield)", fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = onTestShield,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Test alarm shield", color = TextWhite, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }

    if (showSoundPicker) {
        SoundPickerSheet(
            currentSound = currentTestSound,
            onSoundSelected = { sound ->
                currentTestSound = sound
                showSoundPicker = false
            },
            onDismiss = { showSoundPicker = false }
        )
    }

    updateDialogManifest?.let { manifest ->
        GlassmorphicUpdateDialog(
            manifest = manifest,
            onDismiss = { updateDialogManifest = null }
        )
    }
}

@Composable
fun PermissionCheckRow(
    title: String,
    subtitle: String,
    isGranted: Boolean,
    onGrantClick: () -> Unit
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
                tint = if (isGranted) Color(0xFF00E676) else Color(0xFFFFB300),
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextWhite
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = TextMuted
                )
            }
        }

        if (!isGranted) {
            TextButton(
                onClick = onGrantClick,
                colors = ButtonDefaults.textButtonColors(contentColor = VividCyan)
            ) {
                Text("Allow", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
