package com.wispflow.app.ui.components

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.R
import com.wispflow.app.ai.CloudLlmProvider
import com.wispflow.app.ai.CloudSttProvider
import com.wispflow.app.audio.SherpaSpeechDenoiser
import com.wispflow.app.data.AppThemeId
import com.wispflow.app.ui.theme.LocalWispPalette
import com.wispflow.app.ui.theme.WispPalette

@Composable
fun MinimalSectionLabel(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val palette = LocalWispPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.3.sp,
            color = palette.textTertiary
        )
        trailing?.invoke()
    }
}

@Composable
fun MinimalCard(
    modifier: Modifier = Modifier,
    containerColor: Color = LocalWispPalette.current.surface,
    borderColor: Color = LocalWispPalette.current.border,
    contentPadding: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    val palette = LocalWispPalette.current
    HorizontalDivider(
        modifier = modifier.fillMaxWidth(),
        thickness = 1.dp,
        color = palette.border
    )
}

@Composable
fun MinimalExpandableRow(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalWispPalette.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary,
                modifier = Modifier.weight(1f)
            )
            if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    fontSize = 12.5.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(6.dp))
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = stringResource(if (expanded) R.string.cd_collapse else R.string.cd_expand),
                tint = palette.textTertiary,
                modifier = Modifier.size(18.dp)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                content = content
            )
        }
    }
}

@Composable
fun <T> MinimalSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalWispPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surfaceElevated)
            .border(1.dp, palette.border, RoundedCornerShape(12.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            val bg by animateColorAsState(
                targetValue = if (isSelected) palette.primary else Color.Transparent,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "segBg"
            )
            val fg by animateColorAsState(
                targetValue = if (isSelected) palette.onPrimary else palette.textSecondary,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "segFg"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(bg)
                    .clickable { onSelect(value) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun MinimalSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    val palette = LocalWispPalette.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = palette.onPrimary,
            checkedTrackColor = palette.primary,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = palette.textSecondary,
            uncheckedTrackColor = palette.surfaceElevated,
            uncheckedBorderColor = palette.border,
            disabledCheckedThumbColor = palette.textTertiary,
            disabledCheckedTrackColor = palette.surfaceElevated,
            disabledUncheckedThumbColor = palette.textTertiary,
            disabledUncheckedTrackColor = palette.surfaceElevated,
            disabledUncheckedBorderColor = palette.border
        )
    )
}

@Composable
fun MinimalSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    val palette = LocalWispPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Normal,
                color = if (enabled) palette.textPrimary else palette.textTertiary
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    color = palette.textTertiary
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        MinimalSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinimalSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    modifier: Modifier = Modifier
) {
    val palette = LocalWispPalette.current
    val sliderColors = SliderDefaults.colors(
        thumbColor = palette.primary,
        activeTrackColor = palette.primary,
        inactiveTrackColor = palette.surfaceActive,
        activeTickColor = palette.onPrimary,
        inactiveTickColor = palette.textTertiary
    )
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        steps = steps,
        modifier = modifier,
        colors = sliderColors,
        thumb = {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(palette.primary)
                    .border(2.dp, palette.surface, CircleShape)
            )
        },
        track = { sliderState ->
            SliderDefaults.Track(
                sliderState = sliderState,
                modifier = Modifier.height(3.dp),
                colors = sliderColors,
                drawStopIndicator = null,
                thumbTrackGapSize = 4.dp
            )
        }
    )
}

