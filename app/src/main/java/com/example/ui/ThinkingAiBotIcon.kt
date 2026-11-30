package com.example.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Animated thinking AI robot icon that actively moves (bobbing, swaying, tilting, breathing)
 * and blinks its expressive glowing eyes with organic double-blink timing and pulsating antenna.
 */
@Composable
fun ThinkingAiBotIcon(
    modifier: Modifier = Modifier,
    isMoving: Boolean = true,
    isBlinking: Boolean = true,
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    accentColor: Color = MaterialTheme.colorScheme.tertiary
) {
    val infiniteTransition = rememberInfiniteTransition(label = "ThinkingBotAnim")

    // Vertical floating / bobbing motion
    val floatY by if (isMoving) {
        infiniteTransition.animateFloat(
            initialValue = -3.5f,
            targetValue = 3.5f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 950, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "BotBobbing"
        )
    } else {
        rememberUpdatedState(0f)
    }

    // Horizontal swaying / hovering motion
    val floatX by if (isMoving) {
        infiniteTransition.animateFloat(
            initialValue = -2.0f,
            targetValue = 2.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1350, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "BotSway"
        )
    } else {
        rememberUpdatedState(0f)
    }

    // Playful thinking head tilt
    val tiltAngle by if (isMoving) {
        infiniteTransition.animateFloat(
            initialValue = -8f,
            targetValue = 8f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "BotTilt"
        )
    } else {
        rememberUpdatedState(0f)
    }

    // Subtle rhythmic breathing / pulsing scale
    val scalePulse by if (isMoving) {
        infiniteTransition.animateFloat(
            initialValue = 0.97f,
            targetValue = 1.03f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = LinearOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "BotScalePulse"
        )
    } else {
        rememberUpdatedState(1f)
    }

    // Springy antenna horizontal wiggle offset
    val antennaWiggle by if (isMoving) {
        infiniteTransition.animateFloat(
            initialValue = -1.5f,
            targetValue = 1.5f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "AntennaWiggle"
        )
    } else {
        rememberUpdatedState(0f)
    }

    // Antenna bulb pulsing glow and bright energy flash
    val antennaGlow by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "AntennaGlow"
    )

    // Eye scanning horizontal shift (looking around alive)
    val eyeShift by infiniteTransition.animateFloat(
        initialValue = -1.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "EyeShift"
    )

    // Realistic organic eye blink keyframes:
    // Stays open looking around, blinks shut quickly, reopens, does a cute micro-blink, then repeats
    val eyeOpenFraction by if (isBlinking) {
        infiniteTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = keyframes {
                    durationMillis = 2800
                    // Eyes open and looking around
                    1.0f at 0
                    1.0f at 1800
                    // Primary blink shut
                    0.05f at 1930 using FastOutLinearInEasing
                    0.05f at 2010
                    // Open back up
                    1.0f at 2130 using LinearOutSlowInEasing
                    // Brief pause open
                    1.0f at 2320
                    // Secondary playful micro-blink
                    0.05f at 2400 using FastOutLinearInEasing
                    0.05f at 2460
                    // Re-open
                    1.0f at 2560 using LinearOutSlowInEasing
                    1.0f at 2800
                },
                repeatMode = RepeatMode.Restart
            ),
            label = "BotEyeBlink"
        )
    } else {
        rememberUpdatedState(1f)
    }

    // Visor subtle scanning beam line shift
    val visorScanShift by infiniteTransition.animateFloat(
        initialValue = -0.4f,
        targetValue = 0.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "VisorScan"
    )

    Canvas(
        modifier = modifier
            .graphicsLayer(
                rotationZ = tiltAngle,
                translationX = floatX,
                translationY = floatY,
                scaleX = scalePulse,
                scaleY = scalePulse
            )
    ) {
        val w = size.width
        val h = size.height

        val cx = w / 2f
        val cy = h / 2f

        // Antenna stem line with subtle spring wiggle
        val antennaTipX = cx + (antennaWiggle * (w / 32f))
        drawLine(
            color = primaryColor.copy(alpha = 0.9f),
            start = Offset(cx, cy - h * 0.30f),
            end = Offset(antennaTipX, cy - h * 0.45f),
            strokeWidth = w * 0.08f,
            cap = StrokeCap.Round
        )

        // Antenna glowing tip/bulb (pulsing glow aura)
        drawCircle(
            color = accentColor.copy(alpha = 0.35f * antennaGlow),
            radius = w * 0.16f,
            center = Offset(antennaTipX, cy - h * 0.45f)
        )
        drawCircle(
            color = accentColor.copy(alpha = antennaGlow),
            radius = w * 0.11f,
            center = Offset(antennaTipX, cy - h * 0.45f)
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.95f * antennaGlow),
            radius = w * 0.05f,
            center = Offset(antennaTipX, cy - h * 0.45f)
        )

        // Ears / Side bolts
        val earWidth = w * 0.10f
        val earHeight = h * 0.16f
        drawRoundRect(
            color = primaryColor.copy(alpha = 0.75f),
            topLeft = Offset(cx - w * 0.44f, cy - earHeight / 2),
            size = Size(earWidth, earHeight),
            cornerRadius = CornerRadius(earWidth / 2, earWidth / 2)
        )
        drawRoundRect(
            color = primaryColor.copy(alpha = 0.75f),
            topLeft = Offset(cx + w * 0.34f, cy - earHeight / 2),
            size = Size(earWidth, earHeight),
            cornerRadius = CornerRadius(earWidth / 2, earWidth / 2)
        )

        // Bot Head (rounded rectangle)
        val headW = w * 0.72f
        val headH = h * 0.54f
        val headLeft = cx - headW / 2
        val headTop = cy - headH / 2
        drawRoundRect(
            color = primaryColor,
            topLeft = Offset(headLeft, headTop),
            size = Size(headW, headH),
            cornerRadius = CornerRadius(headW * 0.28f, headW * 0.28f)
        )

        // Face Screen / Visor (sleek dark screen)
        val visorW = headW * 0.78f
        val visorH = headH * 0.50f
        val visorLeft = cx - visorW / 2
        val visorTop = cy - visorH / 2 - headH * 0.04f
        drawRoundRect(
            color = Color(0xFF0F172A), // Dark visor screen
            topLeft = Offset(visorLeft, visorTop),
            size = Size(visorW, visorH),
            cornerRadius = CornerRadius(visorW * 0.25f, visorW * 0.25f)
        )

        // Subtle futuristic visor scan line
        val scanBeamX = cx + (visorScanShift * visorW)
        drawLine(
            color = accentColor.copy(alpha = 0.18f),
            start = Offset(scanBeamX, visorTop + 2f),
            end = Offset(scanBeamX, visorTop + visorH - 2f),
            strokeWidth = w * 0.06f,
            cap = StrokeCap.Round
        )

        // Eyes position and sizing
        val eyeRadius = visorH * 0.24f
        val eyeSpacing = visorW * 0.28f
        val eyesY = visorTop + visorH * 0.50f
        val eyeCenterLeft = cx - eyeSpacing + (eyeShift * (w / 32f))
        val eyeCenterRight = cx + eyeSpacing + (eyeShift * (w / 32f))

        if (eyeOpenFraction < 0.22f) {
            // --- BLINKING STATE: Cute closed eyelid slit lines ---
            val closedLineHalfW = eyeRadius * 0.95f
            drawLine(
                color = accentColor.copy(alpha = 0.95f),
                start = Offset(eyeCenterLeft - closedLineHalfW, eyesY),
                end = Offset(eyeCenterLeft + closedLineHalfW, eyesY),
                strokeWidth = w * 0.055f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = accentColor.copy(alpha = 0.95f),
                start = Offset(eyeCenterRight - closedLineHalfW, eyesY),
                end = Offset(eyeCenterRight + closedLineHalfW, eyesY),
                strokeWidth = w * 0.055f,
                cap = StrokeCap.Round
            )
        } else {
            // --- OPEN / SCANNING STATE: Glowing expressive eyes ---
            val currentEyeRadiusY = eyeRadius * eyeOpenFraction
            val currentPupilRadiusY = eyeRadius * 0.45f * eyeOpenFraction

            // Left Eye glow & core
            drawOval(
                color = accentColor.copy(alpha = 0.95f),
                topLeft = Offset(eyeCenterLeft - eyeRadius, eyesY - currentEyeRadiusY),
                size = Size(eyeRadius * 2f, currentEyeRadiusY * 2f)
            )
            drawOval(
                color = Color.White,
                topLeft = Offset(eyeCenterLeft - eyeRadius * 0.45f, eyesY - currentPupilRadiusY),
                size = Size(eyeRadius * 0.90f, currentPupilRadiusY * 2f)
            )

            // Right Eye glow & core
            drawOval(
                color = accentColor.copy(alpha = 0.95f),
                topLeft = Offset(eyeCenterRight - eyeRadius, eyesY - currentEyeRadiusY),
                size = Size(eyeRadius * 2f, currentEyeRadiusY * 2f)
            )
            drawOval(
                color = Color.White,
                topLeft = Offset(eyeCenterRight - eyeRadius * 0.45f, eyesY - currentPupilRadiusY),
                size = Size(eyeRadius * 0.90f, currentPupilRadiusY * 2f)
            )
        }

        // Cheerful subtle mouth / chin indicator
        drawLine(
            color = Color.White.copy(alpha = 0.65f),
            start = Offset(cx - visorW * 0.20f, headTop + headH * 0.82f),
            end = Offset(cx + visorW * 0.20f, headTop + headH * 0.82f),
            strokeWidth = w * 0.045f,
            cap = StrokeCap.Round
        )
    }
}
