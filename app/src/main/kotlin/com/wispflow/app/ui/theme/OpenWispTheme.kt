package com.wispflow.app.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.wispflow.app.data.AppThemeId

@Immutable
data class WispPalette(
    val id: AppThemeId,
    val isDark: Boolean,
    val bg: Color,
    val navBar: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceActive: Color,
    val border: Color,
    val borderStrong: Color,
    val primary: Color,
    val onPrimary: Color,
    val accent: Color,
    val accentMuted: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val dangerMuted: Color
)

object OpenWispPalettes {
    val Obsidian = WispPalette(
        id = AppThemeId.OBSIDIAN,
        isDark = true,
        bg = Color(0xFF0B0B0D),
        navBar = Color(0xFF0E0E12),
        surface = Color(0xFF141418),
        surfaceElevated = Color(0xFF1D1D23),
        surfaceActive = Color(0xFF26262E),
        border = Color(0xFF22222A),
        borderStrong = Color(0xFF343440),
        primary = Color(0xFFF5F5F0),
        onPrimary = Color(0xFF0B0B0D),
        accent = Color(0xFFD4D4DC),
        accentMuted = Color(0x1FD4D4DC),
        textPrimary = Color(0xFFF5F5F0),
        textSecondary = Color(0xFFA1A1AA),
        textTertiary = Color(0xFF71717A),
        success = Color(0xFF4ADE80),
        warning = Color(0xFFFBBF24),
        danger = Color(0xFFF87171),
        dangerMuted = Color(0x1FF87171)
    )

    val Paper = WispPalette(
        id = AppThemeId.PAPER,
        isDark = false,
        bg = Color(0xFFFAF9F6),
        navBar = Color(0xFFF4F2ED),
        surface = Color(0xFFFFFFFF),
        surfaceElevated = Color(0xFFF1EFEA),
        surfaceActive = Color(0xFFE7E4DC),
        border = Color(0xFFE4E1D9),
        borderStrong = Color(0xFFC9C4B8),
        primary = Color(0xFF161618),
        onPrimary = Color(0xFFFAF9F6),
        accent = Color(0xFF3F3F46),
        accentMuted = Color(0x183F3F46),
        textPrimary = Color(0xFF161618),
        textSecondary = Color(0xFF52525B),
        textTertiary = Color(0xFF71717A),
        success = Color(0xFF15803D),
        warning = Color(0xFFB45309),
        danger = Color(0xFFDC2626),
        dangerMuted = Color(0x1ADC2626)
    )

    val Cobalt = WispPalette(
        id = AppThemeId.COBALT,
        isDark = true,
        bg = Color(0xFF0A0E17),
        navBar = Color(0xFF0D1320),
        surface = Color(0xFF111827),
        surfaceElevated = Color(0xFF1B2436),
        surfaceActive = Color(0xFF243047),
        border = Color(0xFF1F2A3F),
        borderStrong = Color(0xFF334361),
        primary = Color(0xFFF1F5F9),
        onPrimary = Color(0xFF0A0E17),
        accent = Color(0xFF60A5FA),
        accentMuted = Color(0x1F60A5FA),
        textPrimary = Color(0xFFF1F5F9),
        textSecondary = Color(0xFF94A3B8),
        textTertiary = Color(0xFF64748B),
        success = Color(0xFF34D399),
        warning = Color(0xFFFBBF24),
        danger = Color(0xFFF87171),
        dangerMuted = Color(0x1FF87171)
    )

    val Sage = WispPalette(
        id = AppThemeId.SAGE,
        isDark = true,
        bg = Color(0xFF0C110F),
        navBar = Color(0xFF0F1512),
        surface = Color(0xFF131B18),
        surfaceElevated = Color(0xFF1C2722),
        surfaceActive = Color(0xFF25332D),
        border = Color(0xFF212E28),
        borderStrong = Color(0xFF34473E),
        primary = Color(0xFFECF3EE),
        onPrimary = Color(0xFF0C110F),
        accent = Color(0xFF6EE7B7),
        accentMuted = Color(0x1F6EE7B7),
        textPrimary = Color(0xFFECF3EE),
        textSecondary = Color(0xFF99ABA1),
        textTertiary = Color(0xFF6B7D73),
        success = Color(0xFF6EE7B7),
        warning = Color(0xFFFBBF24),
        danger = Color(0xFFF87171),
        dangerMuted = Color(0x1FF87171)
    )

    val Amber = WispPalette(
        id = AppThemeId.AMBER,
        isDark = true,
        bg = Color(0xFF0F0E0D),
        navBar = Color(0xFF131210),
        surface = Color(0xFF181715),
        surfaceElevated = Color(0xFF23211E),
        surfaceActive = Color(0xFF2E2B27),
        border = Color(0xFF292622),
        borderStrong = Color(0xFF3F3B34),
        primary = Color(0xFFF6F4EF),
        onPrimary = Color(0xFF0F0E0D),
        accent = Color(0xFFF97316),
        accentMuted = Color(0x22F97316),
        textPrimary = Color(0xFFF6F4EF),
        textSecondary = Color(0xFFA8A29E),
        textTertiary = Color(0xFF78716C),
        success = Color(0xFF4ADE80),
        warning = Color(0xFFFBBF24),
        danger = Color(0xFFEF4444),
        dangerMuted = Color(0x1FEF4444)
    )

