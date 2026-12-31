package com.fajralarm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fajralarm.app.data.AlarmHistoryRecord
import com.fajralarm.app.data.AlarmRepository
import com.fajralarm.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

private fun toDayKey(millis: Long): Int {
    val cal = Calendar.getInstance().apply { timeInMillis = millis }
    return cal.get(Calendar.YEAR) * 10_000 +
        (cal.get(Calendar.MONTH) + 1) * 100 +
        cal.get(Calendar.DAY_OF_MONTH)
}

fun computeActiveStreakDays(
    history: List<AlarmHistoryRecord>,
    nowMillis: Long = System.currentTimeMillis()
): Int {
    val successDays = history
        .asSequence()
        .filter { it.isSuccess && !it.wasSnoozed }
        .map { toDayKey(it.timestamp) }
        .toSet()

    if (successDays.isEmpty()) return 0

    val cursor = Calendar.getInstance().apply { timeInMillis = nowMillis }
    if (!successDays.contains(toDayKey(cursor.timeInMillis))) {
        cursor.add(Calendar.DAY_OF_YEAR, -1)
        if (!successDays.contains(toDayKey(cursor.timeInMillis))) {
            return 0
        }
    }

    var streak = 0
    while (successDays.contains(toDayKey(cursor.timeInMillis))) {
        streak++
        cursor.add(Calendar.DAY_OF_YEAR, -1)
    }
    return streak
}

@Composable
fun HistoryStatsTab(repository: AlarmRepository) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var history by remember { mutableStateOf(repository.getAllHistory()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                history = repository.getAllHistory()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val totalAlarms = history.size
    val successfulAlarms = history.count { it.isSuccess && !it.wasSnoozed }
    val successRate = if (totalAlarms > 0) ((successfulAlarms.toFloat() / totalAlarms.toFloat()) * 100).toInt() else 100

    val solvedRecords = history.filter { it.isSuccess }
    val avgSolveSeconds = if (solvedRecords.isNotEmpty()) {
        solvedRecords.map { it.timeToSolveSeconds }.average().toInt()
    } else 0

    val streakDays = remember(history) { computeActiveStreakDays(history) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // Top Header (clean typographic, U11/U3)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Morning",
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextWhite
            )

            if (history.isNotEmpty()) {
                TextButton(onClick = {
                    repository.clearHistory()
                    history = emptyList()
                }) {
                    Text("Clear", fontSize = 13.sp, color = TextSecondary)
                }
            }
        }

        // Stats Cards Row (U19/U3/U18: uniform 16dp radius, tnum, no filler captions)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                border = androidx.compose.foundation.BorderStroke(1.dp, AlarmyDivider)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Success", fontSize = 12.sp, color = TextSecondary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "$successRate%",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AlarmyBlue,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                    )
                }
            }

            Card(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                border = androidx.compose.foundation.BorderStroke(1.dp, AlarmyDivider)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Avg solve", fontSize = 12.sp, color = TextSecondary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${avgSolveSeconds}s",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextWhite,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                    )
                }
            }

            Card(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSurface),
                border = androidx.compose.foundation.BorderStroke(1.dp, AlarmyDivider)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Streak", fontSize = 12.sp, color = TextSecondary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.LocalFireDepartment,
                            contentDescription = null,
                            tint = AmberWarning,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${streakDays}d",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AmberWarning,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                        )
                    }
                }
            }
        }

        // Logs Header
        Text(
            text = "Alarm logs (${history.size})",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary,
            modifier = Modifier.padding(vertical = 8.dp)
        )

        if (history.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 60.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        tint = TextMuted.copy(alpha = 0.5f),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "No alarm logs yet",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextWhite
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Completed alarms appear here.",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                }
            }
        } else {
            val sdf = remember { SimpleDateFormat("MMM dd, hh:mm a", Locale.getDefault()) }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(history, key = { it.id }) { record ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = DarkSurface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(if (record.isSuccess) EmeraldGreen.copy(alpha = 0.2f) else AmberWarning.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (record.isSuccess) Icons.Default.Check else Icons.Default.Snooze,
                                        contentDescription = null,
                                        tint = if (record.isSuccess) EmeraldGreen else AmberWarning,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = record.alarmLabel,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TextWhite
                                    )
                                    Text(
                                        text = sdf.format(Date(record.timestamp)),
                                        fontSize = 11.sp,
                                        color = TextMuted
                                    )
                                }
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (record.isSuccess) PrimaryBlue else CardBackground
                                ) {
                                    Text(
                                        text = record.missionType.displayName,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TextWhite,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (record.wasSnoozed) "Snoozed" else "Solved in ${record.timeToSolveSeconds}s",
                                    fontSize = 11.sp,
                                    color = if (record.isSuccess) EmeraldGreen else AmberWarning
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
