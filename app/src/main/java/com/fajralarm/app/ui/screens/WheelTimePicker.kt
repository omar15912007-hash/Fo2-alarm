package com.fajralarm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fajralarm.app.receiver.AlarmScheduler
import com.fajralarm.app.ui.theme.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Clean wheel time picker with aligned AM/PM, HH, and MM columns inside one 60.dp selection frame.
 */
@Composable
fun WheelTimePicker(
    hour12: Int,
    minute: Int,
    isAm: Boolean,
    onHourChanged: (Int) -> Unit,
    onMinuteChanged: (Int) -> Unit,
    onAmPmChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnHourChanged by rememberUpdatedState(onHourChanged)
    val currentOnMinuteChanged by rememberUpdatedState(onMinuteChanged)
    val currentOnAmPmChanged by rememberUpdatedState(onAmPmChanged)

    val amPmList = remember { listOf("AM", "PM") }
    val hoursList = remember { (1..12).toList() }
    val minutesList = remember { (0..59).toList() }
    val itemHeight = 60.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(210.dp),
        contentAlignment = Alignment.Center
    ) {
        // Unified 60dp center selection frame matching all three wheel columns
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(itemHeight)
                .clip(RoundedCornerShape(14.dp))
                .background(AlarmySurfaceElevated)
                .border(1.dp, AlarmyBlue.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 1. Scrollable & Tappable 2-item AM / PM Wheel (active item centered inside the 60dp frame)
            FiniteWheel(
                items = amPmList,
                selectedIndex = if (isAm) 0 else 1,
                onSelectedIndexChanged = { newIndex ->
                    val newIsAm = newIndex == 0
                    if (newIsAm != isAm) {
                        currentOnAmPmChanged(newIsAm)
                    }
                },
                itemLabel = { it },
                modifier = Modifier.weight(0.9f),
                itemHeight = itemHeight
            )

            // 2. Hours Wheel (01..12)
            Infinite3DWheel(
                items = hoursList,
                selectedValue = hour12,
                onValueSelected = { newHour ->
                    if (newHour != hour12) {
                        currentOnHourChanged(newHour)
                    }
                },
                itemLabel = { String.format("%02d", it) },
                modifier = Modifier.weight(1.1f),
                itemHeight = itemHeight
            )

            Text(
                text = ":",
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold,
                color = TextWhite,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                modifier = Modifier.padding(bottom = 4.dp)
            )

            // 3. Minutes Wheel (00..59)
            Infinite3DWheel(
                items = minutesList,
                selectedValue = minute,
                onValueSelected = { newMinute ->
                    if (newMinute != minute) {
                        currentOnMinuteChanged(newMinute)
                    }
                },
                itemLabel = { String.format("%02d", it) },
                modifier = Modifier.weight(1.1f),
                itemHeight = itemHeight
            )
        }
    }
}

