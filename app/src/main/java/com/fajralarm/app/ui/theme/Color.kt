package com.fajralarm.app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Deep Black & Electric Blue Palette (Alarmy Layout)
val AlarmyBackground = Color(0xFF0A0C12)
val AlarmyDeepBackground = Color(0xFF06070B)
val AlarmyCard = Color(0xFF131722)
val AlarmyCardDisabled = Color(0xFF0E111A)
val AlarmySurfaceElevated = Color(0xFF1B2233)
val AlarmyDivider = Color(0xFF232C40)
val AlarmyBlue = Color(0xFF2979FF)
val AlarmyBlueDark = Color(0xFF1565C0)
val AlarmyBlueSoft = Color(0x2E2979FF)
val AlarmyTeal = Color(0xFF38BDF8)

// Accent aliases mapped to Electric Blue so all screens stay black & blue
val AlarmyRed = AlarmyBlue
val AlarmyRedDark = AlarmyBlueDark
val AlarmyRedSoft = AlarmyBlueSoft

// Typography Colors
val TextWhite = Color(0xFFFFFFFF)
val TextSecondary = Color(0xFFA0A6B8)
val TextMuted = Color(0xFF6B7184)
val TextSubtle = Color(0xFF4E5363)

// Status & Alert Colors (DangerRed reserved strictly for Delete & typo highlights)
val DangerRed = Color(0xFFFF4757)
val EmeraldGreen = Color(0xFF2ED573)
val AmberWarning = Color(0xFFFFA502)

// Legacy aliases mapped to Black & Electric Blue palette
val DeepObsidian = AlarmyBackground
val PitchBlack = AlarmyBackground
val GlassCardStart = AlarmyCard
val GlassCardEnd = AlarmyCard
val DarkSurface = AlarmyCard
val CardBackground = AlarmySurfaceElevated
val BorderStrokeColor = AlarmyDivider

val ElectricBlue = AlarmyBlue
val PrimaryBlue = AlarmyBlue
val CyanGlow = AlarmyTeal
val VividCyan = AlarmyTeal
val DeepBlue = AlarmyBlueDark
val SoftBlue = Color(0xFF82B1FF)

val GlassCardGradient = Brush.verticalGradient(
    colors = listOf(AlarmyCard, AlarmyCard)
)
val GlassBorderGradient = Brush.verticalGradient(
    colors = listOf(AlarmyDivider, AlarmyDivider)
)
val CyanGlowGradient = Brush.horizontalGradient(
    colors = listOf(AlarmyBlue, AlarmyTeal)
)
