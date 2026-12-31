package com.fajralarm.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.VolumeUp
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.fajralarm.app.data.MissionType
import com.fajralarm.app.data.SoundCatalog
import com.fajralarm.app.ui.ringing.missions.*
import com.fajralarm.app.ui.theme.*

data class MissionPreviewItem(
    val type: MissionType,
    val title: String,
    val subtitle: String,
    val icon: ImageVector
)

@Composable
fun MissionsPreviewTab() {
    val context = LocalContext.current
    var testingMission by remember { mutableStateOf<MissionType?>(null) }
    var showSoundLibrary by remember { mutableStateOf(false) }
    var previewSoundName by remember { mutableStateOf("siren") }

    val activityPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    fun launchMissionPreview(type: MissionType) {
        if (type == MissionType.STEPS &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED
        ) {
            activityPermissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        testingMission = type
    }

    val missions = listOf(
        MissionPreviewItem(
            MissionType.MATH,
            "Math",
            "Solve arithmetic problems before dismissing.",
            Icons.Default.Calculate
        ),
        MissionPreviewItem(
            MissionType.SHAKE,
            "Shake",
            "Shake the phone to reach your target count.",
            Icons.Default.Vibration
        ),
        MissionPreviewItem(
            MissionType.MEMORY_MATRIX,
            "Memory",
            "Repeat highlighted tile patterns on a grid.",
            Icons.Default.Psychology
        ),
        MissionPreviewItem(
            MissionType.TYPING,
            "Typing",
            "Type your wake-up phrase accurately.",
            Icons.Default.Keyboard
        ),
        MissionPreviewItem(
            MissionType.STEPS,
            "Walk steps",
            "Walk with steady steps to dismiss.",
            Icons.AutoMirrored.Filled.DirectionsWalk
        ),
        MissionPreviewItem(
            MissionType.SQUAT,
            "Squat",
            "Complete full squats with cooldown check.",
            Icons.Default.FitnessCenter
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(16.dp)
    ) {
        // Header (clean typographic, U11/U3)
        Text(
            text = "Missions",
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextWhite,
            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
        )

        // Sound library card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp)
                .clickable { showSoundLibrary = true },
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSurface),
            border = androidx.compose.foundation.BorderStroke(1.dp, AlarmyDivider)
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
                    onClick = { showSoundLibrary = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AlarmyTeal),
                    border = androidx.compose.foundation.BorderStroke(1.dp, AlarmyBlue.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.width(72.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text("Open", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Text(
            text = "Preview",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 120.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(missions) { item ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { launchMissionPreview(item.type) },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, AlarmyDivider)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = null,
                                tint = VividCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextWhite
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.subtitle,
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Button(
                            onClick = { launchMissionPreview(item.type) },
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.width(72.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Text("Test", fontSize = 12.sp, color = TextWhite, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    // Interactive Mission Preview Modal
    testingMission?.let { mission ->
        Dialog(onDismissRequest = { testingMission = null }) {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = PitchBlack),
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.9f)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (mission) {
                        MissionType.MATH -> {
                            MathMissionView(
                                difficulty = 2,
                                totalQuestions = 2,
                                onSuccess = { testingMission = null }
                            )
                        }
                        MissionType.SHAKE -> {
                            ShakeMissionView(
                                targetShakes = 15,
                                sensitivityLevel = 2,
                                onSuccess = { testingMission = null }
                            )
                        }
                        MissionType.MEMORY_MATRIX -> {
                            MemoryMatrixMissionView(
                                gridDimension = 3,
                                totalRounds = 2,
                                onSuccess = { testingMission = null }
                            )
                        }
                        MissionType.TYPING -> {
                            TypingMissionView(
                                targetQuote = "I am awake, energized, and ready for today!",
                                onSuccess = { testingMission = null }
                            )
                        }
                        MissionType.STEPS -> {
                            WalkStepsMissionView(
                                targetCount = 10,
                                onSuccess = { testingMission = null }
                            )
                        }
                        MissionType.SQUAT -> {
                            SquatExerciseMissionView(
                                targetCount = 5,
                                onSuccess = { testingMission = null }
                            )
                        }
                        MissionType.NONE -> {
                            testingMission = null
                        }
                    }

                    // Functional "Exit Preview" / "Close" Button (Pinned Top-End)
                    Surface(
                        color = DarkSurface.copy(alpha = 0.9f),
                        shape = CircleShape,
                        border = androidx.compose.foundation.BorderStroke(1.dp, CardBackground),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(14.dp)
                            .size(36.dp)
                    ) {
                        IconButton(
                            onClick = { testingMission = null },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Exit Preview",
                                tint = TextWhite,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSoundLibrary) {
        SoundPickerSheet(
            currentSound = previewSoundName,
            onSoundSelected = { sound ->
                previewSoundName = sound
                showSoundLibrary = false
            },
            onDismiss = { showSoundLibrary = false }
        )
    }
}