@Composable
private fun FiniteWheel(
    items: List<String>,
    selectedIndex: Int,
    onSelectedIndexChanged: (Int) -> Unit,
    itemLabel: (String) -> String,
    modifier: Modifier = Modifier,
    itemHeight: Dp = 60.dp
) {
    val currentOnSelected by rememberUpdatedState(onSelectedIndexChanged)
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex.coerceIn(0, items.lastIndex))
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(selectedIndex) {
        val target = selectedIndex.coerceIn(0, items.lastIndex)
        if (!listState.isScrollInProgress && findCenteredItemIndex(listState) != target) {
            listState.animateScrollToItem(target)
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { findCenteredItemIndex(listState) }
            .mapNotNull { it }
            .distinctUntilChanged()
            .drop(1)
            .collect { centerIndex ->
                if (centerIndex in items.indices) {
                    currentOnSelected(centerIndex)
                    runCatching {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            }
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(vertical = itemHeight),
        modifier = modifier.height(itemHeight * 3),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(items.size) { index ->
            val itemOffsetRatio by remember {
                derivedStateOf { calculateItemOffsetRatio(listState, index) }
            }
            val scale = (1f - (abs(itemOffsetRatio) * 0.18f)).coerceIn(0.82f, 1f)
            val alpha = (1f - (abs(itemOffsetRatio) * 0.65f)).coerceIn(0.35f, 1f)
            val isCenter = abs(itemOffsetRatio) < 0.45f

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                    }
                    .clickable {
                        coroutineScope.launch {
                            listState.animateScrollToItem(index)
                        }
                        currentOnSelected(index)
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = itemLabel(items[index]),
                    fontSize = if (isCenter) 22.sp else 17.sp,
                    fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Medium,
                    color = if (isCenter) AlarmyTeal else TextMuted,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun <T> Infinite3DWheel(
    items: List<T>,
    selectedValue: T,
    onValueSelected: (T) -> Unit,
    itemLabel: (T) -> String,
    modifier: Modifier = Modifier,
    itemHeight: Dp = 60.dp
) {
    val currentOnValueSelected by rememberUpdatedState(onValueSelected)
    val haptic = LocalHapticFeedback.current
    val repeatMultiplier = 10_000
    val totalItemCount = items.size * repeatMultiplier

    val selectedIndex = remember(selectedValue, items) {
        val idx = items.indexOf(selectedValue)
        if (idx >= 0) idx else 0
    }

    val initialListIndex = remember {
        val half = totalItemCount / 2
        half - (half % items.size) + selectedIndex
    }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialListIndex)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(listState) {
        snapshotFlow { findCenteredItemIndex(listState) }
            .mapNotNull { it }
            .distinctUntilChanged()
            .drop(1)
            .collect { centerIndex ->
                val realIndex = ((centerIndex % items.size) + items.size) % items.size
                currentOnValueSelected(items[realIndex])
                runCatching {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(vertical = itemHeight),
        modifier = modifier.height(itemHeight * 3),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(totalItemCount) { index ->
            val realIndex = index % items.size
            val itemValue = items[realIndex]

            val itemOffsetRatio by remember {
                derivedStateOf { calculateItemOffsetRatio(listState, index) }
            }

            val scale = (1f - (abs(itemOffsetRatio) * 0.22f)).coerceIn(0.75f, 1f)
            val alpha = (1f - (abs(itemOffsetRatio) * 0.62f)).coerceIn(0.28f, 1f)
            val isCenter = abs(itemOffsetRatio) < 0.45f

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                    }
                    .clickable {
                        coroutineScope.launch {
                            listState.animateScrollToItem(index)
                        }
                        currentOnValueSelected(itemValue)
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = itemLabel(itemValue),
                    fontSize = if (isCenter) 38.sp else 26.sp,
                    fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Medium,
                    color = if (isCenter) TextWhite else TextMuted,
                    textAlign = TextAlign.Center,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                )
            }
        }
    }
}

private fun findCenteredItemIndex(listState: LazyListState): Int? {
    val layoutInfo = listState.layoutInfo
    val visible = layoutInfo.visibleItemsInfo
    if (visible.isEmpty()) return null
    val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
    return visible.minByOrNull { info ->
        abs((info.offset + info.size / 2f) - viewportCenter)
    }?.index
}

private fun calculateItemOffsetRatio(listState: LazyListState, index: Int): Float {
    val layoutInfo = listState.layoutInfo
    val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return 1f
    val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
    val itemCenter = itemInfo.offset + (itemInfo.size / 2f)
    return (itemCenter - viewportCenter) / itemInfo.size.toFloat()
}

/**
 * Formats compact Alarmy-style countdown e.g. "Ring in 6 hr 42 min", "Ring in 15 min", or "Ring in less than 1 min".
 */
fun formatCompactRemainingTime(
    hour24: Int,
    minute: Int,
    daysOfWeek: List<Int>,
    nowMillis: Long = System.currentTimeMillis()
): String {
    val targetMillis = AlarmScheduler.computeNextTriggerMillis(hour24, minute, daysOfWeek, nowMillis)
    val diffMillis = (targetMillis - nowMillis).coerceAtLeast(0L)
    val totalMinutes = (diffMillis / 60_000L).toInt()
    val days = totalMinutes / (24 * 60)
    val hours = (totalMinutes % (24 * 60)) / 60
    val minutes = totalMinutes % 60

    return when {
        totalMinutes < 1 -> "Ring in less than 1 min"
        days > 0 && hours > 0 -> "Ring in ${days}d ${hours} hr ${minutes} min"
        days > 0 -> "Ring in ${days}d ${minutes} min"
        hours <= 0 -> "Ring in $minutes min"
        minutes == 0 -> "Ring in $hours hr"
        else -> "Ring in $hours hr $minutes min"
    }
}

/**
 * Backward-compatible alias delegating to [formatCompactRemainingTime].
 */
fun formatAlarmRemainingTime(hour24: Int, minute: Int, daysOfWeek: List<Int>): String {
    return formatCompactRemainingTime(hour24, minute, daysOfWeek)
}
