package com.fajralarm.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkColorScheme = darkColorScheme(
    primary = AlarmyBlue,
    secondary = AlarmyTeal,
    tertiary = AlarmyTeal,
    background = AlarmyBackground,
    surface = AlarmyCard,
    surfaceVariant = AlarmySurfaceElevated,
    outline = AlarmyDivider,
    onPrimary = TextWhite,
    onSecondary = TextWhite,
    onBackground = TextWhite,
    onSurface = TextWhite,
    onSurfaceVariant = TextSecondary
)

@Composable
fun FajrAlarmTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        content = content
    )
}
