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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wispflow.app.R
import com.wispflow.app.ai.CloudLlmProvider
import com.wispflow.app.ai.CloudSttProvider
import com.wispflow.app.ai.DictationMode
import com.wispflow.app.ai.DownloadTaskState
import com.wispflow.app.data.DenoiserEngineKind
import com.wispflow.app.data.DeviceRamTier
import com.wispflow.app.data.LocalModelSpec
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.data.NoiseShieldMode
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
import com.wispflow.app.ui.components.MinimalSlider
import com.wispflow.app.ui.components.MinimalSwitchRow
import com.wispflow.app.ui.components.MinimalTextField
import com.wispflow.app.ui.components.localizedModelBadgeRes
import com.wispflow.app.ui.components.localizedModelDescRes
import com.wispflow.app.ui.components.shortLanguageLabelRes
import com.wispflow.app.ui.theme.LocalWispPalette
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(
    vm: WispViewModel,
    onPickCustomStt: () -> Unit,
    onPickCustomLlm: () -> Unit,
    onChangeAppLocale: (String) -> Unit
) {
    val palette = LocalWispPalette.current
    val settings by vm.settings.collectAsState()
    val downloads by vm.downloads.collectAsState()
    val refreshTick by vm.modelsRefreshTick.collectAsState()
    val cloudSttKey by vm.cloudSttApiKey.collectAsState()
    val cloudLlmKey by vm.cloudLlmApiKey.collectAsState()
    val cloudTest by vm.cloudTestStatus.collectAsState()
    val device = vm.deviceProfile

    var runtimeExpanded by remember { mutableStateOf(false) }
    var cloudExpanded by remember(settings.dictationMode) {
        mutableStateOf(settings.dictationMode == DictationMode.CLOUD_BYOK)
    }
    var showSttKey by remember { mutableStateOf(false) }
    var showLlmKey by remember { mutableStateOf(false) }

    val recSttSpec = remember(device.recommendedSttId) { ModelCatalog.findById(device.recommendedSttId) }
    val recLlmSpec = remember(device.recommendedLlmId) { ModelCatalog.findById(device.recommendedLlmId) }
    val recSttDownloaded = remember(recSttSpec?.id, refreshTick) {
        recSttSpec != null && vm.isModelDownloaded(recSttSpec)
    }
    val recLlmDownloaded = remember(recLlmSpec?.id, refreshTick) {
        recLlmSpec != null && vm.isModelDownloaded(recLlmSpec)
    }
    val recPackReady = recSttDownloaded && recLlmDownloaded
    val recPackDownloading = (recSttSpec != null && downloads[recSttSpec.id]?.isDownloading == true) ||
        (recLlmSpec != null && downloads[recLlmSpec.id]?.isDownloading == true)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            text = stringResource(R.string.models_title),
            fontSize = 23.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp,
            color = palette.textPrimary
        )

        // Device Hardware Advisor Card
        MinimalCard(contentPadding = 14.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.advisor_title),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                }
                val tierRes = when (device.ramTier) {
                    DeviceRamTier.COMPACT_6GB -> R.string.advisor_tier_compact
                    DeviceRamTier.STANDARD_8GB -> R.string.advisor_tier_standard
                    DeviceRamTier.FLAGSHIP_12GB -> R.string.advisor_tier_flagship
                }
                MinimalBadge(
                    text = stringResource(tierRes),
                    containerColor = palette.accentMuted,
                    contentColor = palette.accent,
                    borderColor = palette.accent.copy(alpha = 0.28f)
                )
            }

            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(
                        R.string.advisor_specs_summary,
                        device.totalRamMb / 1024.0,
                        device.totalCores,
                        device.bigCores
                    ),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textSecondary,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                if (device.hasDotProd) {
                    MinimalBadge(text = "DotProd", modifier = Modifier.align(Alignment.CenterVertically))
                }
                if (device.hasI8mm) {
                    MinimalBadge(text = "I8MM", modifier = Modifier.align(Alignment.CenterVertically))
                }
            }

            if (recSttSpec != null && recLlmSpec != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        R.string.advisor_recommended_pack,
                        recSttSpec.name.substringBefore(" ("),
                        recLlmSpec.name.substringBefore(" (")
                    ),
                    fontSize = 12.5.sp,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(12.dp))
                when {
                    recPackReady -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = palette.surfaceElevated,
                            border = BorderStroke(1.dp, palette.success.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = palette.success,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.advisor_pack_ready),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.success
                                )
                            }
                        }
                    }

                    recPackDownloading -> {
                        MinimalPrimaryButton(
                            text = stringResource(R.string.advisor_pack_downloading),
                            enabled = false,
                            onClick = {},
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    else -> {
                        MinimalPrimaryButton(
                            text = stringResource(R.string.advisor_download_pack),
                            leadingIcon = Icons.Rounded.Download,
                            onClick = { vm.downloadRecommendedPack() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Section 1: Speech Recognition (STT)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MinimalSectionLabel(
                title = stringResource(R.string.models_stt_section),
                trailing = {
                    Text(
                        text = stringResource(R.string.models_custom_stt),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onPickCustomStt() }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            )
            settings.customSttPath?.let { path ->
                Text(
                    text = stringResource(R.string.models_custom_file_label, path.substringAfterLast('/')),
                    fontSize = 12.sp,
                    color = palette.accent,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            MinimalCard {
                ModelCatalog.sttModels.forEachIndexed { idx, spec ->
                    if (idx > 0) HairlineDivider(Modifier.padding(horizontal = 16.dp))
                    val downloaded = remember(spec.id, refreshTick) { vm.isModelDownloaded(spec) }
                    val selected = settings.customSttPath == null && settings.selectedSttModelId == spec.id
                    CompactModelRow(
                        spec = spec,
                        downloaded = downloaded,
                        selected = selected,
                        recommendedForDevice = spec.id == device.recommendedSttId,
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
            MinimalSectionLabel(
                title = stringResource(R.string.models_llm_section),
                trailing = {
                    Text(
                        text = stringResource(R.string.models_custom_llm),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onPickCustomLlm() }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            )
            settings.customLlmPath?.let { path ->
                Text(
                    text = stringResource(R.string.models_custom_file_label, path.substringAfterLast('/')),
                    fontSize = 12.sp,
                    color = palette.accent,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            MinimalCard {
                ModelCatalog.llmModels.forEachIndexed { idx, spec ->
                    if (idx > 0) HairlineDivider(Modifier.padding(horizontal = 16.dp))
                    val downloaded = remember(spec.id, refreshTick) { vm.isModelDownloaded(spec) }
                    val selected = settings.customLlmPath == null && settings.selectedLlmModelId == spec.id
                    CompactModelRow(
                        spec = spec,
                        downloaded = downloaded,
                        selected = selected,
                        recommendedForDevice = spec.id == device.recommendedLlmId,
                        downloadState = downloads[spec.id],
                        onDownload = { vm.downloadModel(spec) },
                        onCancel = { vm.cancelDownload(spec) },
                        onSelect = { vm.selectModel(spec) },
                        onDelete = { vm.deleteModel(spec) }
                    )
                }
            }
        }

        // Section 3: Neural Audio Shield (Bundled GTCRN + TEN-VAD & Optional Models)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MinimalSectionLabel(title = stringResource(R.string.models_denoiser_section))
            MinimalCard {
                // Bundled GTCRN + TEN-VAD row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = stringResource(R.string.cd_audio_shield),
                        tint = palette.success,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.models_builtin_shield_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.models_builtin_shield_desc),
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            color = palette.textTertiary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    MinimalBadge(
                        text = stringResource(R.string.models_builtin_badge),
                        containerColor = palette.surfaceElevated,
                        contentColor = palette.success,
                        borderColor = palette.success.copy(alpha = 0.35f)
                    )
                }

                ModelCatalog.denoiserModels.forEach { spec ->
                    HairlineDivider(Modifier.padding(horizontal = 16.dp))
                    val downloaded = remember(spec.id, refreshTick) { vm.isModelDownloaded(spec) }
                    val selected = when (spec.denoiserEngine) {
                        DenoiserEngineKind.DPDFNET ->
                            settings.noiseShieldMode == NoiseShieldMode.SUBWAY_DPDFNET &&
                                settings.selectedDenoiserModelId == spec.id
                        DenoiserEngineKind.VOXLOCK ->
                            settings.noiseShieldMode == NoiseShieldMode.CROWD_VOXLOCK
                        else -> false
                    }
                    CompactModelRow(
                        spec = spec,
                        downloaded = downloaded,
                        selected = selected,
                        recommendedForDevice = false,
                        downloadState = downloads[spec.id],
                        onDownload = { vm.downloadModel(spec) },
                        onCancel = { vm.cancelDownload(spec) },
                        onSelect = { vm.selectModel(spec) },
                        onDelete = { vm.deleteModel(spec) }
                    )
                }
            }
        }

        // Section 4: Cloud BYOK Configuration Card
        MinimalCard {
            val cfg = settings.cloudConfig
            val sttSummary = when (cfg.sttProvider) {
                CloudSttProvider.GROQ_WHISPER -> stringResource(R.string.cloud_provider_groq)
                CloudSttProvider.OPENAI_WHISPER -> stringResource(R.string.cloud_provider_openai)
                CloudSttProvider.CUSTOM_WHISPER -> stringResource(R.string.cloud_provider_custom)
                CloudSttProvider.USE_LOCAL_STT -> stringResource(R.string.cloud_provider_local_stt)
            }
            val llmSummary = when (cfg.llmProvider) {
                CloudLlmProvider.GROQ_LLM -> stringResource(R.string.cloud_provider_groq)
                CloudLlmProvider.OPENAI_LLM -> stringResource(R.string.cloud_provider_openai)
                CloudLlmProvider.CUSTOM_OPENAI_COMPAT -> stringResource(R.string.cloud_provider_custom)
                CloudLlmProvider.USE_LOCAL_LLM -> stringResource(R.string.cloud_provider_local_llm)
                CloudLlmProvider.OFF -> stringResource(R.string.cloud_provider_off)
            }
            val cloudSummary = "$sttSummary · $llmSummary"
            MinimalExpandableRow(
                title = stringResource(R.string.section_cloud_byok),
                summary = cloudSummary,
                expanded = cloudExpanded,
                onToggle = { cloudExpanded = !cloudExpanded }
            ) {
                Text(
                    text = stringResource(R.string.cloud_presets_label),
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MinimalPill(
                        label = stringResource(R.string.cloud_preset_groq),
                        selected = cfg.sttProvider == CloudSttProvider.GROQ_WHISPER &&
                            cfg.llmProvider == CloudLlmProvider.GROQ_LLM,
                        unselectedColor = palette.surfaceElevated,
                        onClick = { vm.applyCloudPresetGroq() }
                    )
                    MinimalPill(
                        label = stringResource(R.string.cloud_preset_openai),
                        selected = cfg.sttProvider == CloudSttProvider.OPENAI_WHISPER &&
                            cfg.llmProvider == CloudLlmProvider.OPENAI_LLM,
                        unselectedColor = palette.surfaceElevated,
                        onClick = { vm.applyCloudPresetOpenAi() }
                    )
                    MinimalPill(
                        label = stringResource(R.string.cloud_preset_ollama),
                        selected = cfg.llmProvider == CloudLlmProvider.CUSTOM_OPENAI_COMPAT &&
                            cfg.effectiveLlmBaseUrl().contains("11434"),
                        unselectedColor = palette.surfaceElevated,
                        onClick = { vm.applyCloudPresetOllama() }
                    )
                    MinimalPill(
                        label = stringResource(R.string.cloud_preset_lmstudio),
                        selected = cfg.llmProvider == CloudLlmProvider.CUSTOM_OPENAI_COMPAT &&
                            cfg.effectiveLlmBaseUrl().contains("1234"),
                        unselectedColor = palette.surfaceElevated,
                        onClick = { vm.applyCloudPresetLmStudio() }
                    )
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.cloud_stt_provider_label),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(6.dp))
                MinimalSegmentedControl(
                    options = listOf(
                        CloudSttProvider.GROQ_WHISPER to stringResource(R.string.cloud_provider_groq),
                        CloudSttProvider.OPENAI_WHISPER to stringResource(R.string.cloud_provider_openai),
                        CloudSttProvider.CUSTOM_WHISPER to stringResource(R.string.cloud_provider_custom),
                        CloudSttProvider.USE_LOCAL_STT to stringResource(R.string.cloud_provider_local_stt)
                    ),
                    selected = cfg.sttProvider,
                    onSelect = vm::updateCloudSttProvider
                )

                if (cfg.sttProvider != CloudSttProvider.USE_LOCAL_STT) {
                    Spacer(Modifier.height(10.dp))
                    if (cfg.sttProvider == CloudSttProvider.CUSTOM_WHISPER) {
                        MinimalTextField(
                            value = cfg.sttBaseUrl,
                            onValueChange = vm::updateCloudSttBaseUrl,
                            label = stringResource(R.string.cloud_base_url_label),
                            placeholder = "http://192.168.1.100:8000/v1",
                            singleLine = true
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    MinimalTextField(
                        value = cfg.sttModel,
                        onValueChange = vm::updateCloudSttModel,
                        label = stringResource(R.string.cloud_model_label),
                        placeholder = cfg.sttProvider.defaultModel,
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    MinimalTextField(
                        value = cloudSttKey,
                        onValueChange = vm::updateCloudSttApiKey,
                        label = stringResource(R.string.cloud_api_key_label),
                        placeholder = stringResource(R.string.cloud_api_key_placeholder),
                        singleLine = true,
                        visualTransformation = if (showSttKey) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showSttKey = !showSttKey }) {
                                Icon(
                                    imageVector = if (showSttKey) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = stringResource(
                                        if (showSttKey) R.string.cd_hide_key else R.string.cd_show_key
                                    ),
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    )
                }

                Spacer(Modifier.height(14.dp))
                HairlineDivider()
                Spacer(Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.cloud_llm_provider_label),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val llmOptions = listOf(
                        CloudLlmProvider.GROQ_LLM to R.string.cloud_provider_groq,
                        CloudLlmProvider.OPENAI_LLM to R.string.cloud_provider_openai,
                        CloudLlmProvider.CUSTOM_OPENAI_COMPAT to R.string.cloud_provider_custom,
                        CloudLlmProvider.USE_LOCAL_LLM to R.string.cloud_provider_local_llm,
                        CloudLlmProvider.OFF to R.string.cloud_provider_off
                    )
                    llmOptions.forEach { (provider, labelRes) ->
                        MinimalPill(
                            label = stringResource(labelRes),
                            selected = cfg.llmProvider == provider,
                            unselectedColor = palette.surfaceElevated,
                            onClick = { vm.updateCloudLlmProvider(provider) }
                        )
                    }
                }

                val isCloudLlm = cfg.llmProvider == CloudLlmProvider.GROQ_LLM ||
                    cfg.llmProvider == CloudLlmProvider.OPENAI_LLM ||
                    cfg.llmProvider == CloudLlmProvider.CUSTOM_OPENAI_COMPAT
                if (isCloudLlm) {
                    Spacer(Modifier.height(10.dp))
                    if (cfg.llmProvider == CloudLlmProvider.CUSTOM_OPENAI_COMPAT) {
                        MinimalTextField(
                            value = cfg.llmBaseUrl,
                            onValueChange = vm::updateCloudLlmBaseUrl,
                            label = stringResource(R.string.cloud_base_url_label),
                            placeholder = "http://192.168.1.100:11434/v1",
                            singleLine = true
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    MinimalTextField(
                        value = cfg.llmModel,
                        onValueChange = vm::updateCloudLlmModel,
                        label = stringResource(R.string.cloud_model_label),
                        placeholder = cfg.llmProvider.defaultModel,
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    MinimalTextField(
                        value = cloudLlmKey,
                        onValueChange = vm::updateCloudLlmApiKey,
                        label = stringResource(R.string.cloud_api_key_label),
                        placeholder = stringResource(R.string.cloud_api_key_placeholder),
                        singleLine = true,
                        visualTransformation = if (showLlmKey) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showLlmKey = !showLlmKey }) {
                                Icon(
                                    imageVector = if (showLlmKey) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = stringResource(
                                        if (showLlmKey) R.string.cd_hide_key else R.string.cd_show_key
                                    ),
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    )
                }

                Spacer(Modifier.height(12.dp))
                HairlineDivider()
                Spacer(Modifier.height(8.dp))

                MinimalSwitchRow(
                    title = stringResource(R.string.cloud_auto_fallback),
                    subtitle = stringResource(R.string.cloud_auto_fallback_sub),
                    checked = cfg.autoFallbackOffline,
                    onCheckedChange = vm::updateCloudAutoFallback
                )

                Spacer(Modifier.height(10.dp))
                MinimalSecondaryButton(
                    text = stringResource(if (cloudTest.isTesting) R.string.cloud_testing else R.string.cloud_test_btn),
                    enabled = !cloudTest.isTesting,
                    textColor = palette.primary,
                    onClick = { vm.testCloudConnection() },
                    modifier = Modifier.fillMaxWidth()
                )
                cloudTest.message?.let { msg ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = msg,
                        fontSize = 12.sp,
                        color = when (cloudTest.success) {
                            true -> palette.success
                            false -> palette.danger
                            null -> palette.textSecondary
                        }
                    )
                }
            }
        }

        // Section 5: Collapsible Runtime, Engine & Live App Locale Settings
        MinimalCard {
            val langShort = stringResource(shortLanguageLabelRes(settings.language))
            val threadsSummary = stringResource(R.string.models_cpu_threads, settings.cpuThreads)
            MinimalExpandableRow(
                title = stringResource(R.string.models_runtime_section),
                summary = "$langShort · $threadsSummary",
                expanded = runtimeExpanded,
                onToggle = { runtimeExpanded = !runtimeExpanded }
            ) {
                // Live App Locale Switcher
                Text(
                    text = stringResource(R.string.app_locale_label),
                    fontSize = 12.5.sp,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(6.dp))
                MinimalSegmentedControl(
                    options = listOf(
                        "system" to stringResource(R.string.locale_system),
                        "en" to stringResource(R.string.locale_en),
                        "de" to stringResource(R.string.locale_de)
                    ),
                    selected = settings.appLocale,
                    onSelect = onChangeAppLocale
                )

                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.dictation_language_label),
                    fontSize = 12.5.sp,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(6.dp))
                MinimalSegmentedControl(
                    options = listOf(
                        "auto" to stringResource(R.string.home_lang_short_auto),
                        "en" to stringResource(R.string.home_lang_short_en),
                        "de" to stringResource(R.string.home_lang_short_de),
                        "ru" to stringResource(R.string.home_lang_short_ru),
                        "pl" to stringResource(R.string.home_lang_short_pl)
                    ),
                    selected = settings.language,
                    onSelect = vm::updateLanguage
                )

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.models_cpu_threads, settings.cpuThreads),
                        fontSize = 12.5.sp,
                        color = palette.textSecondary
                    )
                }
                MinimalSlider(
                    value = settings.cpuThreads.coerceIn(2, 6).toFloat(),
                    onValueChange = { vm.updateCpuThreads(it.roundToInt()) },
                    valueRange = 2f..6f,
                    steps = 3
                )
                MinimalSwitchRow(
                    title = stringResource(R.string.models_use_llm),
                    subtitle = stringResource(R.string.models_use_llm_sub),
                    checked = settings.useLlmCleanup,
                    onCheckedChange = vm::updateUseLlm
                )
                MinimalSwitchRow(
                    title = stringResource(R.string.models_keep_ram),
                    subtitle = stringResource(R.string.models_keep_ram_sub),
                    checked = settings.keepModelsInRam,
                    onCheckedChange = vm::updateKeepInRam
                )
                MinimalSwitchRow(
                    title = stringResource(R.string.models_dynamic_ctx),
                    checked = settings.dynamicAudioCtx,
                    onCheckedChange = vm::updateDynamicAudioCtx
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

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MinimalSecondaryButton(
                        text = stringResource(R.string.models_preload),
                        textColor = palette.accent,
                        onClick = { vm.preloadModels() },
                        modifier = Modifier.weight(1f)
                    )
                    MinimalSecondaryButton(
                        text = stringResource(R.string.models_unload),
                        onClick = { vm.unloadModels() },
                        modifier = Modifier.weight(0.9f)
                    )
                }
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
    recommendedForDevice: Boolean,
    downloadState: DownloadTaskState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalWispPalette.current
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = spec.name,
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (recommendedForDevice) {
                        MinimalBadge(
                            text = stringResource(R.string.models_best_for_device),
                            containerColor = palette.accentMuted,
                            contentColor = palette.accent,
                            borderColor = palette.accent.copy(alpha = 0.25f)
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                val localizedBadge = localizedModelBadgeRes(spec.id)?.let { stringResource(it) } ?: spec.badge
                val localizedDesc = localizedModelDescRes(spec.id)?.let { stringResource(it) } ?: spec.description
                Text(
                    text = "$localizedBadge · ${spec.sizeLabel}",
                    fontSize = 11.5.sp,
                    color = if (spec.isRecommended) palette.textSecondary else palette.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = localizedDesc,
                    fontSize = 11.sp,
                    lineHeight = 14.5.sp,
                    color = palette.textTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(10.dp))

            when {
                downloadState != null && downloadState.isDownloading -> {
                    IconButton(onClick = onCancel, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.models_btn_cancel),
                            tint = palette.danger,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                active -> {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.models_status_active),
                        tint = palette.success,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.models_btn_delete),
                            tint = palette.textTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                downloaded -> {
                    Text(
                        text = stringResource(R.string.models_btn_select),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.onPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.primary)
                            .clickable { onSelect() }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.models_btn_delete),
                            tint = palette.textTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                else -> {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onDownload() },
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.border)
                    ) {
                        Text(
                            text = stringResource(R.string.models_btn_download),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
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
                color = palette.primary,
                trackColor = palette.surfaceElevated
            )
            Text(
                text = stringResource(R.string.models_download_progress, pct, speedMb),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = palette.textSecondary
            )
        } else if (downloadState?.error != null) {
            Text(
                text = stringResource(R.string.models_download_error, downloadState.error),
                fontSize = 11.sp,
                color = palette.danger
            )
        }
    }
}
