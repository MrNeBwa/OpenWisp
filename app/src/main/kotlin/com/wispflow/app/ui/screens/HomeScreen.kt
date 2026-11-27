package com.wispflow.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.R
import com.wispflow.app.ai.DictationMode
import com.wispflow.app.ai.PipelineState
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.data.NoiseShieldMode
import com.wispflow.app.data.ResolvedSttModel
import com.wispflow.app.data.VoiceBoostLevel
import com.wispflow.app.ui.AudioPreviewSource
import com.wispflow.app.ui.WispViewModel
import com.wispflow.app.ui.components.HairlineDivider
import com.wispflow.app.ui.components.InlineActionChip
import com.wispflow.app.ui.components.MinimalBadge
import com.wispflow.app.ui.components.MinimalCard
import com.wispflow.app.ui.components.MinimalExpandableRow
import com.wispflow.app.ui.components.MinimalPill
import com.wispflow.app.ui.components.MinimalPrimaryButton
import com.wispflow.app.ui.components.MinimalSecondaryButton
import com.wispflow.app.ui.components.MinimalSectionLabel
import com.wispflow.app.ui.components.MinimalSegmentedControl
import com.wispflow.app.ui.components.MinimalSlider
import com.wispflow.app.ui.components.MinimalSwitchRow
import com.wispflow.app.ui.components.MinimalTextField
import com.wispflow.app.ui.components.SpectrumVisualizer
import com.wispflow.app.ui.components.StatusDot
import com.wispflow.app.ui.components.ThemePillPreviewGlyph
import com.wispflow.app.ui.components.ThemePickerSheet
import com.wispflow.app.ui.components.localizePipelineError
import com.wispflow.app.ui.components.localizedAudioEngineLabelRes
import com.wispflow.app.ui.components.localizedModeTagRes
import com.wispflow.app.ui.components.localizedPipelineStatusRes
import com.wispflow.app.ui.components.shortLanguageLabelRes
import com.wispflow.app.ui.theme.LocalWispPalette
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    vm: WispViewModel,
    onRequestMicPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onNavigateToModels: () -> Unit,
    onNavigateToStyle: () -> Unit
) {
    val palette = LocalWispPalette.current
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val perms by vm.permissions.collectAsState()
    val overlayRunning by vm.isOverlayRunning.collectAsState()
    val pipeState by vm.pipelineState.collectAsState()
    val spectrumBands by vm.spectrumBands.collectAsState()
    val amp by vm.pipeline.amplitude.collectAsState()
    val lastAudioPair by vm.lastAudioPair.collectAsState()
    val activePreviewSource by vm.activePreviewSource.collectAsState()
    val sttLoaded by vm.sttLoadedName.collectAsState()
    val llmLoaded by vm.llmLoadedName.collectAsState()
    val refreshTick by vm.modelsRefreshTick.collectAsState()
    val voiceEnrollmentState by vm.voiceEnrollmentState.collectAsState()

    val sttResolved = remember(settings, refreshTick) { ModelCatalog.resolveSttModel(context, settings) }
    val llmFile = remember(settings, refreshTick) { ModelCatalog.resolveLlmFile(context, settings)?.first }
    val denoiserPlan = remember(
        settings.noiseShieldMode,
        settings.selectedDenoiserModelId,
        refreshTick,
        voiceEnrollmentState.isEnrolled
    ) {
        vm.resolveDenoiserPlan(settings)
    }

    var showThemeSheet by remember { mutableStateOf(false) }
    var showLangMenu by remember { mutableStateOf(false) }
    var pillExpanded by remember { mutableStateOf(false) }
    var audioExpanded by remember { mutableStateOf(false) }
    var testInput by remember { mutableStateOf("") }
    var showRawInResult by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Minimal Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    fontSize = 23.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.5).sp,
                    color = palette.textPrimary
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        StatusDot(active = overlayRunning)
                        Text(
                            text = stringResource(if (overlayRunning) R.string.status_active else R.string.status_off),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (overlayRunning) palette.textPrimary else palette.textTertiary
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showLangMenu = true },
                        shape = RoundedCornerShape(12.dp),
                        color = palette.surface,
                        border = BorderStroke(1.dp, palette.border)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = stringResource(R.string.dictation_language_label),
                                tint = palette.textSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(shortLanguageLabelRes(settings.language)),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showLangMenu,
                        onDismissRequest = { showLangMenu = false },
                        containerColor = palette.surfaceElevated
                    ) {
                        val langChoices = listOf(
                            "en" to R.string.lang_en,
                            "de" to R.string.lang_de,
                            "auto" to R.string.lang_auto,
                            "ru" to R.string.lang_ru,
                            "pl" to R.string.lang_pl
                        )
                        langChoices.forEach { (code, labelRes) ->
                            val selected = settings.language == code
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(labelRes),
                                        fontSize = 13.5.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) palette.primary else palette.textPrimary
                                    )
                                },
                                onClick = {
                                    vm.updateLanguage(code)
                                    showLangMenu = false
                                }
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { showThemeSheet = true },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = stringResource(R.string.cd_theme_picker),
                        tint = palette.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Open Minimal Hero
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ThemePillPreviewGlyph(palette = palette)

            val canLaunch = perms.hasMic && perms.hasOverlay
            MinimalPrimaryButton(
                text = when {
                    overlayRunning -> stringResource(R.string.btn_stop_overlay)
                    !perms.hasMic -> stringResource(R.string.btn_grant_mic)
                    !perms.hasOverlay -> stringResource(R.string.btn_grant_overlay)
                    else -> stringResource(R.string.btn_start_overlay)
                },
                destructive = overlayRunning,
                onClick = {
                    when {
                        !perms.hasMic -> onRequestMicPermission()
                        !perms.hasOverlay -> onRequestOverlayPermission()
                        else -> vm.toggleOverlay()
                    }
                },
                modifier = Modifier.fillMaxWidth(0.76f)
            )

            if (canLaunch && !perms.hasAccessibility) {
                Text(
                    text = stringResource(R.string.home_enable_auto_insert),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenAccessibilitySettings() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            // Writing Style Quick Pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                settings.profiles.forEach { profile ->
                    val shortLabel = profile.localizedShortNameRes()?.let { stringResource(it) } ?: profile.shortName
                    MinimalPill(
                        label = shortLabel,
                        selected = profile.id == settings.activeProfileId,
                        onClick = { vm.selectProfile(profile.id) }
                    )
                }
            }
        }

        // Engine Mode + Audio Shield Control Card
        MinimalCard(contentPadding = 14.dp) {
            MinimalSectionLabel(title = stringResource(R.string.section_dictation_mode))
            Spacer(Modifier.height(8.dp))
            MinimalSegmentedControl(
                options = listOf(
                    DictationMode.LOCAL_OFFLINE to stringResource(R.string.mode_local_label),
                    DictationMode.LIVE_SYSTEM to stringResource(R.string.mode_live_label),
                    DictationMode.CLOUD_BYOK to stringResource(R.string.mode_cloud_label)
                ),
                selected = settings.dictationMode,
                onSelect = vm::updateDictationMode
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = when (settings.dictationMode) {
                    DictationMode.LOCAL_OFFLINE -> stringResource(R.string.mode_local_desc)
                    DictationMode.LIVE_SYSTEM -> stringResource(R.string.mode_live_desc)
                    DictationMode.CLOUD_BYOK -> stringResource(R.string.mode_cloud_desc)
                },
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = palette.textTertiary,
                modifier = Modifier.padding(horizontal = 2.dp)
            )

            if (settings.dictationMode == DictationMode.LIVE_SYSTEM) {
                Spacer(Modifier.height(8.dp))
                MinimalSwitchRow(
                    title = stringResource(R.string.live_polish_title),
                    subtitle = stringResource(R.string.live_polish_sub),
                    checked = settings.livePolishWithLocalLlm,
                    onCheckedChange = vm::updateLivePolishWithLocalLlm
                )
            }

            if (settings.dictationMode != DictationMode.LIVE_SYSTEM) {
                Spacer(Modifier.height(12.dp))
                HairlineDivider()
                Spacer(Modifier.height(12.dp))

                MinimalSectionLabel(title = stringResource(R.string.noise_shield_label))
                Spacer(Modifier.height(8.dp))
                MinimalSegmentedControl(
                    options = listOf(
                        NoiseShieldMode.OFF to stringResource(R.string.noise_shield_off),
                        NoiseShieldMode.BALANCED_GTCRN to stringResource(R.string.noise_shield_balanced),
                        NoiseShieldMode.SUBWAY_DPDFNET to stringResource(R.string.noise_shield_subway),
                        NoiseShieldMode.CROWD_VOXLOCK to stringResource(R.string.noise_shield_crowd)
                    ),
                    selected = settings.noiseShieldMode,
                    onSelect = vm::updateNoiseShieldMode
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when (settings.noiseShieldMode) {
                        NoiseShieldMode.OFF -> stringResource(R.string.noise_shield_off_desc)
                        NoiseShieldMode.BALANCED_GTCRN -> stringResource(R.string.noise_shield_balanced_desc)
                        NoiseShieldMode.SUBWAY_DPDFNET -> stringResource(R.string.noise_shield_subway_desc)
                        NoiseShieldMode.CROWD_VOXLOCK -> stringResource(R.string.noise_shield_crowd_desc)
                    },
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = palette.textTertiary,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )

                if (denoiserPlan.isFallback) {
                    Spacer(Modifier.height(8.dp))
                    val needsVoiceprint = settings.noiseShieldMode == NoiseShieldMode.CROWD_VOXLOCK &&
                        !voiceEnrollmentState.isEnrolled
                    val hintRes = if (needsVoiceprint) {
                        R.string.home_shield_fallback_voiceprint
                    } else {
                        R.string.home_shield_fallback_model
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                if (needsVoiceprint) onNavigateToStyle() else onNavigateToModels()
                            },
                        shape = RoundedCornerShape(10.dp),
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.warning.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(hintRes),
                                fontSize = 11.5.sp,
                                color = palette.warning,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = palette.warning,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Inline Dictation & Audio Test Playground
        MinimalCard(contentPadding = 14.dp) {
            val isRecording = pipeState is PipelineState.Recording
            val isBusy = pipeState is PipelineState.Transcribing || pipeState is PipelineState.Polishing
            val micBg by animateColorAsState(
                targetValue = if (isRecording) palette.danger else palette.primary,
                label = "micBg"
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(micBg)
                        .clickable {
                            when {
                                !perms.hasMic -> onRequestMicPermission()
                                isRecording -> vm.pipeline.stopRecordingAndProcess()
                                !isBusy -> {
                                    vm.stopAudioPreview()
                                    vm.pipeline.startRecording(pushToTalk = false)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = stringResource(if (isRecording) R.string.cd_stop else R.string.cd_record),
                        tint = if (isRecording) Color.White else palette.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    val statusLabel = when (val st = pipeState) {
                        is PipelineState.Idle -> stringResource(R.string.home_playground_idle)
                        is PipelineState.Recording -> stringResource(R.string.status_recording)
                        is PipelineState.Transcribing -> localizedPipelineStatusRes(st.status)
                            ?.let { stringResource(it) } ?: st.status
                        is PipelineState.Polishing -> localizedPipelineStatusRes(st.status)
                            ?.let { stringResource(it) } ?: st.status
                        is PipelineState.SetupRequired -> stringResource(R.string.overlay_setup_needed)
                        is PipelineState.Result -> stringResource(
                            R.string.home_playground_done,
                            st.totalProcessingMs / 1000.0
                        )
                        is PipelineState.Error -> localizePipelineError(context, st.message)
                    }
                    Text(
                        text = statusLabel,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (pipeState is PipelineState.Error) palette.danger else palette.textPrimary
                    )
                    if (isBusy) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = palette.accent,
                            trackColor = palette.surfaceElevated
                        )
                    }
                }
            }

            // Live 9-band spectral waveform while recording
            val recState = pipeState as? PipelineState.Recording
            if (recState != null) {
                val liveBands = if (recState.isLiveSystem) {
                    remember(amp) {
                        FloatArray(9) { idx ->
                            val center = 4f
                            val env = 1f - (abs(idx - center) / 5.2f) * 0.55f
                            (0.14f + amp.coerceIn(0f, 1f) * 0.85f * env).coerceIn(0.10f, 1f)
                        }
                    }
                } else {
                    spectrumBands
                }
                Spacer(Modifier.height(10.dp))
                SpectrumVisualizer(
                    bands = liveBands,
                    active = true,
                    barColor = palette.accent,
                    inactiveColor = palette.borderStrong
                )
                if (recState.partialText.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = recState.partialText,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        color = palette.textSecondary
                    )
                }
            }

            when (val st = pipeState) {
                is PipelineState.Polishing -> {
                    if (st.streamingText.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = st.streamingText,
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        )
                    }
                }

                is PipelineState.SetupRequired -> {
                    val recSpec = remember(st.recommendedModelId) { ModelCatalog.findById(st.recommendedModelId) }
                    val recName = recSpec?.name?.substringBefore(" (") ?: st.recommendedModelId
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MinimalPrimaryButton(
                            text = stringResource(R.string.home_setup_download_btn, recName),
                            leadingIcon = Icons.Rounded.Download,
                            onClick = {
                                vm.downloadModelById(st.recommendedModelId)
                                onNavigateToModels()
                            },
                            modifier = Modifier.weight(1.3f)
                        )
                        MinimalSecondaryButton(
                            text = stringResource(R.string.home_setup_use_live_btn),
                            onClick = { vm.updateDictationMode(DictationMode.LIVE_SYSTEM) },
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                }

                is PipelineState.Result -> {
                    Spacer(Modifier.height(12.dp))
                    HairlineDivider()
                    Spacer(Modifier.height(10.dp))

                    // Telemetry & Audio Diagnostics Badges
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val modeLabel = localizedModeTagRes(st.modeTag)
                            ?.let { stringResource(it) } ?: st.modeTag
                        MinimalBadge(text = modeLabel)

                        if (st.backendSummary.isNotBlank() && st.backendSummary != st.modeTag) {
                            MinimalBadge(text = st.backendSummary)
                        }

                        st.audioDiagnostics?.let { diag ->
                            if (diag.activeEngineLabel.isNotBlank()) {
                                val engineText = localizedAudioEngineLabelRes(diag.activeEngineLabel)
                                    ?.let { stringResource(it) } ?: diag.activeEngineLabel
                                MinimalBadge(
                                    text = engineText,
                                    containerColor = palette.accentMuted,
                                    contentColor = palette.accent,
                                    borderColor = palette.accent.copy(alpha = 0.25f)
                                )
                            }
                            if (diag.estimatedSnrGainDb > 0.5f) {
                                MinimalBadge(
                                    text = stringResource(R.string.home_snr_badge, diag.estimatedSnrGainDb),
                                    containerColor = palette.surfaceElevated,
                                    contentColor = palette.success,
                                    borderColor = palette.success.copy(alpha = 0.3f)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = st.polishedText,
                        color = palette.textPrimary,
                        fontSize = 14.5.sp,
                        lineHeight = 21.sp
                    )

                    // Raw vs Clean A/B Audio Playback (only for voice-captured results)
                    if (lastAudioPair != null && st.audioDiagnostics != null) {
                        Spacer(Modifier.height(10.dp))
                        val playingRaw = activePreviewSource == AudioPreviewSource.RAW
                        val playingClean = activePreviewSource == AudioPreviewSource.CLEAN
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            InlineActionChip(
                                icon = if (playingRaw) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                label = stringResource(
                                    if (playingRaw) R.string.home_playing_stop else R.string.home_play_raw
                                ),
                                active = playingRaw,
                                onClick = { vm.playLastRawAudio() }
                            )
                            InlineActionChip(
                                icon = if (playingClean) Icons.Rounded.Stop else Icons.Rounded.GraphicEq,
                                label = stringResource(
                                    if (playingClean) R.string.home_playing_stop else R.string.home_play_clean
                                ),
                                active = playingClean,
                                onClick = { vm.playLastCleanAudio() }
                            )
                        }
                    }

                    // Raw vs Polished diff toggle
                    if (st.rawText.trim() != st.polishedText.trim()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(
                                if (showRawInResult) R.string.history_hide_raw else R.string.history_show_raw
                            ),
                            color = palette.textTertiary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showRawInResult = !showRawInResult }
                                .padding(vertical = 2.dp)
                        )
                        if (showRawInResult) {
                            Spacer(Modifier.height(4.dp))
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = palette.surfaceElevated,
                                border = BorderStroke(1.dp, palette.border)
                            ) {
                                Text(
                                    text = st.rawText,
                                    color = palette.textSecondary,
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InlineActionChip(
                            icon = Icons.Rounded.ContentCopy,
                            label = stringResource(R.string.action_copy),
                            onClick = { vm.copyText(st.polishedText) }
                        )
                        InlineActionChip(
                            icon = Icons.Rounded.BookmarkAdd,
                            label = stringResource(R.string.action_save_to_style),
                            onClick = { vm.addSampleToStyle(st.polishedText) }
                        )
                    }
                }

                else -> Unit
            }

            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MinimalTextField(
                    value = testInput,
                    onValueChange = { testInput = it },
                    placeholder = stringResource(R.string.home_manual_test_placeholder),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                if (testInput.isNotBlank()) {
                    MinimalSecondaryButton(
                        text = stringResource(R.string.home_manual_test_run),
                        onClick = { vm.pipeline.processManualText(testInput) },
                        textColor = palette.primary
                    )
                }
            }
        }

        // Collapsible Floating Pill & Audio Settings Card
        MinimalCard {
            val sizeLabel = String.format(Locale.US, "%.2g×", settings.bubbleScale)
            val opacityPct = "${(settings.bubbleOpacity * 100).toInt()}%"
            MinimalExpandableRow(
                title = stringResource(R.string.section_overlay),
                summary = "$sizeLabel · $opacityPct",
                expanded = pillExpanded,
                onToggle = { pillExpanded = !pillExpanded }
            ) {
                Text(
                    text = stringResource(R.string.overlay_scale_label),
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(6.dp))
                val sizeOptions = listOf(0.70f to "0.7×", 0.85f to "0.85×", 1.0f to "1.0×", 1.15f to "1.15×")
                val nearestSize = sizeOptions.minBy { abs(it.first - settings.bubbleScale) }.first
                MinimalSegmentedControl(
                    options = sizeOptions,
                    selected = nearestSize,
                    onSelect = vm::updateBubbleScale
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.overlay_opacity_label),
                        fontSize = 12.5.sp,
                        color = palette.textSecondary
                    )
                    Text(
                        text = opacityPct,
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textPrimary
                    )
                }
                MinimalSlider(
                    value = settings.bubbleOpacity,
                    onValueChange = vm::updateBubbleOpacity,
                    valueRange = 0.45f..1.0f
                )
                MinimalSwitchRow(
                    title = stringResource(R.string.overlay_auto_shrink),
                    subtitle = stringResource(R.string.overlay_auto_shrink_sub),
                    checked = settings.autoShrinkBubble,
                    onCheckedChange = vm::updateAutoShrinkBubble
                )
                MinimalSwitchRow(
                    title = stringResource(R.string.overlay_only_text_fields),
                    subtitle = stringResource(R.string.overlay_only_text_fields_sub),
                    checked = settings.showOnlyInTextFields,
                    enabled = perms.hasAccessibility,
                    onCheckedChange = vm::updateShowOnlyInTextFields
                )
                MinimalSwitchRow(
                    title = stringResource(R.string.overlay_auto_insert),
                    checked = settings.autoInsertResult,
                    onCheckedChange = vm::updateAutoInsert
                )
                MinimalSwitchRow(
                    title = stringResource(R.string.overlay_auto_copy),
                    checked = settings.autoCopyResult,
                    onCheckedChange = vm::updateAutoCopy
                )
            }

            HairlineDivider(Modifier.padding(horizontal = 16.dp))

            val boostLabel = stringResource(settings.voiceBoostLevel.labelRes)
            val audioSummary = if (settings.voiceBoostLevel == VoiceBoostLevel.OFF && !settings.noiseSuppression) {
                stringResource(R.string.home_audio_standard)
            } else {
                boostLabel
            }
            MinimalExpandableRow(
                title = stringResource(R.string.home_mic_section_title),
                summary = audioSummary,
                expanded = audioExpanded,
                onToggle = { audioExpanded = !audioExpanded }
            ) {
                MinimalSwitchRow(
                    title = stringResource(R.string.hw_noise_suppression_label),
                    subtitle = stringResource(R.string.home_mic_hw_sub),
                    checked = settings.noiseSuppression,
                    onCheckedChange = vm::updateNoiseSuppression
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.voice_boost_label),
                    fontSize = 12.5.sp,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(6.dp))
                MinimalSegmentedControl(
                    options = VoiceBoostLevel.entries.map { it to stringResource(it.labelRes) },
                    selected = settings.voiceBoostLevel,
                    onSelect = vm::updateVoiceBoostLevel
                )
            }

            HairlineDivider(Modifier.padding(horizontal = 16.dp))

            val sttName = when (val r = sttResolved) {
                is ResolvedSttModel.SherpaDir -> r.displayName.substringBefore(" (")
                is ResolvedSttModel.WhisperFile -> r.displayName.substringBefore(" (")
                null -> stringResource(R.string.home_stt_not_installed)
            }
            val llmShort = when {
                !settings.useLlmCleanup -> stringResource(R.string.home_llm_off)
                llmFile != null -> {
                    ModelCatalog.findById(settings.selectedLlmModelId)?.name?.substringBefore(" (")
                        ?: llmFile.nameWithoutExtension.take(14)
                }
                else -> stringResource(R.string.home_llm_none)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigateToModels() }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.models_title),
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$sttName · $llmShort",
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1.2f)
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = palette.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }

            if (sttResolved != null || llmFile != null) {
                HairlineDivider(Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val loadedNow = sttLoaded != null || llmLoaded != null
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusDot(active = loadedNow)
                        Text(
                            text = stringResource(if (loadedNow) R.string.home_ram_loaded else R.string.home_ram_idle),
                            fontSize = 12.sp,
                            color = if (loadedNow) palette.success else palette.textTertiary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(
                            text = stringResource(R.string.models_preload),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.accent,
                            modifier = Modifier.clickable { vm.preloadModels() }
                        )
                        if (loadedNow) {
                            Text(
                                text = stringResource(R.string.models_unload),
                                fontSize = 12.5.sp,
                                color = palette.textSecondary,
                                modifier = Modifier.clickable { vm.unloadModels() }
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
    }

    if (showThemeSheet) {
        ThemePickerSheet(
            selectedTheme = settings.appTheme,
            onSelectTheme = { vm.updateAppTheme(it) },
            onDismiss = { showThemeSheet = false }
        )
    }
}
