package com.rvassistant.android.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.rvassistant.android.ui.theme.RvColors
import kotlin.math.sin

/**
 * 5-band spring-physics voice equalizer ported from fundotinc/joyride VoiceBars.kt
 * and driven by real Android SpeechRecognizer RMS audio level.
 */
@Composable
fun VoiceBarsVisualizer(
    mode: String, // "idle", "listening", "speaking", "thinking", "wake_standby"
    rmsLevel: Float,
    modifier: Modifier = Modifier
) {
    val barColor = when (mode) {
        "listening" -> RvColors.AccentIce
        "speaking" -> RvColors.AccentPrimary
        "thinking" -> RvColors.AccentPrimaryHover
        "wake_standby" -> RvColors.AccentPrimary.copy(alpha = 0.7f)
        else -> RvColors.BorderStrong
    }

    val weights = listOf(0.55f, 0.85f, 1.0f, 0.82f, 0.58f)

    Row(
        modifier = modifier.height(34.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        weights.forEachIndexed { index, weight ->
            val targetFraction = when (mode) {
                "listening" -> (0.2f + rmsLevel * weight).coerceIn(0.18f, 1.0f)
                "speaking" -> (0.35f + 0.55f * weight).coerceIn(0.25f, 0.95f)
                "thinking" -> (0.28f + 0.35f * kotlin.math.abs(sin(index * 1.1f))).coerceIn(0.2f, 0.7f)
                "wake_standby" -> 0.24f * weight + 0.14f
                else -> 0.16f
            }
            val barHeight by animateDpAsState(
                targetValue = (targetFraction * 32f).dp,
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
                label = "rv_bar_$index"
            )
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(barHeight)
                    .clip(RoundedCornerShape(3.dp))
                    .background(barColor)
            )
        }
    }
}
