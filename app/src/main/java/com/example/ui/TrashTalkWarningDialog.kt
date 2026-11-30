package com.example.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Canonical collection of 25 trashtalk roast messages for calorie breaches.
 */
val TRASH_TALK_PRESET_MESSAGES = listOf(
    "Putangina, may off switch ka ba o diretso lang talaga hanggang maubos ang kusina?",
    "Hindi ka kumakain, gago—parang naglilinis ka ng entire inventory ng grocery.",
    "Kapag sinabi mong ‘last na ’to,’ alam na ng lahat na putanginang lokohan na naman.",
    "Bro, hindi ka na kumakain nang sakto—inaangkin mo na buong buffet na parang may utang sa’yo.",
    "Tangina, wala ka bang concept ng ‘tama na’? O kailangan talagang maubos muna ang mundo bago ka tumigil?",
    "Ikaw lang yata ang taong kayang gawing full mission objective ang simpleng ‘snack.’",
    "Putcha, bawat kain mo may sequel, prequel, at director’s cut.",
    "Hindi appetite ang tawag diyan, gago. Parang may personal kang vendetta laban sa laman ng ref.",
    "Kapag may pagkain, nawawala bigla ang common sense mo. Putangina, impressive.",
    "Hindi ka marunong mag-control ng sarili mo. Isang ‘tara, kain’ lang, wasak agad ang buong plano.",
    "Jesus fucking Christ, do you ever know when to stop, or does your brain just say ‘fuck it’ every time you see food?",
    "Parang insulto sa’yo ang salitang ‘sapat.’ Kailangan laging may bonus round, gago.",
    "Hindi ka naghahanap ng makakain—naghahanap ka ng susunod na excuse para kumain ulit.",
    "You have the remarkable ability to turn ‘just one more bite’ into a fucking sequel trilogy.",
    "You act like every meal is your final chance to ever see food again. Relax, dumbass. It’s dinner, not the fucking apocalypse.",
    "May oras ba na hindi mo iniisip ang pagkain, o naka-background process na ’yan buong araw?",
    "Your discipline disappears faster than the food on your plate. That shit has to be some kind of record.",
    "You could be completely satisfied and still think, ‘Fuck it, let’s add another plate.’ That level of zero restraint is honestly ridiculous.",
    "One day you’re going to realize the food was never the problem; the fucking inability to say ‘I’m done’ was.",
    "Putangina, hindi naman apocalypse. Hindi mo kailangang kainin lahat ng nakikita mo bago matapos ang araw.",
    "You don’t eat meals—you fucking annihilate them like they personally pissed you off.",
    "Damn, bro, you treat every snack like a goddamn emergency evacuation.",
    "You could turn a two-minute snack into a fucking all-night feeding operation.",
    "You don’t stop when you’re satisfied—you stop when the fucking food supply starts running out.",
    "At this point, eating less shouldn’t be a goal—it should be fucking basic training."
)

/**
 * Triggers an alerting 3-second vibration pattern.
 * Returns the Vibrator instance so it can be cancelled if dismissed early.
 */
fun triggerTrashTalkVibration(context: Context): Vibrator? {
    return try {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vibratorManager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

        if (vibrator != null && vibrator.hasVibrator()) {
            // Pattern totaling exactly 3000ms:
            // 0 delay, 450 buzz, 150 pause, 450 buzz, 150 pause, 450 buzz, 150 pause, 550 buzz, 150 pause, 500 buzz = 3000ms
            val timings = longArrayOf(0, 450, 150, 450, 150, 450, 150, 550, 150, 500)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amplitudes = intArrayOf(0, 255, 0, 255, 0, 255, 0, 255, 0, 255)
                val effect = VibrationEffect.createWaveform(timings, amplitudes, -1)
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(timings, -1)
            }
        }
        vibrator
    } catch (e: Exception) {
        null
    }
}

/**
 * An alerting pop-up dialog with mild flashing lights and a 3-second phone vibration
 * to roast excessive calorie consumption with a playful yet urgent warning vibe.
 */
