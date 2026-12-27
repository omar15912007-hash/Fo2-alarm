package com.fajralarm.app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Authentic Alarmy Dark Palette
val AlarmyBackground = Color(0xFF121318)
val AlarmyDeepBackground = Color(0xFF0B0C10)
val AlarmyCard = Color(0xFF1C1E26)
val AlarmyCardDisabled = Color(0xFF16181F)
val AlarmySurfaceElevated = Color(0xFF252834)
val AlarmyDivider = Color(0xFF2A2D3A)
val AlarmyRed = Color(0xFFFF3B4E)
val AlarmyRedDark = Color(0xFFE02B3D)
val AlarmyRedSoft = Color(0x2EFF3B4E)
val AlarmyTeal = Color(0xFF38BDF8)

// Typography Colors
val TextWhite = Color(0xFFFFFFFF)
val TextSecondary = Color(0xFFA0A6B8)
val TextMuted = Color(0xFF6B7184)
val TextSubtle = Color(0xFF4E5363)

// Status & Alert Colors
val DangerRed = Color(0xFFFF4757)
val EmeraldGreen = Color(0xFF2ED573)
val AmberWarning = Color(0xFFFFA502)

// Legacy aliases mapped to Alarmy palette for unified styling
val DeepObsidian = AlarmyBackground
val PitchBlack = AlarmyBackground
val GlassCardStart = AlarmyCard
val GlassCardEnd = AlarmyCard
val DarkSurface = AlarmyCard
val CardBackground = AlarmySurfaceElevated
val BorderStrokeColor = AlarmyDivider

val ElectricBlue = AlarmyRed
val PrimaryBlue = AlarmyRed
val CyanGlow = AlarmyRed
val VividCyan = AlarmyRed
val DeepBlue = AlarmyRedDark
val SoftBlue = TextSecondary

val GlassCardGradient = Brush.verticalGradient(
    colors = listOf(AlarmyCard, AlarmyCard)
)
val GlassBorderGradient = Brush.verticalGradient(
    colors = listOf(AlarmyDivider, AlarmyDivider)
)
val CyanGlowGradient = Brush.horizontalGradient(
    colors = listOf(AlarmyRed, AlarmyRedDark)
)