@Composable
fun MinimalPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    leadingIcon: ImageVector? = null
) {
    val palette = LocalWispPalette.current
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(22.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (destructive) palette.dangerMuted else palette.primary,
            contentColor = if (destructive) palette.danger else palette.onPrimary,
            disabledContainerColor = palette.surfaceElevated,
            disabledContentColor = palette.textTertiary
        ),
        border = if (destructive) BorderStroke(1.dp, palette.danger.copy(alpha = 0.35f)) else null,
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            disabledElevation = 0.dp
        ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MinimalSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textColor: Color = LocalWispPalette.current.textPrimary,
    leadingIcon: ImageVector? = null
) {
    val palette = LocalWispPalette.current
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(38.dp),
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(1.dp, palette.border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = palette.surfaceElevated,
            contentColor = textColor,
            disabledContainerColor = palette.surfaceElevated.copy(alpha = 0.5f),
            disabledContentColor = palette.textTertiary
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MinimalTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 5,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    val palette = LocalWispPalette.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = label?.let { { Text(it, fontSize = 12.sp) } },
        placeholder = { Text(placeholder, fontSize = 12.5.sp, color = palette.textTertiary) },
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        visualTransformation = visualTransformation,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = palette.borderStrong,
            unfocusedBorderColor = palette.border,
            focusedContainerColor = palette.surfaceElevated,
            unfocusedContainerColor = palette.surfaceElevated,
            cursorColor = palette.primary,
            focusedTextColor = palette.textPrimary,
            unfocusedTextColor = palette.textPrimary,
            focusedLabelColor = palette.textSecondary,
            unfocusedLabelColor = palette.textTertiary
        )
    )
}

@Composable
fun StatusDot(
    active: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = LocalWispPalette.current.success
) {
    val palette = LocalWispPalette.current
    val color by animateColorAsState(
        targetValue = if (active) activeColor else palette.textTertiary,
        label = "statusDot"
    )
    Box(
        modifier = modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
fun MinimalPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    unselectedColor: Color = LocalWispPalette.current.surface
) {
    val palette = LocalWispPalette.current
    val bg by animateColorAsState(
        targetValue = if (selected) palette.primary else unselectedColor,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pillBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) palette.onPrimary else palette.textSecondary,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pillFg"
    )
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        color = bg,
        border = if (selected) null else BorderStroke(1.dp, palette.border)
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
        )
    }
}

@Composable
fun MinimalBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = LocalWispPalette.current.surfaceElevated,
    contentColor: Color = LocalWispPalette.current.textSecondary,
    borderColor: Color = LocalWispPalette.current.border
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun InlineActionChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false
) {
    val palette = LocalWispPalette.current
    val bg by animateColorAsState(
        targetValue = if (active) palette.primary else palette.surfaceElevated,
        label = "chipBg"
    )
    val fg by animateColorAsState(
        targetValue = if (active) palette.onPrimary else palette.textSecondary,
        label = "chipFg"
    )
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = if (active) null else BorderStroke(1.dp, palette.border)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                color = fg,
                maxLines = 1
            )
        }
    }
}

/**
 * Live 9-band spectral visualizer driven by real FFT/Goertzel energy bands from [VoiceRecorder].
 */
@Composable
fun SpectrumVisualizer(
    bands: FloatArray,
    active: Boolean,
    modifier: Modifier = Modifier,
    barColor: Color = LocalWispPalette.current.accent,
    inactiveColor: Color = LocalWispPalette.current.borderStrong
) {
    val barCount = 9
    val animated = FloatArray(barCount) { idx ->
        val raw = if (active && idx < bands.size) bands[idx].coerceIn(0.08f, 1f) else 0.14f
        val state by animateFloatAsState(
            targetValue = raw,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "specBand$idx"
        )
        state
    }
    val drawColor = if (active) barColor else inactiveColor

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
    ) {
        val totalW = size.width
        val totalH = size.height
        val bw = (totalW / (barCount * 2.2f)).coerceIn(3.dp.toPx(), 7.dp.toPx())
        val totalBarsW = bw * barCount
        val gap = ((totalW - totalBarsW) / (barCount - 1)).coerceAtLeast(3.dp.toPx())
        val contentW = totalBarsW + gap * (barCount - 1)
        val startX = (totalW - contentW) / 2f
        val cy = totalH / 2f

        for (i in 0 until barCount) {
            val bh = (totalH * animated[i]).coerceAtLeast(bw)
            val left = startX + i * (bw + gap)
            drawRoundRect(
                color = drawColor,
                topLeft = Offset(left, cy - bh / 2f),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(bw / 2f, bw / 2f)
            )
        }
    }
}