@Composable
fun TrashTalkWarningDialog(
    message: String,
    surplusKcal: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    // Trigger phone vibration for 3 seconds upon showing; cancel if dismissed early
    DisposableEffect(Unit) {
        val vibrator = triggerTrashTalkVibration(context)
        onDispose {
            vibrator?.cancel()
        }
    }

    // Mild flashing lights animation setup
    val infiniteTransition = rememberInfiniteTransition(label = "WarningLightsTransition")

    // Strobe Phase A (Red Alert beacon, cycles every ~400ms)
    val strobeAlphaA by infiniteTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.38f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "StrobeAlphaA"
    )

    // Strobe Phase B (Amber Alert beacon, alternates out of phase)
    val strobeAlphaB by infiniteTransition.animateFloat(
        initialValue = 0.38f,
        targetValue = 0.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "StrobeAlphaB"
    )

    // Mild pulsing scale for the warning siren icon
    val iconPulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "IconPulseScale"
    )

    val insets = rememberWindowInsetsMetrics()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(
                    top = insets.statusBarTop + 8.dp,
                    bottom = insets.navBarBottom + 16.dp,
                    start = 16.dp,
                    end = 16.dp
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            // --- Mild Ambient Perimeter Flashing Lights (Top & Bottom Edge Beacons) ---
            // Top ambient emergency light flash (Crimson Red)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFFE53935).copy(alpha = strobeAlphaA),
                                Color(0xFFE53935).copy(alpha = strobeAlphaA * 0.4f),
                                Color.Transparent
                            )
                        )
                    )
            )

            // Bottom ambient emergency light flash (Amber Yellow)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0xFFFF8F00).copy(alpha = strobeAlphaB * 0.4f),
                                Color(0xFFFF8F00).copy(alpha = strobeAlphaB)
                            )
                        )
                    )
            )

            // Subtle Left & Right edge alert highlights
            Box(
                modifier = Modifier
                    .width(40.dp)
                    .fillMaxHeight()
                    .align(Alignment.CenterStart)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xFFE53935).copy(alpha = strobeAlphaA * 0.5f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .width(40.dp)
                    .fillMaxHeight()
                    .align(Alignment.CenterEnd)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0xFFFF8F00).copy(alpha = strobeAlphaB * 0.5f)
                            )
                        )
                    )
            )

            // --- The Alerting Dialog Card with Flashing Light Beacons ---
            Card(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { /* Intercept tap inside card */ }
                    )
                    .testTag("trash_talk_dialog"),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                border = BorderStroke(
                    width = 2.5.dp,
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color(0xFFE53935).copy(alpha = strobeAlphaA + 0.4f),
                            Color(0xFFFFB300).copy(alpha = strobeAlphaB + 0.4f),
                            Color(0xFFE53935).copy(alpha = strobeAlphaA + 0.4f)
                        )
                    )
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // --- Emergency Flashing Light Beacons Bar ---
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left Flashing Beacon (Red)
                        EmergencyBeaconLight(
                            color = Color(0xFFE53935),
                            alpha = strobeAlphaA,
                            label = "LEFT"
                        )

                        // Center Siren
                        Surface(
                            color = Color(0xFFB71C1C).copy(alpha = 0.15f),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, Color(0xFFE53935).copy(alpha = 0.4f))
                        ) {
                            Box(
                                modifier = Modifier.padding(8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = "Warning Alert",
                                    tint = Color(0xFFE53935),
                                    modifier = Modifier
                                        .size(20.dp)
                                        .scale(iconPulseScale)
                                )
                            }
                        }

                        // Right Flashing Beacon (Amber)
                        EmergencyBeaconLight(
                            color = Color(0xFFFF8F00),
                            alpha = strobeAlphaB,
                            label = "RIGHT"
                        )
                    }

                    // Main Alert Header
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "CALORIC BREACH: +$surplusKcal KCAL OVER",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    // Trash-Talk Roast Body
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyLarge,
                            lineHeight = 22.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(16.dp)
                        )
                    }

                    // Action Button
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("trash_talk_dismiss_btn"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Text(
                            text = "I'll do better...",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }
    }
}

/**
 * A mild flashing emergency beacon lamp with a glowing halo ring and center light bulb.
 */
@Composable
private fun EmergencyBeaconLight(
    color: Color,
    alpha: Float,
    label: String
) {
    Box(
        modifier = Modifier.size(36.dp),
        contentAlignment = Alignment.Center
    ) {
        // Outer glowing halo (mild flashing light)
        Box(
            modifier = Modifier
                .size((26 + (alpha * 24)).dp)
                .clip(CircleShape)
                .background(color.copy(alpha = alpha * 0.45f))
        )

        // Mid glow ring
        Box(
            modifier = Modifier
                .size((18 + (alpha * 12)).dp)
                .clip(CircleShape)
                .background(color.copy(alpha = alpha * 0.8f))
        )

        // Core lamp bulb
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}
