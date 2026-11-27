package com.wispflow.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.wispflow.app.data.AppThemeId

/**
 * Legacy color bridge preserved for screens until Task 7 migrates all UI components
 * to [LocalWispPalette] and [OpenWispTheme].
 */
object WispColors {
    private val obsidian = OpenWispPalettes.Obsidian

    val Bg: Color = obsidian.bg
    val NavBar: Color = obsidian.navBar
    val Surface: Color = obsidian.surface
    val SurfaceElevated: Color = obsidian.surfaceElevated
    val SurfaceActive: Color = obsidian.surfaceActive
    val Border: Color = obsidian.border
    val BorderStrong: Color = obsidian.borderStrong

    val Primary: Color = obsidian.primary
    val OnPrimary: Color = obsidian.onPrimary

    val Accent: Color = obsidian.accent
    val AccentMuted: Color = obsidian.accentMuted
    val AccentBorder: Color = obsidian.accent.copy(alpha = 0.27f)

    val TextPrimary: Color = obsidian.textPrimary
    val TextSecondary: Color = obsidian.textSecondary
    val TextTertiary: Color = obsidian.textTertiary

    val Success: Color = obsidian.success
    val SuccessMuted: Color = obsidian.success.copy(alpha = 0.12f)
    val Danger: Color = obsidian.danger
    val DangerMuted: Color = obsidian.dangerMuted
}

@Composable
fun WispFlowTheme(
    themeId: AppThemeId = AppThemeId.OBSIDIAN,
    content: @Composable () -> Unit
) {
    OpenWispTheme(themeId = themeId, content = content)
}
