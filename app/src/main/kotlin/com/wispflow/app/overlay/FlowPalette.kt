package com.wispflow.app.overlay

import android.content.Context
import android.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.wispflow.app.data.AppThemeId
import com.wispflow.app.data.BubbleTheme
import com.wispflow.app.ui.theme.OpenWispPalettes
import com.wispflow.app.ui.theme.WispPalette

data class FlowPalette(
    val bubbleFill: Int,
    val bubbleStroke: Int,
    val bubbleIcon: Int,
    val cancelFill: Int,
    val cancelIcon: Int,
    val confirmFill: Int,
    val confirmIcon: Int,
    val cardFill: Int,
    val cardStroke: Int,
    val cardTextPrimary: Int,
    val cardTextSecondary: Int,
    val chipFill: Int,
    val chipSelectedFill: Int,
    val chipSelectedText: Int,
    val primaryBtnFill: Int,
    val primaryBtnText: Int,
    val accent: Int
) {
    companion object {
        val WisprLavender = FlowPalette(
            bubbleFill = Color.parseColor("#E4CCF7"),
            bubbleStroke = Color.parseColor("#D0B0EA"),
            bubbleIcon = Color.parseColor("#141418"),
            cancelFill = Color.parseColor("#E4CCF7"),
            cancelIcon = Color.parseColor("#141418"),
            confirmFill = Color.parseColor("#F3F3EC"),
            confirmIcon = Color.parseColor("#141418"),
            cardFill = Color.parseColor("#F5141418"),
            cardStroke = Color.parseColor("#44E4CCF7"),
            cardTextPrimary = Color.parseColor("#F3F3F5"),
            cardTextSecondary = Color.parseColor("#93939E"),
            chipFill = Color.parseColor("#212129"),
            chipSelectedFill = Color.parseColor("#F3F3EC"),
            chipSelectedText = Color.parseColor("#111114"),
            primaryBtnFill = Color.parseColor("#F3F3EC"),
            primaryBtnText = Color.parseColor("#111114"),
            accent = Color.parseColor("#E4CCF7")
        )

        val FlowbarDark = FlowPalette(
            bubbleFill = Color.parseColor("#F217171B"),
            bubbleStroke = Color.parseColor("#383846"),
            bubbleIcon = Color.parseColor("#F3F3EC"),
            cancelFill = Color.parseColor("#2A2A34"),
            cancelIcon = Color.parseColor("#F3F3F5"),
            confirmFill = Color.parseColor("#F3F3EC"),
            confirmIcon = Color.parseColor("#111114"),
            cardFill = Color.parseColor("#F5141418"),
            cardStroke = Color.parseColor("#383846"),
            cardTextPrimary = Color.parseColor("#F3F3F5"),
            cardTextSecondary = Color.parseColor("#93939E"),
            chipFill = Color.parseColor("#212129"),
            chipSelectedFill = Color.parseColor("#F3F3EC"),
            chipSelectedText = Color.parseColor("#111114"),
            primaryBtnFill = Color.parseColor("#F3F3EC"),
            primaryBtnText = Color.parseColor("#111114"),
            accent = Color.parseColor("#F3F3EC")
        )

        fun forTheme(theme: BubbleTheme): FlowPalette = when (theme) {
            BubbleTheme.WISPR_LAVENDER -> WisprLavender
            BubbleTheme.FLOWBAR_DARK -> FlowbarDark
        }

        fun fromTheme(themeId: AppThemeId, context: Context): FlowPalette {
            return fromPalette(OpenWispPalettes.resolve(themeId, context))
        }

        fun fromPalette(palette: WispPalette): FlowPalette {
            val monochrome = palette.id == AppThemeId.OBSIDIAN || palette.id == AppThemeId.PAPER
            val bubbleFillColor = if (palette.isDark) {
                palette.surfaceElevated.copy(alpha = 0.94f)
            } else {
                palette.surface.copy(alpha = 0.97f)
            }
            val bubbleStrokeColor = if (monochrome) {
                palette.borderStrong
            } else {
                palette.accent.copy(alpha = 0.45f)
            }
            val bubbleIconColor = if (monochrome) palette.primary else palette.accent

            return FlowPalette(
                bubbleFill = bubbleFillColor.toArgb(),
                bubbleStroke = bubbleStrokeColor.toArgb(),
                bubbleIcon = bubbleIconColor.toArgb(),
                cancelFill = palette.surfaceActive.toArgb(),
                cancelIcon = palette.textPrimary.toArgb(),
                confirmFill = palette.primary.toArgb(),
                confirmIcon = palette.onPrimary.toArgb(),
                cardFill = palette.surface.copy(alpha = 0.97f).toArgb(),
                cardStroke = palette.borderStrong.toArgb(),
                cardTextPrimary = palette.textPrimary.toArgb(),
                cardTextSecondary = palette.textSecondary.toArgb(),
                chipFill = palette.surfaceElevated.toArgb(),
                chipSelectedFill = palette.primary.toArgb(),
                chipSelectedText = palette.onPrimary.toArgb(),
                primaryBtnFill = palette.primary.toArgb(),
                primaryBtnText = palette.onPrimary.toArgb(),
                accent = palette.accent.toArgb()
            )
        }
    }
}