/**
 * Minimal theme-matched floating pill preview glyph mirroring [FlowPalette.fromPalette].
 */
@Composable
fun ThemePillPreviewGlyph(
    palette: WispPalette,
    modifier: Modifier = Modifier
) {
    val monochrome = palette.id == AppThemeId.OBSIDIAN || palette.id == AppThemeId.PAPER
    val pillBg = if (palette.isDark) palette.surfaceElevated else palette.surface
    val pillBorder = if (monochrome) palette.borderStrong else palette.accent.copy(alpha = 0.5f)
    val barColor = if (monochrome) palette.primary else palette.accent
    val heights = listOf(10.dp, 17.dp, 24.dp, 14.dp, 19.dp)

    Surface(
        modifier = modifier.size(width = 70.dp, height = 52.dp),
        shape = RoundedCornerShape(26.dp),
        color = pillBg,
        border = BorderStroke(1.2.dp, pillBorder),
        shadowElevation = 0.dp
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            heights.forEach { h ->
                Box(
                    modifier = Modifier
                        .size(width = 3.2.dp, height = h)
                        .clip(RoundedCornerShape(2.dp))
                        .background(barColor)
                )
            }
        }
    }
}

@StringRes
fun localizedModeTagRes(modeTag: String): Int? = when (modeTag.trim().lowercase()) {
    "local" -> R.string.history_mode_local
    "live" -> R.string.history_mode_live
    "cloud" -> R.string.history_mode_cloud
    "offline fallback" -> R.string.history_mode_fallback
    else -> null
}

@StringRes
fun localizedPipelineStatusRes(rawStatus: String): Int? = when (rawStatus.trim()) {
    "Cleaning audio..." -> R.string.overlay_cleaning_audio
    "Transcribing..." -> R.string.status_transcribing
    "Polishing..." -> R.string.status_polishing
    "Cloud STT..." -> R.string.overlay_cloud_stt
    "Cloud polishing..." -> R.string.overlay_cloud_polishing
    "Loading model..." -> R.string.status_loading_model
    "Loading editor..." -> R.string.overlay_loading_editor
    "Finishing..." -> R.string.overlay_finishing
    else -> null
}

@StringRes
fun shortLanguageLabelRes(langCode: String): Int = when (langCode.trim().lowercase()) {
    "en" -> R.string.home_lang_short_en
    "de" -> R.string.home_lang_short_de
    "ru" -> R.string.home_lang_short_ru
    "pl" -> R.string.home_lang_short_pl
    else -> R.string.home_lang_short_auto
}

@StringRes
fun localizedAudioEngineLabelRes(rawLabel: String): Int? = when (rawLabel.trim()) {
    SherpaSpeechDenoiser.LABEL_OFF -> R.string.audio_engine_off
    "Classical DSP" -> R.string.audio_engine_dsp
    SherpaSpeechDenoiser.LABEL_GTCRN -> R.string.audio_engine_gtcrn
    SherpaSpeechDenoiser.LABEL_GTCRN_FALLBACK -> R.string.audio_engine_gtcrn_fallback
    SherpaSpeechDenoiser.LABEL_DPDFNET_2 -> R.string.audio_engine_dpdfnet2
    SherpaSpeechDenoiser.LABEL_DPDFNET_4 -> R.string.audio_engine_dpdfnet4
    SherpaSpeechDenoiser.LABEL_VOXLOCK -> R.string.audio_engine_voxlock
    "Passthrough" -> R.string.audio_engine_passthrough
    else -> null
}

