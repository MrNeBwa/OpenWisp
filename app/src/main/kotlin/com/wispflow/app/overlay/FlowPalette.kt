package com.wispflow.app.overlay

import android.graphics.Color
import com.wispflow.app.data.BubbleTheme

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
    }
}
