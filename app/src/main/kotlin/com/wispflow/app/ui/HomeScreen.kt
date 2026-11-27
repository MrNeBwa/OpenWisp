package com.wispflow.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.ai.PipelineState
import com.wispflow.app.data.BubbleTheme
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.data.ResolvedSttModel
import com.wispflow.app.data.VoiceBoostLevel
import com.wispflow.app.ui.theme.WispColors
import kotlin.math.abs

@Composable
fun HomeScreen(
    vm: WispViewModel,
    onRequestMicPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onNavigateToModels: () -> Unit
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    val perms by vm.permissions.collectAsState()
    val overlayRunning by vm.isOverlayRunning.collectAsState()
    val pipeState by vm.pipelineState.collectAsState()
    val amp by vm.pipeline.amplitude.collectAsState()
    val sttLoaded by vm.sttLoadedName.collectAsState()
    val llmLoaded by vm.llmLoadedName.collectAsState()
    val refreshTick by vm.modelsRefreshTick.collectAsState()

    val sttResolved = remember(settings, refreshTick) { ModelCatalog.resolveSttModel(context, settings) }
    val llmFile = remember(settings, refreshTick) { ModelCatalog.resolveLlmFile(context, settings)?.first }

    var buttonExpanded by remember { mutableStateOf(false) }
    var audioExpanded by remember { mutableStateOf(false) }
    var testInput by remember { mutableStateOf("") }
    var showRawInResult by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Minimal Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "WispFlow",
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
                color = WispColors.TextPrimary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusDot(active = overlayRunning)
                Text(
                    text = if (overlayRunning) "Активна" else "Выкл",
                    fontSize = 12.5.sp,
                    color = if (overlayRunning) WispColors.TextPrimary else WispColors.TextTertiary
                )
            }
        }

        // Open, Borderless Minimal Hero
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            BubblePreviewGlyph(theme = settings.bubbleTheme)

            val canLaunch = perms.hasMic && perms.hasOverlay
            WispPrimaryButton(
                text = when {
                    overlayRunning -> "Скрыть кнопку"
                    !perms.hasMic -> "Разрешить микрофон"
                    !perms.hasOverlay -> "Разрешить поверх окон"
                    else -> "Включить кнопку"
                },
                destructive = overlayRunning,
                onClick = {
                    when {
                        !perms.hasMic -> onRequestMicPermission()
                        !perms.hasOverlay -> onRequestOverlayPermission()
                        else -> vm.toggleOverlay()
                    }
                },
                modifier = Modifier.fillMaxWidth(0.72f)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                settings.profiles.forEach { profile ->
                    SelectablePill(
                        label = profile.shortName,
                        selected = profile.id == settings.activeProfileId,
                        onClick = { vm.selectProfile(profile.id) }
                    )
                }
            }

            if (canLaunch && !perms.hasAccessibility) {
                Text(
                    text = "Включить авто-вставку в чаты →",
                    fontSize = 12.5.sp,
                    color = WispColors.Accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenAccessibilitySettings() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Compact Dictation Check Strip
        WispGroup(contentPadding = 12.dp) {
            val isRecording = pipeState is PipelineState.Recording
            val isBusy = pipeState is PipelineState.Transcribing || pipeState is PipelineState.Polishing
            val micBg by animateColorAsState(
                targetValue = if (isRecording) WispColors.Danger else WispColors.Primary,
                label = "micBg"
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(micBg)
                        .clickable {
                            when {
                                !perms.hasMic -> onRequestMicPermission()
                                isRecording -> vm.pipeline.stopRecordingAndProcess()
                                !isBusy -> vm.pipeline.startRecording(pushToTalk = false)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = "Запись",
                        tint = if (isRecording) Color.White else WispColors.OnPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (val st = pipeState) {
                            is PipelineState.Idle -> "Проверить диктовку"
                            is PipelineState.Recording -> "Слушаю..."
                            is PipelineState.Transcribing -> st.status
                            is PipelineState.Polishing -> st.status
                            is PipelineState.SetupRequired -> st.reason
                            is PipelineState.Result -> {
                                val tot = String.format("%.2f с", st.totalProcessingMs / 1000.0)
                                "Готово · $tot"
                            }

                            is PipelineState.Error -> st.message
                        },
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (pipeState is PipelineState.Error) WispColors.Danger else WispColors.TextPrimary
                    )
                    if (isRecording) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { amp.coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = WispColors.Accent,
                            trackColor = WispColors.SurfaceElevated
                        )
                    } else if (isBusy) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = WispColors.Accent,
                            trackColor = WispColors.SurfaceElevated
                        )
                    }
                }
            }

            when (val st = pipeState) {
                is PipelineState.Polishing -> {
                    if (st.streamingText.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = st.streamingText,
                            color = WispColors.TextPrimary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        )
                    }
                }

                is PipelineState.SetupRequired -> {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Download ${st.recommendedModelId} in Models →",
                        color = WispColors.Accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onNavigateToModels() }
                            .padding(vertical = 2.dp)
                    )
                }

                is PipelineState.Result -> {
                    Spacer(Modifier.height(10.dp))
                    HairlineDivider()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = st.polishedText,
                        color = WispColors.TextPrimary,
                        fontSize = 14.5.sp,
                        lineHeight = 21.sp
                    )
                    if (st.rawText.trim() != st.polishedText.trim()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (showRawInResult) "Скрыть исходник" else "Исходник",
                            color = WispColors.TextTertiary,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable { showRawInResult = !showRawInResult }
                        )
                        if (showRawInResult) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = st.rawText,
                                color = WispColors.TextSecondary,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        InlineTextAction(
                            icon = Icons.Rounded.ContentCopy,
                            label = "Копировать",
                            onClick = { vm.copyText(st.polishedText) }
                        )
                        InlineTextAction(
                            icon = Icons.Rounded.BookmarkAdd,
                            label = "В образцы",
                            onClick = { vm.addSampleToStyle(st.polishedText) }
                        )
                    }
                }

                else -> Unit
            }

            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WispTextField(
                    value = testInput,
                    onValueChange = { testInput = it },
                    placeholder = "Тест текстом...",
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                if (testInput.isNotBlank()) {
                    WispSecondaryButton(
                        text = "Ок",
                        onClick = { vm.pipeline.processManualText(testInput) },
                        textColor = WispColors.Primary
                    )
                }
            }
        }

        // Grouped Minimal Settings Accordion
        WispGroup {
            // 1. Floating Button Appearance
            val sizeLabel = String.format("%.2g×", settings.bubbleScale)
            ExpandableRow(
                title = "Плавающая кнопка",
                summary = "${settings.bubbleTheme.label} · $sizeLabel",
                expanded = buttonExpanded,
                onToggle = { buttonExpanded = !buttonExpanded }
            ) {
                SegmentedControl(
                    options = BubbleTheme.entries.map { it to it.label },
                    selected = settings.bubbleTheme,
                    onSelect = vm::updateBubbleTheme
                )
                Spacer(Modifier.height(10.dp))
                val sizeOptions = listOf(0.70f to "0.7×", 0.85f to "0.85×", 1.0f to "1.0×", 1.15f to "1.15×")
                val nearestSize = sizeOptions.minBy { abs(it.first - settings.bubbleScale) }.first
                SegmentedControl(
                    options = sizeOptions,
                    selected = nearestSize,
                    onSelect = vm::updateBubbleScale
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Прозрачность", fontSize = 12.5.sp, color = WispColors.TextSecondary)
                    Text("${(settings.bubbleOpacity * 100).toInt()}%", fontSize = 12.5.sp, color = WispColors.TextPrimary)
                }
                WispSlider(
                    value = settings.bubbleOpacity,
                    onValueChange = vm::updateBubbleOpacity,
                    valueRange = 0.45f..1.0f
                )
                SettingSwitchRow(
                    title = "Сворачивать в точку через 5 с",
                    checked = settings.autoShrinkBubble,
                    onCheckedChange = vm::updateAutoShrinkBubble
                )
                SettingSwitchRow(
                    title = "Только в полях ввода",
                    checked = settings.showOnlyInTextFields,
                    enabled = perms.hasAccessibility,
                    onCheckedChange = vm::updateShowOnlyInTextFields
                )
            }

            HairlineDivider(Modifier.padding(horizontal = 16.dp))

            // 2. Microphone, Noise Suppression & Quiet-Voice Boost
            val audioSummary = buildString {
                if (settings.noiseSuppression) append("Шумодав")
                if (settings.voiceBoostLevel != VoiceBoostLevel.OFF) {
                    if (isNotEmpty()) append(" · ")
                    append(settings.voiceBoostLevel.label)
                }
                if (isEmpty()) append("Стандарт")
            }
            ExpandableRow(
                title = "Микрофон и звук",
                summary = audioSummary,
                expanded = audioExpanded,
                onToggle = { audioExpanded = !audioExpanded }
            ) {
                SettingSwitchRow(
                    title = "Шумоподавление",
                    subtitle = "Срезает фон, гул и шипение перед распознаванием",
                    checked = settings.noiseSuppression,
                    onCheckedChange = vm::updateNoiseSuppression
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Усиление тихого голоса",
                    fontSize = 12.5.sp,
                    color = WispColors.TextSecondary
                )
                Spacer(Modifier.height(6.dp))
                SegmentedControl(
                    options = VoiceBoostLevel.entries.map { it to it.label },
                    selected = settings.voiceBoostLevel,
                    onSelect = vm::updateVoiceBoostLevel
                )
            }

            HairlineDivider(Modifier.padding(horizontal = 16.dp))

            // 3. Models shortcut row
            val sttName = when (val r = sttResolved) {
                is ResolvedSttModel.SherpaDir -> r.displayName.substringBefore(" (").replace(" 0.6B v3", "")
                is ResolvedSttModel.WhisperFile -> r.displayName.substringBefore(" (")
                null -> "Системное"
            }
            val llmShort = when {
                !settings.useLlmCleanup -> "без LLM"
                llmFile != null -> {
                    val specName = ModelCatalog.findById(settings.selectedLlmModelId)?.name
                    specName?.substringBefore(" (") ?: llmFile.nameWithoutExtension.take(14)
                }

                else -> "нет"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigateToModels() }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Модели",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = WispColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$sttName · $llmShort",
                    fontSize = 12.5.sp,
                    color = WispColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = WispColors.TextTertiary,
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
                    Text(
                        text = if (loadedNow) "В памяти" else "Не загружены",
                        fontSize = 12.sp,
                        color = if (loadedNow) WispColors.Success else WispColors.TextTertiary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(
                            text = "Прогреть кэш",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = WispColors.Accent,
                            modifier = Modifier.clickable { vm.preloadModels() }
                        )
                        if (loadedNow) {
                            Text(
                                text = "Выгрузить",
                                fontSize = 12.5.sp,
                                color = WispColors.TextSecondary,
                                modifier = Modifier.clickable { vm.unloadModels() }
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun BubblePreviewGlyph(theme: BubbleTheme) {
    val isLight = theme == BubbleTheme.WISPR_LAVENDER
    val bg = if (isLight) WispColors.Accent else WispColors.SurfaceElevated
    val barColor = if (isLight) Color(0xFF141418) else WispColors.Primary
    val heights = listOf(10.dp, 17.dp, 24.dp, 14.dp, 19.dp)

    Box(
        modifier = Modifier
            .size(width = 66.dp, height = 52.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.5.dp),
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

@Composable
private fun InlineTextAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(vertical = 2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = WispColors.TextSecondary,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            fontSize = 12.sp,
            color = WispColors.TextSecondary
        )
    }
}