@StringRes
fun localizedCloudSttProviderStageRes(provider: CloudSttProvider): Int = when (provider) {
    CloudSttProvider.GROQ_WHISPER -> R.string.cloud_stage_groq_stt
    CloudSttProvider.OPENAI_WHISPER -> R.string.cloud_stage_openai_stt
    CloudSttProvider.CUSTOM_WHISPER -> R.string.cloud_stage_custom_stt
    CloudSttProvider.USE_LOCAL_STT -> R.string.cloud_stage_local_stt
}

@StringRes
fun localizedCloudLlmProviderStageRes(provider: CloudLlmProvider): Int = when (provider) {
    CloudLlmProvider.GROQ_LLM -> R.string.cloud_stage_groq_llm
    CloudLlmProvider.OPENAI_LLM -> R.string.cloud_stage_openai_llm
    CloudLlmProvider.CUSTOM_OPENAI_COMPAT -> R.string.cloud_stage_custom_llm
    CloudLlmProvider.USE_LOCAL_LLM -> R.string.cloud_stage_local_llm
    CloudLlmProvider.OFF -> R.string.cloud_stage_off_llm
}

@StringRes
fun localizedVoiceErrorRes(rawError: String): Int? = when (rawError.trim()) {
    "No audio recorded" -> R.string.err_voice_no_audio
    "Voice sample too short (speak at least 2.5 s)" -> R.string.err_voice_too_short
    "Voice sample too long (keep under 10 s)" -> R.string.err_voice_too_long
    "Voice too quiet — speak clearly near the microphone" -> R.string.err_voice_too_quiet
    "Microphone permission required" -> R.string.err_mic_permission
    "No voiceprint enrolled" -> R.string.err_voice_none_enrolled
    "Failed to read voiceprint audio" -> R.string.err_voice_read_failed
    else -> null
}

@StringRes
fun localizedPipelineErrorRes(rawError: String): Int? = when (rawError.trim()) {
    "No speech detected" -> R.string.err_no_speech
    "No speech detected in background noise" -> R.string.err_no_speech_in_noise
    "Microphone permission required" -> R.string.err_mic_permission
    "Microphone unavailable",
    "Microphone audio error" -> R.string.err_mic_audio
    "System speech recognition is unavailable on this device" -> R.string.err_live_unavailable
    "Failed to create speech recognizer",
    "Speech recognizer failed to start" -> R.string.err_live_start_failed
    "Network error during Live speech recognition" -> R.string.err_live_network
    "Network calls are disabled in current mode" -> R.string.err_network_disabled
    "No local STT model for offline fallback" -> R.string.err_no_local_fallback_stt
    "Failed to load local speech model" -> R.string.err_stt_load_failed
    "Speech processing failed",
    "Processing error",
    "Invalid STT route for audio buffer" -> R.string.err_processing_failed
    "Cloud STT base URL is required" -> R.string.err_cloud_stt_url_required
    "Cloud STT model name is required" -> R.string.err_cloud_stt_model_required
    "Cloud LLM base URL is required" -> R.string.err_cloud_llm_url_required
    "Cloud LLM model name is required" -> R.string.err_cloud_llm_model_required
    else -> null
}

