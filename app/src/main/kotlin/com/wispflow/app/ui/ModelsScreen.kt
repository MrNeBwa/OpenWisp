package com.wispflow.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.ai.DownloadTaskState
import com.wispflow.app.data.LocalModelSpec
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.ui.theme.WispColors
import kotlin.math.roundToInt

@Composable
fun ModelsScreen(
    vm: WispViewModel,
    onPickCustomStt: () -> Unit,
    onPickCustomLlm: () -> Unit
) {
    val settings by vm.settings.collectAsState()
    val downloads by vm.downloads.collectAsState()
    val refreshTick by vm.modelsRefreshTick.collectAsState()
    var runtimeExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            text = "Модели",
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp,
            color = WispColors.TextPrimary
        )

        // Section 1: Speech Recognition
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel(
                title = "Распознавание речи",
                trailing = {
                    Text(
                        text = "Свой файл",
                        fontSize = 12.sp,
                        color = WispColors.Accent,
                        modifier = Modifier.clickable { onPickCustomStt() }
                    )
                }
            )
            settings.customSttPath?.let { path ->
                Text(
                    text = "Файл: ${path.substringAfterLast('/')}",
                    fontSize = 12.sp,
                    color = WispColors.Accent,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            WispGroup {
                ModelCatalog.sttModels.forEachIndexed { idx, spec ->
                    if (idx > 0) HairlineDivider(Modifier.padding(horizontal = 16.dp))
                    val downloaded = refreshTick >= 0 && vm.isModelDownloaded(spec)
                    val selected = settings.customSttPath == null && settings.selectedSttModelId == spec.id
                    CompactModelRow(
                        spec = spec,
                        downloaded = downloaded,
                        selected = selected,
                        downloadState = downloads[spec.id],
                        onDownload = { vm.downloadModel(spec) },
                        onCancel = { vm.cancelDownload(spec) },
                        onSelect = { vm.selectModel(spec) },
                        onDelete = { vm.deleteModel(spec) }
                    )
                }
            }
        }

        // Section 2: Local Text Editor (LLM)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel(
                title = "Редактор текста",
                trailing = {
                    Text(
                        text = "Свой GGUF",
                        fontSize = 12.sp,
                        color = WispColors.Accent,
                        modifier = Modifier.clickable { onPickCustomLlm() }
                    )
                }
            )
            settings.customLlmPath?.let { path ->
                Text(
                    text = "Файл: ${path.substringAfterLast('/')}",
                    fontSize = 12.sp,
                    color = WispColors.Accent,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            WispGroup {
                ModelCatalog.llmModels.forEachIndexed { idx, spec ->
                    if (idx > 0) HairlineDivider(Modifier.padding(horizontal = 16.dp))
                    val downloaded = refreshTick >= 0 && vm.isModelDownloaded(spec)
                    val selected = settings.customLlmPath == null && settings.selectedLlmModelId == spec.id
                    CompactModelRow(
                        spec = spec,
                        downloaded = downloaded,
                        selected = selected,
                        downloadState = downloads[spec.id],
                        onDownload = { vm.downloadModel(spec) },
                        onCancel = { vm.cancelDownload(spec) },
                        onSelect = { vm.selectModel(spec) },
                        onDelete = { vm.deleteModel(spec) }
                    )
                }
            }
        }

        // Section 3: Collapsible Runtime Settings
        WispGroup {
            val langLabel = when (settings.language) {
                "ru" -> "RU"
                "en" -> "EN"
                else -> "Авто"
            }
            ExpandableRow(
                title = "Параметры работы",
                summary = "$langLabel · ${settings.cpuThreads} потоков",
                expanded = runtimeExpanded,
                onToggle = { runtimeExpanded = !runtimeExpanded }
            ) {
                SegmentedControl(
                    options = listOf("ru" to "Русский", "auto" to "Авто", "en" to "English"),
                    selected = settings.language,
                    onSelect = vm::updateLanguage
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Потоки CPU", fontSize = 12.5.sp, color = WispColors.TextSecondary)
                    Text("${settings.cpuThreads}", fontSize = 12.5.sp, color = WispColors.TextPrimary)
                }
                WispSlider(
                    value = settings.cpuThreads.coerceIn(2, 6).toFloat(),
                    onValueChange = { vm.updateCpuThreads(it.roundToInt()) },
                    valueRange = 2f..6f,
                    steps = 3
                )
                SettingSwitchRow(
                    title = "Редактура языковой моделью",
                    checked = settings.useLlmCleanup,
                    onCheckedChange = vm::updateUseLlm
                )
                SettingSwitchRow(
                    title = "Хранить модели и кэш в памяти",
                    checked = settings.keepModelsInRam,
                    onCheckedChange = vm::updateKeepInRam
                )
                SettingSwitchRow(
                    title = "Обрезать тишину в Whisper",
                    checked = settings.dynamicAudioCtx,
                    onCheckedChange = vm::updateDynamicAudioCtx
                )
                SettingSwitchRow(
                    title = "Авто-вставка в поле ввода",
                    checked = settings.autoInsertResult,
                    onCheckedChange = vm::updateAutoInsert
                )
                SettingSwitchRow(
                    title = "Копировать в буфер обмена",
                    checked = settings.autoCopyResult,
                    onCheckedChange = vm::updateAutoCopy
                )
            }
        }

        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun CompactModelRow(
    spec: LocalModelSpec,
    downloaded: Boolean,
    selected: Boolean,
    downloadState: DownloadTaskState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    val active = downloaded && selected
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = downloaded && !selected) { onSelect() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = spec.name,
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = WispColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${spec.badge} · ${spec.sizeLabel}",
                    fontSize = 11.5.sp,
                    color = if (spec.isRecommended) WispColors.TextSecondary else WispColors.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(10.dp))

            when {
                downloadState != null && downloadState.isDownloading -> {
                    IconButton(onClick = onCancel, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Отмена",
                            tint = WispColors.Danger,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                active -> {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = "Активна",
                        tint = WispColors.Success,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Удалить",
                            tint = WispColors.TextTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                downloaded -> {
                    Text(
                        text = "Выбрать",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = WispColors.OnPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(WispColors.Primary)
                            .clickable { onSelect() }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Удалить",
                            tint = WispColors.TextTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                else -> {
                    Text(
                        text = "Скачать",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = WispColors.TextPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(WispColors.SurfaceElevated)
                            .clickable { onDownload() }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }

        if (downloadState != null && downloadState.isDownloading) {
            val pct = (downloadState.progress * 100).toInt()
            val speedMb = downloadState.speedBytesPerSec / (1024.0 * 1024.0)
            LinearProgressIndicator(
                progress = { downloadState.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = WispColors.Primary,
                trackColor = WispColors.SurfaceElevated
            )
            Text(
                text = String.format("%d%% · %.1f МБ/с", pct, speedMb),
                fontSize = 11.sp,
                color = WispColors.TextSecondary
            )
        } else if (downloadState?.error != null) {
            Text(
                text = "Ошибка: ${downloadState.error}",
                fontSize = 11.sp,
                color = WispColors.Danger
            )
        }
    }
}
