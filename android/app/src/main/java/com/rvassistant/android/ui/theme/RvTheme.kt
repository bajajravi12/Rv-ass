package com.rvassistant.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Exact design tokens preserved from the RV Assistant web workbench (src/index.css).
 */
object RvColors {
    val Canvas = Color(0xFFF6F7F9)
    val Surface = Color(0xFFFFFFFF)
    val Subtle = Color(0xFFEEF1F5)
    val TextPrimary = Color(0xFF0E1117)
    val TextSecondary = Color(0xFF475467)
    val TextMuted = Color(0xFF667085)
    val BorderHairline = Color(0xFFE4E7EC)
    val AccentPrimary = Color(0xFF1D4ED8)
    val AccentPrimaryHover = Color(0xFF1E40AF)
    val AccentSoft = Color(0xFFEFF6FF)
    val DangerPrimary = Color(0xFFDC2626)
    val DangerSoft = Color(0xFFFEF2F2)
    val SuccessPrimary = Color(0xFF15803D)
    val SuccessSoft = Color(0xFFF0FDF4)
    val WarningPrimary = Color(0xFFB45309)
    val WarningSoft = Color(0xFFFFFBEB)
}

private val RvLightColorScheme = lightColorScheme(
    primary = RvColors.AccentPrimary,
    onPrimary = Color.White,
    primaryContainer = RvColors.AccentSoft,
    onPrimaryContainer = RvColors.AccentPrimary,
    secondary = RvColors.TextSecondary,
    onSecondary = Color.White,
    background = RvColors.Canvas,
    onBackground = RvColors.TextPrimary,
    surface = RvColors.Surface,
    onSurface = RvColors.TextPrimary,
    surfaceVariant = RvColors.Subtle,
    onSurfaceVariant = RvColors.TextSecondary,
    error = RvColors.DangerPrimary,
    onError = Color.White,
    errorContainer = RvColors.DangerSoft,
    onErrorContainer = RvColors.DangerPrimary,
    outline = RvColors.BorderHairline
)

private val RvTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        color = RvColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = RvColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = RvColors.TextPrimary
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = RvColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun RvAssistantTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RvLightColorScheme,
        typography = RvTypography,
        content = content
    )
}