    /**
     * Pure non-Compose theme lookup usable in both Android runtime and pure JVM unit tests.
     * For [AppThemeId.DYNAMIC], falls back cleanly to [Obsidian] or [Paper] based on [darkSystem].
     */
    fun forTheme(themeId: AppThemeId, darkSystem: Boolean = true): WispPalette = when (themeId) {
        AppThemeId.OBSIDIAN -> Obsidian
        AppThemeId.PAPER -> Paper
        AppThemeId.COBALT -> Cobalt
        AppThemeId.SAGE -> Sage
        AppThemeId.AMBER -> Amber
        AppThemeId.DYNAMIC -> (if (darkSystem) Obsidian else Paper).copy(id = AppThemeId.DYNAMIC)
    }

    /**
     * Resolves any [AppThemeId] using Android system resources, enabling Material You
     * dynamic wallpaper colors on Android 12+ (API 31+) with clean fallback on API 28–30.
     */
    fun resolve(themeId: AppThemeId, context: Context): WispPalette {
        val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val darkSystem = nightMask != Configuration.UI_MODE_NIGHT_NO
        if (themeId == AppThemeId.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val scheme = if (darkSystem) {
                dynamicDarkColorScheme(context)
            } else {
                dynamicLightColorScheme(context)
            }
            return fromDynamicColorScheme(scheme, isDark = darkSystem)
        }
        return forTheme(themeId, darkSystem = darkSystem)
    }

    fun fromDynamicColorScheme(scheme: ColorScheme, isDark: Boolean): WispPalette = WispPalette(
        id = AppThemeId.DYNAMIC,
        isDark = isDark,
        bg = scheme.background,
        navBar = scheme.surfaceContainerLow,
        surface = scheme.surfaceContainer,
        surfaceElevated = scheme.surfaceContainerHigh,
        surfaceActive = scheme.surfaceContainerHighest,
        border = scheme.outlineVariant.copy(alpha = 0.65f),
        borderStrong = scheme.outline,
        primary = scheme.primary,
        onPrimary = scheme.onPrimary,
        accent = scheme.primary,
        accentMuted = scheme.primary.copy(alpha = if (isDark) 0.16f else 0.12f),
        textPrimary = scheme.onSurface,
        textSecondary = scheme.onSurfaceVariant,
        textTertiary = scheme.onSurfaceVariant.copy(alpha = 0.72f),
        success = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D),
        warning = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309),
        danger = scheme.error,
        dangerMuted = scheme.errorContainer.copy(alpha = if (isDark) 0.35f else 0.65f)
    )
}

val LocalWispPalette = staticCompositionLocalOf { OpenWispPalettes.Obsidian }

private fun WispPalette.toMaterialColorScheme(): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = accentMuted,
        onPrimaryContainer = accent,
        secondary = accent,
        onSecondary = onPrimary,
        background = bg,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceElevated,
        onSurfaceVariant = textSecondary,
        outline = border,
        outlineVariant = borderStrong,
        error = danger,
        onError = onPrimary
    )
} else {
    lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = accentMuted,
        onPrimaryContainer = accent,
        secondary = accent,
        onSecondary = onPrimary,
        background = bg,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceElevated,
        onSurfaceVariant = textSecondary,
        outline = border,
        outlineVariant = borderStrong,
        error = danger,
        onError = onPrimary
    )
}

private fun openWispTypography(palette: WispPalette) = Typography(
    headlineSmall = TextStyle(
        fontSize = 23.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp,
        color = palette.textPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (-0.1).sp,
        color = palette.textPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        color = palette.textPrimary
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        color = palette.textSecondary
    )
)

@Composable
fun OpenWispTheme(
    themeId: AppThemeId = AppThemeId.OBSIDIAN,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val darkSystem = isSystemInDarkTheme()
    val configuration = LocalConfiguration.current
    val dynamicScheme = remember(themeId, darkSystem, configuration) {
        if (themeId == AppThemeId.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (darkSystem) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            null
        }
    }
    val palette = remember(themeId, darkSystem, dynamicScheme) {
        if (dynamicScheme != null) {
            OpenWispPalettes.fromDynamicColorScheme(dynamicScheme, isDark = darkSystem)
        } else {
            OpenWispPalettes.forTheme(themeId, darkSystem = darkSystem)
        }
    }
    val materialScheme = remember(palette, dynamicScheme) {
        dynamicScheme ?: palette.toMaterialColorScheme()
    }
    val typography = remember(palette) {
        openWispTypography(palette)
    }

    CompositionLocalProvider(LocalWispPalette provides palette) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = typography,
            content = content
        )
    }
}
