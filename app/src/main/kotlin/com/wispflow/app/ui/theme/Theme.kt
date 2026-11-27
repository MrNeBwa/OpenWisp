package com.wispflow.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object WispColors {
    val Bg = Color(0xFF0A0A0C)
    val NavBar = Color(0xFF0D0D10)
    val Surface = Color(0xFF131317)
    val SurfaceElevated = Color(0xFF1B1B21)
    val SurfaceActive = Color(0xFF23232C)
    val Border = Color(0xFF1F1F27)
    val BorderStrong = Color(0xFF2E2E3A)

    val Primary = Color(0xFFF2F2EC)
    val OnPrimary = Color(0xFF101013)

    val Accent = Color(0xFFE4CCF7)
    val AccentMuted = Color(0x1AE4CCF7)
    val AccentBorder = Color(0x44E4CCF7)

    val TextPrimary = Color(0xFFF2F2F5)
    val TextSecondary = Color(0xFF8C8C98)
    val TextTertiary = Color(0xFF5A5A66)

    val Success = Color(0xFF4ADE80)
    val SuccessMuted = Color(0x1A4ADE80)
    val Danger = Color(0xFFE57373)
    val DangerMuted = Color(0x1CE57373)
}

private val WispDarkScheme = darkColorScheme(
    primary = WispColors.Primary,
    onPrimary = WispColors.OnPrimary,
    primaryContainer = WispColors.AccentMuted,
    onPrimaryContainer = WispColors.Accent,
    secondary = WispColors.Accent,
    onSecondary = WispColors.OnPrimary,
    background = WispColors.Bg,
    onBackground = WispColors.TextPrimary,
    surface = WispColors.Surface,
    onSurface = WispColors.TextPrimary,
    surfaceVariant = WispColors.SurfaceElevated,
    onSurfaceVariant = WispColors.TextSecondary,
    outline = WispColors.Border,
    outlineVariant = WispColors.Border,
    error = WispColors.Danger,
    onError = WispColors.OnPrimary
)

private val WispTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 23.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp,
        color = WispColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (-0.1).sp,
        color = WispColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        color = WispColors.TextPrimary
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        color = WispColors.TextSecondary
    )
)

@Composable
fun WispFlowTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WispDarkScheme,
        typography = WispTypography,
        content = content
    )
}
