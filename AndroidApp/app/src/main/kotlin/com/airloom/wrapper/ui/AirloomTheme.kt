package com.airloom.wrapper.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object AirloomColors {
    val Background = Color(0xFF0E1216)
    val Surface = Color(0xFF161C22)
    val SurfaceElevated = Color(0xFF1E262E)
    val Border = Color(0xFF2B3540)
    val TextPrimary = Color(0xFFF3F6F9)
    val TextSecondary = Color(0xFF94A3B8)
    val SignalOrange = Color(0xFFFF6B35)
    val SignalOrangeDim = Color(0xFF4A2418)
    val MeshCyan = Color(0xFF38BDF8)
    val MeshCyanDim = Color(0xFF143140)
    val ReadyGreen = Color(0xFF34D399)
    val WarningAmber = Color(0xFFFBBF24)
    val ErrorRed = Color(0xFFF87171)
}

private val AirloomDarkColorScheme = darkColorScheme(
    primary = AirloomColors.SignalOrange,
    onPrimary = Color(0xFF1A0B05),
    secondary = AirloomColors.MeshCyan,
    onSecondary = Color(0xFF061B26),
    background = AirloomColors.Background,
    onBackground = AirloomColors.TextPrimary,
    surface = AirloomColors.Surface,
    onSurface = AirloomColors.TextPrimary,
    surfaceVariant = AirloomColors.SurfaceElevated,
    onSurfaceVariant = AirloomColors.TextSecondary,
    outline = AirloomColors.Border,
    error = AirloomColors.ErrorRed,
    onError = Color(0xFF2A0A0A),
)

private val AirloomTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        letterSpacing = (-0.5).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        letterSpacing = 0.6.sp,
    ),
)

@Composable
fun AirloomTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AirloomDarkColorScheme,
        typography = AirloomTypography,
        content = content,
    )
}