fun localizePipelineError(context: Context, rawError: String): String {
    val trimmed = rawError.trim()
    localizedPipelineErrorRes(trimmed)?.let { return context.getString(it) }

    val httpsPrefix = "HTTPS is required for "
    if (trimmed.startsWith(httpsPrefix)) {
        val provider = localizeRawProviderLabel(context, trimmed.removePrefix(httpsPrefix))
        return context.getString(R.string.cloud_https_required, provider)
    }

    val keyPrefix = "API key required for "
    if (trimmed.startsWith(keyPrefix)) {
        val provider = localizeRawProviderLabel(context, trimmed.removePrefix(keyPrefix))
        return context.getString(R.string.cloud_key_required, provider)
    }

    val liveCodeMatch = Regex("""^Live speech recognition unavailable \(code (.+)\)$""").matchEntire(trimmed)
    if (liveCodeMatch != null) {
        return context.getString(R.string.err_live_unavailable_code, liveCodeMatch.groupValues[1])
    }

    val noFallbackMatch = Regex("""^Cloud STT failed \((.+)\) and no local STT model is downloaded$""").matchEntire(trimmed)
    if (noFallbackMatch != null) {
        return context.getString(R.string.err_cloud_stt_no_fallback, noFallbackMatch.groupValues[1])
    }

    val sttFailedPrefix = "Cloud STT failed: "
    if (trimmed.startsWith(sttFailedPrefix)) {
        return context.getString(R.string.err_cloud_stt_failed, trimmed.removePrefix(sttFailedPrefix))
    }

    val llmFailedPrefix = "Cloud LLM failed: "
    if (trimmed.startsWith(llmFailedPrefix)) {
        return context.getString(R.string.err_cloud_llm_failed, trimmed.removePrefix(llmFailedPrefix))
    }

    return rawError
}

private fun localizeRawProviderLabel(context: Context, rawProvider: String): String {
    val clean = rawProvider.trim()
    CloudSttProvider.entries.firstOrNull { it.label == clean || it.shortLabel == clean }?.let {
        return context.getString(localizedCloudSttProviderStageRes(it))
    }
    CloudLlmProvider.entries.firstOrNull { it.label == clean || it.shortLabel == clean }?.let {
        return context.getString(localizedCloudLlmProviderStageRes(it))
    }
    return clean
}

@StringRes
fun localizedModelBadgeRes(modelId: String): Int? = when (modelId) {
    "canary-180m-flash-int8" -> R.string.model_canary_180m_badge
    "parakeet-tdt-0.6b-v3-int8" -> R.string.model_parakeet_06b_badge
    "whisper-small-q8_0" -> R.string.model_whisper_small_badge
    "whisper-large-v3-turbo-q5_0" -> R.string.model_whisper_large_turbo_badge
    "gigaam-v3-ru-int8" -> R.string.model_gigaam_ru_badge
    "qwen3.5-0.8b-q4_k_m" -> R.string.model_qwen35_08b_badge
    "qwen3.5-2b-q4_k_m" -> R.string.model_qwen35_2b_badge
    "qwen2.5-1.5b-instruct-q4_k_m" -> R.string.model_qwen25_15b_badge
    "qwen3-4b-q4_k_m" -> R.string.model_qwen3_4b_badge
    "dpdfnet-2" -> R.string.model_dpdfnet2_badge
    "dpdfnet-4" -> R.string.model_dpdfnet4_badge
    "voxlock-int8" -> R.string.model_voxlock_badge
    else -> null
}

@StringRes
fun localizedModelDescRes(modelId: String): Int? = when (modelId) {
    "canary-180m-flash-int8" -> R.string.model_canary_180m_desc
    "parakeet-tdt-0.6b-v3-int8" -> R.string.model_parakeet_06b_desc
    "whisper-small-q8_0" -> R.string.model_whisper_small_desc
    "whisper-large-v3-turbo-q5_0" -> R.string.model_whisper_large_turbo_desc
    "gigaam-v3-ru-int8" -> R.string.model_gigaam_ru_desc
    "qwen3.5-0.8b-q4_k_m" -> R.string.model_qwen35_08b_desc
    "qwen3.5-2b-q4_k_m" -> R.string.model_qwen35_2b_desc
    "qwen2.5-1.5b-instruct-q4_k_m" -> R.string.model_qwen25_15b_desc
    "qwen3-4b-q4_k_m" -> R.string.model_qwen3_4b_desc
    "dpdfnet-2" -> R.string.model_dpdfnet2_desc
    "dpdfnet-4" -> R.string.model_dpdfnet4_desc
    "voxlock-int8" -> R.string.model_voxlock_desc
    else -> null
}
