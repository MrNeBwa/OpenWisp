package com.wispflow.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.R
import com.wispflow.app.ai.PromptBuilder
import com.wispflow.app.data.CleanupStrength
import com.wispflow.app.data.EmojiMode
import com.wispflow.app.data.GermanFormality
import com.wispflow.app.ui.AudioPreviewSource
import com.wispflow.app.ui.WispViewModel
import com.wispflow.app.ui.components.HairlineDivider
import com.wispflow.app.ui.components.MinimalBadge
import com.wispflow.app.ui.components.MinimalCard
import com.wispflow.app.ui.components.MinimalExpandableRow
import com.wispflow.app.ui.components.MinimalPill
import com.wispflow.app.ui.components.MinimalPrimaryButton
import com.wispflow.app.ui.components.MinimalSecondaryButton
import com.wispflow.app.ui.components.MinimalSectionLabel
import com.wispflow.app.ui.components.MinimalSegmentedControl
import com.wispflow.app.ui.components.MinimalSwitchRow
import com.wispflow.app.ui.components.MinimalTextField
import com.wispflow.app.ui.components.SpectrumVisualizer
import com.wispflow.app.ui.components.localizedVoiceErrorRes
import com.wispflow.app.ui.theme.LocalWispPalette

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleScreen(
    vm: WispViewModel,
    onRequestMicPermission: () -> Unit
) {
    val palette = LocalWispPalette.current
    val settings by vm.settings.collectAsState()
    val perms by vm.permissions.collectAsState()
    val analysis by vm.lastAnalysis.collectAsState()
    val voiceState by vm.voiceEnrollmentState.collectAsState()
    val voiceElapsedMs by vm.voiceEnrollmentElapsedMs.collectAsState()
    val voiceSpectrum by vm.voiceEnrollmentSpectrum.collectAsState()
    val activePreviewSource by vm.activePreviewSource.collectAsState()
    val traits = settings.styleTraits

    var sampleDraft by remember { mutableStateOf("") }
    var dictDraft by remember { mutableStateOf("") }
    var notesDraft by remember(traits.personalNotes) { mutableStateOf(traits.personalNotes) }
    var sysInstDraft by remember(settings.customSystemInstructions) {
        mutableStateOf(settings.customSystemInstructions)
    }

    var instructionsExpanded by remember { mutableStateOf(true) }
    var samplesExpanded by remember { mutableStateOf(false) }
    var speechExpanded by remember { mutableStateOf(false) }
    var dictExpanded by remember { mutableStateOf(false) }
    var showPromptPreview by remember { mutableStateOf(false) }
    var showCreateProfileDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            vm.cancelVoiceEnrollmentIfRecording()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.style_title),
                fontSize = 23.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
                color = palette.textPrimary
            )
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showCreateProfileDialog = true },
                shape = RoundedCornerShape(12.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.style_add_mode),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textPrimary
                    )
                }
            }
        }

        // VoxLock Voiceprint Enrollment Card
        MinimalCard(contentPadding = 14.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.voiceprint_title),
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                val badgeText = when {
                    voiceState.isRecording -> stringResource(
                        R.string.voiceprint_duration_sec,
                        voiceElapsedMs / 1000.0
                    )
                    voiceState.isEnrolled -> stringResource(
                        R.string.voiceprint_enrolled_meta,
                        voiceState.durationMs / 1000.0
                    )
                    else -> stringResource(R.string.voiceprint_not_enrolled)
                }
                MinimalBadge(
                    text = badgeText,
                    containerColor = when {
                        voiceState.isRecording -> palette.dangerMuted
                        voiceState.isEnrolled -> palette.surfaceElevated
                        else -> palette.surfaceElevated
                    },
                    contentColor = when {
                        voiceState.isRecording -> palette.danger
                        voiceState.isEnrolled -> palette.success
                        else -> palette.textTertiary
                    },
                    borderColor = when {
                        voiceState.isRecording -> palette.danger.copy(alpha = 0.35f)
                        voiceState.isEnrolled -> palette.success.copy(alpha = 0.35f)
                        else -> palette.border
                    }
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = if (voiceState.isRecording) {
                    stringResource(R.string.voiceprint_recording)
                } else if (voiceState.isEnrolled) {
                    stringResource(R.string.voiceprint_enrolled)
                } else {
                    stringResource(R.string.voiceprint_sub)
                },
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = palette.textSecondary
            )

            if (voiceState.isRecording) {
                val targetSec = 4.0f
                val elapsedSec = (voiceElapsedMs / 1000f)
                val progress = (elapsedSec / targetSec).coerceIn(0f, 1f)
                Spacer(Modifier.height(10.dp))
                SpectrumVisualizer(
                    bands = voiceSpectrum,
                    active = true,
                    barColor = palette.danger,
                    inactiveColor = palette.borderStrong
                )
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = if (elapsedSec >= 2.5f) palette.success else palette.accent,
                    trackColor = palette.surfaceElevated
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.voiceprint_target_hint, elapsedSec),
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textTertiary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MinimalPrimaryButton(
                        text = stringResource(R.string.voiceprint_stop_save),
                        leadingIcon = Icons.Rounded.Stop,
                        destructive = true,
                        onClick = { vm.stopAndSaveVoiceEnrollment() },
                        modifier = Modifier.weight(1.3f)
                    )
                    MinimalSecondaryButton(
                        text = stringResource(R.string.action_cancel),
                        onClick = { vm.cancelVoiceEnrollment() },
                        modifier = Modifier.weight(0.8f)
                    )
                }
            } else if (voiceState.isEnrolled) {
                Spacer(Modifier.height(12.dp))
                val isPlayingVoice = activePreviewSource == AudioPreviewSource.VOICEPRINT
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MinimalSecondaryButton(
                        text = stringResource(if (isPlayingVoice) R.string.voiceprint_stop_play else R.string.voiceprint_play),
                        leadingIcon = if (isPlayingVoice) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        textColor = if (isPlayingVoice) palette.accent else palette.textPrimary,
                        onClick = { vm.togglePlayVoiceprint() },
                        modifier = Modifier.weight(1f)
                    )
                    MinimalSecondaryButton(
                        text = stringResource(R.string.voiceprint_rerecord),
                        leadingIcon = Icons.Rounded.Refresh,
                        onClick = {
                            if (!perms.hasMic) onRequestMicPermission() else vm.startVoiceEnrollment()
                        },
                        modifier = Modifier.weight(1.1f)
                    )
                    MinimalSecondaryButton(
                        text = stringResource(R.string.voiceprint_clear),
                        textColor = palette.danger,
                        onClick = { vm.clearVoiceEnrollment() },
                        modifier = Modifier.weight(0.85f)
                    )
                }
            } else {
                Spacer(Modifier.height(12.dp))
                MinimalPrimaryButton(
                    text = stringResource(R.string.voiceprint_record),
                    leadingIcon = Icons.Rounded.Mic,
                    onClick = {
                        if (!perms.hasMic) onRequestMicPermission() else vm.startVoiceEnrollment()
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            voiceState.error?.let { err ->
                val localizedErr = localizedVoiceErrorRes(err)?.let { stringResource(it) } ?: err
                Spacer(Modifier.height(8.dp))
                Text(
                    text = localizedErr,
                    fontSize = 12.sp,
                    color = palette.danger
                )
            }
        }

        // Writing Modes List
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MinimalSectionLabel(title = stringResource(R.string.style_modes_section))
            MinimalCard {
                settings.profiles.forEachIndexed { idx, profile ->
                    val active = profile.id == settings.activeProfileId
                    val displayName = profile.localizedNameRes()?.let { stringResource(it) } ?: profile.name
                    val displayDesc = profile.localizedDescriptionRes()?.let { stringResource(it) } ?: profile.description
                    if (idx > 0) HairlineDivider(Modifier.padding(horizontal = 16.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.selectProfile(profile.id) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayName,
                                fontSize = 14.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = palette.textPrimary
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = displayDesc,
                                fontSize = 12.sp,
                                color = palette.textTertiary
                            )
                        }
                        if (!profile.isBuiltIn) {
                            IconButton(
                                onClick = { vm.deleteProfile(profile.id) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.cd_delete),
                                    tint = palette.textTertiary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                        if (active) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = stringResource(R.string.cd_active),
                                tint = palette.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // German Formality Card (Auto / du / Sie)
        MinimalCard(contentPadding = 14.dp) {
            Text(
                text = stringResource(R.string.german_formality_label),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.german_formality_sub),
                fontSize = 12.sp,
                color = palette.textTertiary
            )
            Spacer(Modifier.height(10.dp))
            MinimalSegmentedControl(
                options = listOf(
                    GermanFormality.AUTO to stringResource(R.string.german_formality_auto),
                    GermanFormality.DU to stringResource(R.string.german_formality_du),
                    GermanFormality.SIE to stringResource(R.string.german_formality_sie)
                ),
                selected = settings.germanFormality,
                onSelect = vm::updateGermanFormality
            )
        }

        // Collapsible Configuration Accordion
        MinimalCard {
            // 1. Custom System Instructions + Presets + Live Prompt Preview
            val customLinesCount = sysInstDraft.lines().count { it.isNotBlank() }
            val instSummary = if (customLinesCount > 0) {
                stringResource(R.string.style_instructions_count, customLinesCount)
            } else {
                stringResource(R.string.style_instructions_default)
            }
            MinimalExpandableRow(
                title = stringResource(R.string.style_system_instructions),
                summary = instSummary,
                expanded = instructionsExpanded,
                onToggle = { instructionsExpanded = !instructionsExpanded }
            ) {
                val activeLines = remember(sysInstDraft) {
                    sysInstDraft.lines().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PromptBuilder.instructionPresets.forEach { preset ->
                        val isAdded = preset.instruction.trim().lowercase() in activeLines
                        val label = stringResource(preset.labelRes)
                        MinimalPill(
                            label = if (isAdded) "✓ $label" else label,
                            selected = isAdded,
                            unselectedColor = palette.surfaceElevated,
                            onClick = { vm.toggleSystemInstructionPreset(preset.instruction) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                MinimalTextField(
                    value = sysInstDraft,
                    onValueChange = {
                        sysInstDraft = it
                        vm.updateCustomSystemInstructions(it)
                    },
                    placeholder = stringResource(R.string.style_instructions_placeholder),
                    minLines = 2,
                    maxLines = 6
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        if (showPromptPreview) R.string.style_prompt_hide else R.string.style_prompt_show
                    ),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { showPromptPreview = !showPromptPreview }
                        .padding(vertical = 2.dp)
                )
                if (showPromptPreview) {
                    Spacer(Modifier.height(8.dp))
                    val previewText = remember(settings) { PromptBuilder.buildSystemPromptPreview(settings) }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = palette.bg,
                        border = BorderStroke(1.dp, palette.border)
                    ) {
                        Text(
                            text = previewText,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            HairlineDivider(Modifier.padding(horizontal = 16.dp))

            // 2. Personal Writing Samples & Style Analyzer
            MinimalExpandableRow(
                title = stringResource(R.string.style_samples_title),
                summary = if (settings.personalSamples.isEmpty()) {
                    stringResource(R.string.style_samples_empty)
                } else {
                    "${settings.personalSamples.size}"
                },
                expanded = samplesExpanded,
                onToggle = { samplesExpanded = !samplesExpanded }
            ) {
                MinimalTextField(
                    value = sampleDraft,
                    onValueChange = { sampleDraft = it },
                    placeholder = stringResource(R.string.style_samples_placeholder),
                    minLines = 2,
                    maxLines = 4
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MinimalSecondaryButton(
                        text = stringResource(R.string.style_samples_add),
                        enabled = sampleDraft.isNotBlank(),
                        onClick = {
                            vm.addSamplesFromText(sampleDraft)
                            sampleDraft = ""
                        },
                        textColor = palette.primary,
                        modifier = Modifier.weight(1f)
                    )
                    MinimalSecondaryButton(
                        text = stringResource(R.string.style_samples_analyze),
                        enabled = settings.personalSamples.isNotEmpty(),
                        onClick = { vm.analyzeAndApplyPersonalStyle() },
                        modifier = Modifier.weight(1.3f)
                    )
                }

                analysis?.let { sum ->
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.border)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (sum.summaryItems.isNotEmpty()) {
                                sum.summaryItems.forEach { item ->
                                    val line = if (item.intArg != null) {
                                        stringResource(item.textRes, item.intArg)
                                    } else {
                                        stringResource(item.textRes)
                                    }
                                    Text("· $line", fontSize = 12.sp, color = palette.textSecondary)
                                }
                            } else {
                                sum.summaryLines.forEach { line ->
                                    Text("· $line", fontSize = 12.sp, color = palette.textSecondary)
                                }
                            }
                        }
                    }
                }

                if (settings.personalSamples.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        settings.personalSamples.forEach { sample ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = palette.surfaceElevated,
                                border = BorderStroke(1.dp, palette.border)
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = sample,
                                        fontSize = 12.5.sp,
                                        color = palette.textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { vm.removeSample(sample) },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.cd_delete),
                                            tint = palette.textTertiary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HairlineDivider(Modifier.padding(horizontal = 16.dp))

            // 3. Formatting & Cleanup Habits
            MinimalExpandableRow(
                title = stringResource(R.string.style_habits_title),
                summary = stringResource(traits.cleanupStrength.labelRes),
                expanded = speechExpanded,
                onToggle = { speechExpanded = !speechExpanded }
            ) {
                Text(
                    text = stringResource(R.string.style_cleanup_strength),
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(6.dp))
                MinimalSegmentedControl(
                    options = CleanupStrength.entries.map { it to stringResource(it.labelRes) },
                    selected = traits.cleanupStrength,
                    onSelect = vm::updateCleanupStrength
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(traits.cleanupStrength.descriptionRes),
                    fontSize = 11.5.sp,
                    color = palette.textTertiary
                )
                Spacer(Modifier.height(10.dp))
                MinimalSwitchRow(
                    title = stringResource(R.string.style_lowercase_start),
                    checked = traits.lowercaseStart,
                    onCheckedChange = vm::updateLowercaseStart
                )
                MinimalSwitchRow(
                    title = stringResource(R.string.style_omit_period),
                    checked = traits.omitTrailingPeriod,
                    onCheckedChange = vm::updateOmitTrailingPeriod
                )
                MinimalSwitchRow(
                    title = stringResource(R.string.style_keep_slang),
                    checked = traits.keepSlangAndCasual,
                    onCheckedChange = vm::updateKeepSlang
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.style_emoji_mode),
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(6.dp))
                MinimalSegmentedControl(
                    options = EmojiMode.entries.map { it to stringResource(it.labelRes) },
                    selected = traits.emojiMode,
                    onSelect = vm::updateEmojiMode
                )
                Spacer(Modifier.height(10.dp))
                MinimalTextField(
                    value = notesDraft,
                    onValueChange = {
                        notesDraft = it
                        vm.updatePersonalNotes(it)
                    },
                    label = stringResource(R.string.style_personal_notes),
                    placeholder = stringResource(R.string.style_personal_notes_placeholder),
                    maxLines = 3
                )
            }

            HairlineDivider(Modifier.padding(horizontal = 16.dp))

            // 4. Custom Vocabulary / Personal Dictionary
            MinimalExpandableRow(
                title = stringResource(R.string.style_dictionary_title),
                summary = "${settings.dictionary.size}",
                expanded = dictExpanded,
                onToggle = { dictExpanded = !dictExpanded }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MinimalTextField(
                        value = dictDraft,
                        onValueChange = { dictDraft = it },
                        placeholder = stringResource(R.string.style_dictionary_placeholder),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    MinimalSecondaryButton(
                        text = "+",
                        enabled = dictDraft.isNotBlank(),
                        onClick = {
                            vm.addDictionaryTerms(dictDraft)
                            dictDraft = ""
                        },
                        textColor = palette.primary
                    )
                }
                if (settings.dictionary.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        settings.dictionary.forEach { term ->
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { vm.removeDictionaryTerm(term) },
                                shape = RoundedCornerShape(10.dp),
                                color = palette.surfaceElevated,
                                border = BorderStroke(1.dp, palette.border)
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(term, fontSize = 12.sp, color = palette.textPrimary)
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.cd_delete),
                                        tint = palette.textTertiary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
    }

    if (showCreateProfileDialog) {
        CreateProfileDialog(
            onDismiss = { showCreateProfileDialog = false },
            onCreate = { name, shortName, inst, usePersonal ->
                vm.createCustomProfile(name, shortName, inst, usePersonal)
                showCreateProfileDialog = false
            }
        )
    }
}

@Composable
private fun CreateProfileDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, shortName: String, instruction: String, usePersonalSamples: Boolean) -> Unit
) {
    val palette = LocalWispPalette.current
    var name by remember { mutableStateOf("") }
    var shortName by remember { mutableStateOf("") }
    var instruction by remember { mutableStateOf("") }
    var usePersonal by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Text(
                text = stringResource(R.string.style_dialog_new_mode),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MinimalTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = stringResource(R.string.style_dialog_name),
                    placeholder = stringResource(R.string.style_dialog_name_placeholder),
                    singleLine = true
                )
                MinimalTextField(
                    value = shortName,
                    onValueChange = { shortName = it },
                    label = stringResource(R.string.style_dialog_short_name),
                    placeholder = stringResource(R.string.style_dialog_short_placeholder),
                    singleLine = true
                )
                MinimalTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    label = stringResource(R.string.style_dialog_instruction),
                    placeholder = stringResource(R.string.style_dialog_instruction_placeholder),
                    minLines = 3,
                    maxLines = 5
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { usePersonal = !usePersonal }
                ) {
                    Checkbox(
                        checked = usePersonal,
                        onCheckedChange = { usePersonal = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = palette.primary,
                            checkmarkColor = palette.onPrimary,
                            uncheckedColor = palette.textTertiary
                        )
                    )
                    Text(
                        text = stringResource(R.string.style_dialog_use_samples),
                        fontSize = 12.5.sp,
                        color = palette.textSecondary
                    )
                }
            }
        },
        confirmButton = {
            MinimalPrimaryButton(
                text = stringResource(R.string.style_dialog_create),
                enabled = name.isNotBlank() && instruction.isNotBlank(),
                onClick = { onCreate(name, shortName, instruction, usePersonal) }
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = palette.textSecondary
                )
            }
        }
    )
}
