package com.fajralarm.app.ui.theme

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Alarmy matte dark card modifier with crisp 1dp border.
 */
fun Modifier.alarmyCard(
    shape: Shape = RoundedCornerShape(16.dp),
    isActive: Boolean = true,
    borderColor: Color = AlarmyDivider,
    borderWidth: Dp = 1.dp
): Modifier = this
    .clip(shape)
    .background(if (isActive) AlarmyCard else AlarmyCardDisabled, shape)
    .border(borderWidth, borderColor, shape)

/**
 * Matte dark card modifier (legacy name mapped to Alarmy flat aesthetic).
 */
fun Modifier.glassCard(
    shape: Shape = RoundedCornerShape(16.dp),
    borderGradient: Brush = GlassBorderGradient,
    borderWidth: Dp = 1.dp
): Modifier = this
    .clip(shape)
    .background(AlarmyCard, shape)
    .border(borderWidth, borderGradient, shape)

/**
 * Matte dark dialog container modifier.
 */
fun Modifier.glassDialog(
    shape: Shape = RoundedCornerShape(20.dp),
    borderGradient: Brush = GlassBorderGradient
): Modifier = this
    .clip(shape)
    .background(AlarmyCard, shape)
    .border(1.dp, borderGradient, shape)

/**
 * Subtle tactile spring press feedback for Material3 Buttons / FABs.
 */
@Composable
fun Modifier.bouncyPress(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f
): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bouncyScale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Subtle tactile spring click modifier for cards and day chips.
 */
@Composable
fun Modifier.bouncyClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    onClick: () -> Unit
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    return this
        .bouncyPress(interactionSource = interactionSource, pressedScale = pressedScale)
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}

/**
 * Alarmy Crimson Red progress bar.
 */
@Composable
fun GlowingGradientProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    shape: Shape = RoundedCornerShape(height / 2),
    backgroundColor: Color = AlarmySurfaceElevated
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "glowingProgress"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(backgroundColor)
    ) {
        if (animatedProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedProgress)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(CyanGlowGradient)
            )
        }
    }
}

/**
 * Subtle pulsing Crimson Red aura behind ringing alarm icon.
 */
@Composable
fun PulsingNeonAura(
    modifier: Modifier = Modifier,
    baseSize: Dp = 160.dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulsingAura")

    val auraScale by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "auraScale"
    )

    val auraAlpha by infiniteTransition.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "auraAlpha"
    )

    Box(
        modifier = modifier
            .size(baseSize)
            .graphicsLayer {
                scaleX = auraScale
                scaleY = auraScale
                alpha = auraAlpha
            }
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        AlarmyBlue.copy(alpha = 0.55f),
                        AlarmyTeal.copy(alpha = 0.22f),
                        Color.Transparent
                    )
                ),
                shape = CircleShape
            )
    )
}

/**
 * Circular countdown ring for quick mute.
 */
@Composable
fun CircularCountdownMuteRing(
    progress: Float,
    secondsRemaining: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sweepAngle by animateFloatAsState(
        targetValue = (progress.coerceIn(0f, 1f)) * 360f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy),
        label = "muteRingSweep"
    )

    Box(
        modifier = modifier
            .size(48.dp)
            .bouncyClickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 3.dp.toPx()
            drawCircle(
                color = AlarmySurfaceElevated,
                style = Stroke(width = strokeWidth)
            )
            if (sweepAngle > 0f) {
                drawArc(
                    color = AlarmyBlue,
                    startAngle = -90f,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    style = Stroke(width = strokeWidth)
                )
            }
        }

        Text(
            text = "${secondsRemaining}s",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (secondsRemaining > 0) TextWhite else TextMuted,
            style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
        )
    }
}
