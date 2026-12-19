package com.rvassistant.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Simple & stylish dark midnight-navy and luminous light-blue theme tokens,
 * matched 1:1 with src/index.css.
 */
object RvColors {
    val Canvas = Color(0xFF07111F)
    val Surface = Color(0xFF0D1B2E)
    val Subtle = Color(0xFF13263F)
    val TextPrimary = Color(0xFFEAF4FF)
    val TextSecondary = Color(0xFFA2BCD8)
    val TextMuted = Color(0xFF7390B0)
    val BorderHairline = Color(0xFF1E3756)
    val BorderStrong = Color(0xFF2B4F78)
    val AccentPrimary = Color(0xFF38BDF8)
    val AccentPrimaryHover = Color(0xFF0EA5E9)
    val AccentIce = Color(0xFF7DD3FC)
    val AccentDeep = Color(0xFF1D4ED8)
    val AccentOnPrimary = Color(0xFF061322)
    val AccentSoft = Color(0xFF102B44)
    val DangerPrimary = Color(0xFFF87171)
    val DangerSoft = Color(0xFF311A20)
    val DangerBorder = Color(0xFF5C2832)
    val SuccessPrimary = Color(0xFF34D399)
    val SuccessSoft = Color(0xFF0F2D28)
    val WarningPrimary = Color(0xFFFBBF24)
    val WarningSoft = Color(0xFF302611)
    val WarningBorder = Color(0xFF594518)
}

private val RvDarkColorScheme = darkColorScheme(
    primary = RvColors.AccentPrimary,
    onPrimary = RvColors.AccentOnPrimary,
    primaryContainer = RvColors.AccentSoft,
    onPrimaryContainer = RvColors.AccentIce,
    secondary = RvColors.AccentIce,
    onSecondary = RvColors.AccentOnPrimary,
    background = RvColors.Canvas,
    onBackground = RvColors.TextPrimary,
    surface = RvColors.Surface,
    onSurface = RvColors.TextPrimary,
    surfaceVariant = RvColors.Subtle,
    onSurfaceVariant = RvColors.TextSecondary,
    error = RvColors.DangerPrimary,
    onError = RvColors.AccentOnPrimary,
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
        colorScheme = RvDarkColorScheme,
        typography = RvTypography,
        content = content
    )
}
