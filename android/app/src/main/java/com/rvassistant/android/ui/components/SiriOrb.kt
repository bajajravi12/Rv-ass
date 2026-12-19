package com.rvassistant.android.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.rvassistant.android.ui.theme.RvColors

/**
 * Siri-inspired glowing dark/light-blue animated wake-word & voice orb for Jetpack Compose.
 * Smoothly rotates overlapping light-blue sweep gradients and reacts to live microphone RMS level.
 */
@Composable
fun SiriOrb(
    mode: String, // "idle", "wake_standby", "listening", "speaking", "thinking"
    rmsLevel: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isActive = mode == "listening" || mode == "speaking"
    val isStandby = mode == "wake_standby"
    val isThinking = mode == "thinking"

    val infinite = rememberInfiniteTransition(label = "siri_orb_transition")
    val outerAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive || isThinking) 2200 else 6500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "siri_outer_angle"
    )
    val innerAngle by infinite.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 1800 else 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "siri_inner_angle"
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 950 else 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "siri_pulse"
    )

    val dynamicBoost = if (mode == "listening") (rmsLevel * 0.14f).coerceIn(0f, 0.14f) else 0f
    val ringAlpha = when {
        isActive -> 0.95f
        isStandby || isThinking -> 0.78f
        else -> 0.35f
    }

    Box(
        modifier = modifier.size(124.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2f
            val haloR = maxR * (0.86f * pulse + dynamicBoost).coerceAtMost(1f)

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF7DD3FC).copy(alpha = if (isActive) 0.45f else 0.24f),
                        Color(0xFF38BDF8).copy(alpha = if (isActive) 0.22f else 0.10f),
                        Color.Transparent
                    )
                ),
                radius = haloR
            )

            rotate(outerAngle) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color(0xFF38BDF8).copy(alpha = ringAlpha),
                            Color(0xFF1D4ED8).copy(alpha = ringAlpha * 0.3f),
                            Color(0xFFBAE6FD).copy(alpha = ringAlpha),
                            Color(0xFF0EA5E9).copy(alpha = ringAlpha * 0.2f),
                            Color(0xFF38BDF8).copy(alpha = ringAlpha)
                        )
                    ),
                    radius = maxR * 0.78f,
                    style = Stroke(width = if (isActive) 6.dp.toPx() else 3.5.dp.toPx())
                )
            }

            rotate(innerAngle) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFFBAE6FD).copy(alpha = ringAlpha * 0.85f),
                            Color.Transparent,
                            Color(0xFF38BDF8).copy(alpha = ringAlpha * 0.75f),
                            Color.Transparent
                        )
                    ),
                    radius = maxR * 0.69f,
                    style = Stroke(width = if (isActive) 4.dp.toPx() else 2.5.dp.toPx())
                )
            }
        }

        val coreBrush = if (isActive) {
            Brush.radialGradient(
                colors = listOf(Color(0xFFBAE6FD), Color(0xFF38BDF8), Color(0xFF0284C7), Color(0xFF0C2444))
            )
        } else {
            Brush.radialGradient(
                colors = listOf(Color(0xFF38BDF8), Color(0xFF0E3A66), Color(0xFF07162A))
            )
        }

        Box(
            modifier = Modifier
                .size(74.dp)
                .clip(CircleShape)
                .background(coreBrush)
                .border(1.5.dp, RvColors.AccentIce.copy(alpha = 0.55f), CircleShape)
                .clickable { onClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (mode == "listening") Icons.Default.MicOff else Icons.Default.Mic,
                contentDescription = if (mode == "listening") "Stop listening" else "Start voice command",
                tint = if (isActive) RvColors.AccentOnPrimary else RvColors.TextPrimary,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}
