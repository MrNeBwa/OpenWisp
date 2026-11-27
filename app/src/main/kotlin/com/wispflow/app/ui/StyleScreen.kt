package com.wispflow.app.ui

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.ai.PromptBuilder
import com.wispflow.app.data.CleanupStrength
import com.wispflow.app.data.EmojiMode
import com.wispflow.app.ui.theme.WispColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleScreen(vm: WispViewModel) {
    val settings by vm.settings.collectAsState()
    val analysis by vm.lastAnalysis.collectAsState()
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Стиль",
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
                color = WispColors.TextPrimary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showCreateProfileDialog = true }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = null,
                    tint = WispColors.Accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = "Режим",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = WispColors.Accent
                )
            }
        }

        // Modes list
        WispGroup {
            settings.profiles.forEachIndexed { idx, profile ->
                val active = profile.id == settings.activeProfileId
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
                            text = profile.name,
                            fontSize = 14.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = WispColors.TextPrimary
                        )
                        Text(
                            text = profile.description,
                            fontSize = 12.sp,
                            color = WispColors.TextTertiary
                        )
                    }
                    if (!profile.isBuiltIn) {
                        IconButton(
                            onClick = { vm.deleteProfile(profile.id) },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Удалить",
                                tint = WispColors.TextTertiary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    if (active) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Активен",
                            tint = WispColors.Primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Clean Collapsible Configuration Accordion
        WispGroup {
            // 1. Model System Instructions
            val customLinesCount = sysInstDraft.lines().count { it.isNotBlank() }
            ExpandableRow(
                title = "Системные инструкции",
                summary = if (customLinesCount > 0) "$customLinesCount правил" else "Базовые",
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
                        SelectablePill(
                            label = if (isAdded) "✓ ${preset.label}" else preset.label,
                            selected = isAdded,
                            unselectedColor = WispColors.SurfaceElevated,
                            onClick = { vm.toggleSystemInstructionPreset(preset.instruction) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                WispTextField(
                    value = sysInstDraft,
                    onValueChange = {
                        sysInstDraft = it
                        vm.updateCustomSystemInstructions(it)
                    },
                    placeholder = "Свои правила для модели...",
                    minLines = 2,
                    maxLines = 6
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (showPromptPreview) "Скрыть итоговый промпт" else "Показать итоговый промпт",
                    fontSize = 12.sp,
                    color = WispColors.TextSecondary,
                    modifier = Modifier.clickable { showPromptPreview = !showPromptPreview }
                )
                if (showPromptPreview) {
                    Spacer(Modifier.height(8.dp))
                    val previewText = remember(settings) { PromptBuilder.buildSystemPromptPreview(settings) }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = WispColors.Bg
                    ) {
                        Text(
                            text = previewText,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontFamily = FontFamily.Monospace,
                            color = WispColors.TextSecondary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            HairlineDivider(Modifier.padding(horizontal = 16.dp))

            // 2. Personal Samples
            ExpandableRow(
                title = "Образцы переписки",
                summary = if (settings.personalSamples.isEmpty()) "Пусто" else "${settings.personalSamples.size}",
                expanded = samplesExpanded,
                onToggle = { samplesExpanded = !samplesExpanded }
            ) {
                WispTextField(
                    value = sampleDraft,
                    onValueChange = { sampleDraft = it },
                    placeholder = "Вставь 3–10 своих сообщений по строкам...",
                    minLines = 2,
                    maxLines = 4
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WispSecondaryButton(
                        text = "Добавить",
                        enabled = sampleDraft.isNotBlank(),
                        onClick = {
                            vm.addSamplesFromText(sampleDraft)
                            sampleDraft = ""
                        },
                        textColor = WispColors.Primary,
                        modifier = Modifier.weight(1f)
                    )
                    WispSecondaryButton(
                        text = "Определить привычки",
                        enabled = settings.personalSamples.isNotEmpty(),
                        onClick = { vm.analyzeAndApplyPersonalStyle() },
                        modifier = Modifier.weight(1.3f)
                    )
                }

                analysis?.let { sum ->
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(WispColors.SurfaceElevated)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        sum.summaryLines.forEach { line ->
                            Text("· $line", fontSize = 12.sp, color = WispColors.TextSecondary)
                        }
                    }
                }

                if (settings.personalSamples.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        settings.personalSamples.forEach { sample ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(WispColors.SurfaceElevated)
                                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = sample,
                                    fontSize = 12.5.sp,
                                    color = WispColors.TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { vm.removeSample(sample) },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Удалить",
                                        tint = WispColors.TextTertiary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HairlineDivider(Modifier.padding(horizontal = 16.dp))

            // 3. Speech Parameters
            ExpandableRow(
                title = "Параметры речи",
                summary = traits.cleanupStrength.label,
                expanded = speechExpanded,
                onToggle = { speechExpanded = !speechExpanded }
            ) {
                SegmentedControl(
                    options = CleanupStrength.entries.map { it to it.label },
                    selected = traits.cleanupStrength,
                    onSelect = vm::updateCleanupStrength
                )
                Spacer(Modifier.height(10.dp))
                SettingSwitchRow(
                    title = "Со строчной буквы",
                    checked = traits.lowercaseStart,
                    onCheckedChange = vm::updateLowercaseStart
                )
                SettingSwitchRow(
                    title = "Без точки в конце",
                    checked = traits.omitTrailingPeriod,
                    onCheckedChange = vm::updateOmitTrailingPeriod
                )
                SettingSwitchRow(
                    title = "Сохранять живую речь",
                    checked = traits.keepSlangAndCasual,
                    onCheckedChange = vm::updateKeepSlang
                )
                Spacer(Modifier.height(8.dp))
                Text("Эмодзи", fontSize = 12.sp, color = WispColors.TextSecondary)
                Spacer(Modifier.height(6.dp))
                SegmentedControl(
                    options = EmojiMode.entries.map { it to it.label },
                    selected = traits.emojiMode,
                    onSelect = vm::updateEmojiMode
                )
                Spacer(Modifier.height(10.dp))
                WispTextField(
                    value = notesDraft,
                    onValueChange = {
                        notesDraft = it
                        vm.updatePersonalNotes(it)
                    },
                    placeholder = "Личные заметки для «Моего стиля»...",
                    maxLines = 3
                )
            }

            HairlineDivider(Modifier.padding(horizontal = 16.dp))

            // 4. Dictionary
            ExpandableRow(
                title = "Словарь",
                summary = "${settings.dictionary.size}",
                expanded = dictExpanded,
                onToggle = { dictExpanded = !dictExpanded }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WispTextField(
                        value = dictDraft,
                        onValueChange = { dictDraft = it },
                        placeholder = "Имена, термины через запятую...",
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    WispSecondaryButton(
                        text = "+",
                        enabled = dictDraft.isNotBlank(),
                        onClick = {
                            vm.addDictionaryTerms(dictDraft)
                            dictDraft = ""
                        },
                        textColor = WispColors.Primary
                    )
                }
                if (settings.dictionary.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        settings.dictionary.forEach { term ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(WispColors.SurfaceElevated)
                                    .clickable { vm.removeDictionaryTerm(term) }
                                    .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(term, fontSize = 12.sp, color = WispColors.TextPrimary)
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Удалить",
                                    tint = WispColors.TextTertiary,
                                    modifier = Modifier.size(12.dp)
                                )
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
    var name by remember { mutableStateOf("") }
    var shortName by remember { mutableStateOf("") }
    var instruction by remember { mutableStateOf("") }
    var usePersonal by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WispColors.Surface,
        title = {
            Text(
                text = "Новый режим",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = WispColors.TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WispTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = "Название (например, English)",
                    singleLine = true
                )
                WispTextField(
                    value = shortName,
                    onValueChange = { shortName = it },
                    placeholder = "Короткий ярлык (до 7 симв.)",
                    singleLine = true
                )
                WispTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    placeholder = "Инструкция для модели...",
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
                            checkedColor = WispColors.Primary,
                            checkmarkColor = WispColors.OnPrimary,
                            uncheckedColor = WispColors.TextTertiary
                        )
                    )
                    Text(
                        text = "Учитывать образцы переписки",
                        fontSize = 12.5.sp,
                        color = WispColors.TextSecondary
                    )
                }
            }
        },
        confirmButton = {
            WispPrimaryButton(
                text = "Создать",
                enabled = name.isNotBlank() && instruction.isNotBlank(),
                onClick = { onCreate(name, shortName, instruction, usePersonal) }
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена", color = WispColors.TextSecondary)
            }
        }
    )
}
