package com.wispflow.app.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wispflow.app.R
import com.wispflow.app.WispApplication
import com.wispflow.app.ai.CloudConfig
import com.wispflow.app.ai.CloudLlmProvider
import com.wispflow.app.ai.CloudSttProvider
import com.wispflow.app.ai.DictationMode
import com.wispflow.app.ai.DownloadTaskState
import com.wispflow.app.ai.PipelineState
import com.wispflow.app.ai.cloud.OpenAiCompatibleClient
import com.wispflow.app.audio.AudioDiagnostics
import com.wispflow.app.audio.EffectiveDenoiserPlan
import com.wispflow.app.audio.SherpaSpeechDenoiser
import com.wispflow.app.audio.VoiceEnrollmentState
import com.wispflow.app.audio.VoiceRecorder
import com.wispflow.app.data.AppSettings
import com.wispflow.app.data.AppThemeId
import com.wispflow.app.data.CleanupStrength
import com.wispflow.app.data.DenoiserEngineKind
import com.wispflow.app.data.DeviceProfile
import com.wispflow.app.data.EmojiMode
import com.wispflow.app.data.GermanFormality
import com.wispflow.app.data.LocalModelSpec
import com.wispflow.app.data.LocaleHelper
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.data.ModelKind
import com.wispflow.app.data.NoiseShieldMode
import com.wispflow.app.data.StyleAnalysisSummary
import com.wispflow.app.data.StyleAnalyzer
import com.wispflow.app.data.StyleProfile
import com.wispflow.app.data.VoiceBoostLevel
import com.wispflow.app.overlay.OverlayService
import com.wispflow.app.overlay.WispAccessibilityService
import com.wispflow.app.ui.components.localizedCloudLlmProviderStageRes
import com.wispflow.app.ui.components.localizedCloudSttProviderStageRes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PermissionStatus(
    val hasMic: Boolean = false,
    val hasOverlay: Boolean = false,
    val hasAccessibility: Boolean = false
)

enum class AudioPreviewSource {
    NONE,
    RAW,
    CLEAN,
    VOICEPRINT
}

data class CloudTestStatus(
    val isTesting: Boolean = false,
    val success: Boolean? = null,
    val message: String? = null
)

sealed interface CloudStageValidationError {
    data class UrlRequired(val isStt: Boolean) : CloudStageValidationError
    data class HttpsRequired(val stageLabel: String) : CloudStageValidationError
    data class ModelRequired(val isStt: Boolean) : CloudStageValidationError
    data class ApiKeyRequired(val stageLabel: String) : CloudStageValidationError
}

sealed interface CloudConnectionCheckOutcome {
    data object MissingConfig : CloudConnectionCheckOutcome
    data class ValidationFailed(val error: CloudStageValidationError) : CloudConnectionCheckOutcome
    data class StageFailed(val stageLabel: String, val detail: String?) : CloudConnectionCheckOutcome
    data class Success(val verifiedStages: List<String>) : CloudConnectionCheckOutcome
}

class WispViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        const val VOICEPRINT_AUTO_STOP_MS = 9_000L

        internal suspend fun runCloudConnectionChecks(
            cfg: CloudConfig,
            sttApiKey: String,
            llmApiKey: String,
            sttStageLabel: String,
            llmStageLabel: String,
            runSttProbe: suspend (baseUrl: String, apiKey: String, model: String) -> Result<String>,
            runLlmProbe: suspend (baseUrl: String, apiKey: String, model: String) -> Result<String>
        ): CloudConnectionCheckOutcome {
            val hasCloudStt = cfg.sttProvider == CloudSttProvider.GROQ_WHISPER ||
                cfg.sttProvider == CloudSttProvider.OPENAI_WHISPER ||
                cfg.sttProvider == CloudSttProvider.CUSTOM_WHISPER
            val hasCloudLlm = cfg.llmProvider == CloudLlmProvider.GROQ_LLM ||
                cfg.llmProvider == CloudLlmProvider.OPENAI_LLM ||
                cfg.llmProvider == CloudLlmProvider.CUSTOM_OPENAI_COMPAT

            if (!hasCloudStt && !hasCloudLlm) {
                return CloudConnectionCheckOutcome.MissingConfig
            }

            val sttBaseUrl = cfg.effectiveSttBaseUrl()
            val sttModel = cfg.effectiveSttModel()
            if (hasCloudStt) {
                validateStageConfig(
                    isStt = true,
                    baseUrl = sttBaseUrl,
                    model = sttModel,
                    apiKey = sttApiKey,
                    requiresHttps = cfg.sttProvider.requiresHttps,
                    requiresApiKey = cfg.sttProvider.requiresApiKey,
                    stageLabel = sttStageLabel
                )?.let { return CloudConnectionCheckOutcome.ValidationFailed(it) }
            }

            val llmBaseUrl = cfg.effectiveLlmBaseUrl()
            val llmModel = cfg.effectiveLlmModel()
            if (hasCloudLlm) {
                validateStageConfig(
                    isStt = false,
                    baseUrl = llmBaseUrl,
                    model = llmModel,
                    apiKey = llmApiKey,
                    requiresHttps = cfg.llmProvider.requiresHttps,
                    requiresApiKey = cfg.llmProvider.requiresApiKey,
                    stageLabel = llmStageLabel
                )?.let { return CloudConnectionCheckOutcome.ValidationFailed(it) }
            }

            val verified = mutableListOf<String>()
            if (hasCloudStt) {
                val res = runSttProbe(sttBaseUrl, sttApiKey, sttModel)
                if (res.isFailure) {
                    return CloudConnectionCheckOutcome.StageFailed(
                        stageLabel = sttStageLabel,
                        detail = res.exceptionOrNull()?.message
                    )
                }
                verified.add(sttStageLabel)
            }

            if (hasCloudLlm) {
                val res = runLlmProbe(llmBaseUrl, llmApiKey, llmModel)
                if (res.isFailure) {
                    return CloudConnectionCheckOutcome.StageFailed(
                        stageLabel = llmStageLabel,
                        detail = res.exceptionOrNull()?.message
                    )
                }
                verified.add(llmStageLabel)
            }

            return CloudConnectionCheckOutcome.Success(verified)
        }

        private fun validateStageConfig(
            isStt: Boolean,
            baseUrl: String,
            model: String,
            apiKey: String,
            requiresHttps: Boolean,
            requiresApiKey: Boolean,
            stageLabel: String
        ): CloudStageValidationError? {
            if (baseUrl.isBlank()) return CloudStageValidationError.UrlRequired(isStt)
            if (requiresHttps && !baseUrl.startsWith("https://", ignoreCase = true)) {
                return CloudStageValidationError.HttpsRequired(stageLabel)
            }
            if (model.isBlank()) return CloudStageValidationError.ModelRequired(isStt)
            if (requiresApiKey && apiKey.isBlank()) {
                return CloudStageValidationError.ApiKeyRequired(stageLabel)
            }
            return null
        }
    }

    private val app = application as WispApplication
    private val repo = app.settingsRepository
    private val downloader = app.modelDownloader
    private val audioPreview = app.audioPreviewPlayer
    private val voiceEnrollment = app.voiceEnrollmentManager

    val pipeline = app.pipeline
    val deviceProfile: DeviceProfile = app.deviceProfile

    val settings: StateFlow<AppSettings> = repo.settings
    val pipelineState: StateFlow<PipelineState> = pipeline.state
    val spectrumBands: StateFlow<FloatArray> = pipeline.spectrumBands
    val lastAudioPair: StateFlow<Pair<FloatArray, FloatArray>?> = pipeline.lastAudioPair
    val lastDiagnostics: StateFlow<AudioDiagnostics?> = pipeline.lastDiagnostics

    val downloads: StateFlow<Map<String, DownloadTaskState>> = downloader.downloads
    val isOverlayRunning: StateFlow<Boolean> = OverlayService.isRunning
    val sttLoadedName: StateFlow<String?> = pipeline.sttLoadedName
    val sttBackend: StateFlow<String> = pipeline.sttBackend
    val llmLoadedName: StateFlow<String?> = pipeline.llmLoadedName
    val llmBackend: StateFlow<String> = pipeline.llmBackend

    val voiceEnrollmentState: StateFlow<VoiceEnrollmentState> = voiceEnrollment.state
    val voiceEnrollmentElapsedMs: StateFlow<Long> = voiceEnrollment.elapsedMs
    val voiceEnrollmentSpectrum: StateFlow<FloatArray> = voiceEnrollment.spectrumBands
    val isAudioPlaying: StateFlow<Boolean> = audioPreview.isPlaying

    private val _activePreviewSource = MutableStateFlow(AudioPreviewSource.NONE)
    val activePreviewSource: StateFlow<AudioPreviewSource> = _activePreviewSource.asStateFlow()

    private val _permissions = MutableStateFlow(readPermissions())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _modelsRefreshTick = MutableStateFlow(0)
    val modelsRefreshTick: StateFlow<Int> = _modelsRefreshTick.asStateFlow()

    private val _lastAnalysis = MutableStateFlow<StyleAnalysisSummary?>(null)
    val lastAnalysis: StateFlow<StyleAnalysisSummary?> = _lastAnalysis.asStateFlow()

    private val _cloudSttApiKey = MutableStateFlow(repo.getCloudSttApiKey())
    val cloudSttApiKey: StateFlow<String> = _cloudSttApiKey.asStateFlow()

    private val _cloudLlmApiKey = MutableStateFlow(repo.getCloudLlmApiKey())
    val cloudLlmApiKey: StateFlow<String> = _cloudLlmApiKey.asStateFlow()

    private val _cloudTestStatus = MutableStateFlow(CloudTestStatus())
    val cloudTestStatus: StateFlow<CloudTestStatus> = _cloudTestStatus.asStateFlow()

    private var cloudTestJob: Job? = null

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            audioPreview.isPlaying.collect { playing ->
                if (!playing) {
                    _activePreviewSource.value = AudioPreviewSource.NONE
                }
            }
        }
        viewModelScope.launch {
            combine(voiceEnrollment.state, voiceEnrollment.elapsedMs) { st, elapsed ->
                st.isRecording && elapsed >= VOICEPRINT_AUTO_STOP_MS
            }.distinctUntilChanged().collect { shouldAutoSave ->
                if (shouldAutoSave) {
                    stopAndSaveVoiceEnrollment()
                }
            }
        }
    }

    private fun str(@StringRes id: Int, vararg args: Any): String {
        val localized = LocaleHelper.localizedContext(app, repo.current.appLocale)
        return if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)
    }

    fun refreshPermissions() {
        _permissions.value = readPermissions()
        _modelsRefreshTick.update { it + 1 }
    }

    fun syncSystemLocaleIfNeeded() {
        val sysLocale = LocaleHelper.readSystemPerAppLocale(app) ?: return
        if (sysLocale != repo.current.appLocale) {
            repo.update { it.copy(appLocale = sysLocale) }
            LocaleHelper.saveLocale(app, sysLocale)
        }
    }

    private fun readPermissions(): PermissionStatus {
        val mic = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val overlay = Settings.canDrawOverlays(app)
        val acc = WispAccessibilityService.isEnabledInSettings(app)
        return PermissionStatus(mic, overlay, acc)
    }

    fun toggleOverlay() {
        refreshPermissions()
        if (OverlayService.isRunning.value) {
            OverlayService.stop(app)
        } else if (OverlayService.hasRequiredPermissions(app)) {
            OverlayService.start(app)
        } else {
            notify(str(R.string.err_missing_permissions))
        }
    }

    // Theme & Locale
    fun updateAppTheme(theme: AppThemeId) {
        repo.update { it.copy(appTheme = theme) }
    }

    fun updateAppLocale(localeCode: String) {
        val normalized = LocaleHelper.normalizeLocaleCode(localeCode)
        repo.update { it.copy(appLocale = normalized) }
        LocaleHelper.saveLocale(app, normalized)
    }

    fun updateLanguage(lang: String) {
        repo.update { it.copy(language = lang) }
        pipeline.updateLiveRecordingLanguage(lang)
    }

    fun updateGermanFormality(formality: GermanFormality) {
        repo.update { it.copy(germanFormality = formality) }
        pipeline.refreshPromptCacheIfLoaded()
    }

    // Dictation Mode & Audio Shield
    fun updateDictationMode(mode: DictationMode) {
        repo.update { it.copy(dictationMode = mode) }
        if (pipeline.state.value is PipelineState.SetupRequired) {
            pipeline.dismissResult()
        }
    }

    fun updateLivePolishWithLocalLlm(enabled: Boolean) {
        repo.update { it.copy(livePolishWithLocalLlm = enabled) }
    }

    fun updateNoiseShieldMode(mode: NoiseShieldMode) {
        repo.update {
            it.copy(
                noiseShieldMode = mode,
                noiseSuppression = if (mode != NoiseShieldMode.OFF) true else it.noiseSuppression
            )
        }
    }

    fun updateNoiseSuppression(enabled: Boolean) {
        repo.update { it.copy(noiseSuppression = enabled) }
    }

    fun updateVoiceBoostLevel(level: VoiceBoostLevel) {
        repo.update { it.copy(voiceBoostLevel = level) }
    }

    fun resolveDenoiserPlan(currentSettings: AppSettings): EffectiveDenoiserPlan {
        return SherpaSpeechDenoiser.resolvePlan(
            context = app,
            requestedMode = currentSettings.noiseShieldMode,
            selectedDenoiserModelId = currentSettings.selectedDenoiserModelId
        )
    }

    // A/B Raw vs Clean Audio Preview
    fun playLastRawAudio() {
        if (_activePreviewSource.value == AudioPreviewSource.RAW && audioPreview.isPlaying.value) {
            stopAudioPreview()
            return
        }
        val pair = lastAudioPair.value ?: return
        if (pair.first.isEmpty()) return
        _activePreviewSource.value = AudioPreviewSource.RAW
        audioPreview.playPcm(pair.first, VoiceRecorder.SAMPLE_RATE)
    }

    fun playLastCleanAudio() {
        if (_activePreviewSource.value == AudioPreviewSource.CLEAN && audioPreview.isPlaying.value) {
            stopAudioPreview()
            return
        }
        val pair = lastAudioPair.value ?: return
        if (pair.second.isEmpty()) return
        _activePreviewSource.value = AudioPreviewSource.CLEAN
        audioPreview.playPcm(pair.second, VoiceRecorder.SAMPLE_RATE)
    }

    fun stopAudioPreview() {
        audioPreview.stop()
        _activePreviewSource.value = AudioPreviewSource.NONE
    }

    // Voiceprint Enrollment
    fun startVoiceEnrollment() {
        if (pipeline.state.value is PipelineState.Recording) {
            pipeline.cancel()
        }
        stopAudioPreview()
        voiceEnrollment.startEnrollment()
    }

    fun stopAndSaveVoiceEnrollment() {
        val saved = voiceEnrollment.stopAndSaveEnrollment()
        if (saved) {
            _modelsRefreshTick.update { it + 1 }
            notify(str(R.string.toast_voiceprint_saved))
        }
    }

    fun cancelVoiceEnrollment() {
        voiceEnrollment.cancelEnrollment()
    }

    fun cancelVoiceEnrollmentIfRecording() {
        if (voiceEnrollment.state.value.isRecording) {
            voiceEnrollment.cancelEnrollment()
        }
    }

    fun clearVoiceEnrollment() {
        stopAudioPreview()
        voiceEnrollment.clearEnrollment()
        _modelsRefreshTick.update { it + 1 }
        notify(str(R.string.toast_voiceprint_cleared))
    }

    fun togglePlayVoiceprint() {
        if (_activePreviewSource.value == AudioPreviewSource.VOICEPRINT && audioPreview.isPlaying.value) {
            stopAudioPreview()
            return
        }
        _activePreviewSource.value = AudioPreviewSource.VOICEPRINT
        voiceEnrollment.playEnrolledSample()
    }

    // Style & Profiles
    fun selectProfile(profileId: String) {
        repo.update { it.copy(activeProfileId = profileId) }
        pipeline.refreshPromptCacheIfLoaded()
    }

    fun createCustomProfile(name: String, shortName: String, instruction: String, usePersonalSamples: Boolean) {
        val trimmedName = name.trim()
        val trimmedInst = instruction.trim()
        if (trimmedName.isEmpty() || trimmedInst.isEmpty()) return
        val profile = StyleProfile(
            name = trimmedName,
            shortName = shortName.trim().ifEmpty { trimmedName.take(7) },
            description = trimmedInst.take(90),
            instruction = trimmedInst,
            isBuiltIn = false,
            usePersonalSamples = usePersonalSamples
        )
        repo.update {
            it.copy(
                profiles = it.profiles + profile,
                activeProfileId = profile.id
            )
        }
        pipeline.refreshPromptCacheIfLoaded()
        notify(str(R.string.toast_mode_added, profile.name))
    }

    fun deleteProfile(profileId: String) {
        repo.update { s ->
            val target = s.profiles.firstOrNull { it.id == profileId }
            if (target == null || target.isBuiltIn) return@update s
            val remaining = s.profiles.filterNot { it.id == profileId }
            val nextActive = if (s.activeProfileId == profileId) remaining.first().id else s.activeProfileId
            s.copy(profiles = remaining, activeProfileId = nextActive)
        }
    }

    fun addSamplesFromText(rawText: String) {
        val parsed = StyleAnalyzer.splitPastedMessages(rawText)
        if (parsed.isEmpty()) {
            notify(str(R.string.style_add_sample_hint))
            return
        }
        repo.update { s ->
            val merged = (parsed + s.personalSamples).distinctBy { it.lowercase() }.take(30)
            s.copy(personalSamples = merged)
        }
        notify(str(R.string.toast_samples_added, parsed.size))
    }

    fun removeSample(sample: String) {
        repo.removePersonalSample(sample)
    }

    fun analyzeAndApplyPersonalStyle() {
        val s = repo.current
        val summary = StyleAnalyzer.analyzeSamples(s.personalSamples, s.styleTraits)
        _lastAnalysis.value = summary
        if (s.personalSamples.isNotEmpty()) {
            repo.update { it.copy(styleTraits = summary.detectedTraits) }
            notify(str(R.string.toast_style_updated))
        } else {
            notify(str(R.string.style_need_samples_toast))
        }
    }

    fun updateLowercaseStart(enabled: Boolean) {
        repo.update { it.copy(styleTraits = it.styleTraits.copy(lowercaseStart = enabled)) }
    }

    fun updateOmitTrailingPeriod(enabled: Boolean) {
        repo.update { it.copy(styleTraits = it.styleTraits.copy(omitTrailingPeriod = enabled)) }
    }

    fun updateKeepSlang(enabled: Boolean) {
        repo.update { it.copy(styleTraits = it.styleTraits.copy(keepSlangAndCasual = enabled)) }
    }

    fun updateCleanupStrength(strength: CleanupStrength) {
        repo.update { it.copy(styleTraits = it.styleTraits.copy(cleanupStrength = strength)) }
    }

    fun updateEmojiMode(mode: EmojiMode) {
        repo.update { it.copy(styleTraits = it.styleTraits.copy(emojiMode = mode)) }
    }

    fun updatePersonalNotes(notes: String) {
        repo.update { it.copy(styleTraits = it.styleTraits.copy(personalNotes = notes)) }
    }

    fun updateCustomSystemInstructions(instructions: String) {
        repo.update { it.copy(customSystemInstructions = instructions) }
    }

    fun toggleSystemInstructionPreset(instruction: String) {
        repo.update { s ->
            val currentLines = s.customSystemInstructions
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val exists = currentLines.any { it.equals(instruction.trim(), ignoreCase = true) }
            val updated = if (exists) {
                currentLines.filterNot { it.equals(instruction.trim(), ignoreCase = true) }
            } else {
                currentLines + instruction.trim()
            }
            s.copy(customSystemInstructions = updated.joinToString("\n"))
        }
    }

    fun addDictionaryTerms(raw: String) {
        val terms = raw.split(",", ";", "\n").map { it.trim() }.filter { it.isNotEmpty() }
        if (terms.isEmpty()) return
        repo.update { s ->
            val merged = (s.dictionary + terms).distinctBy { it.lowercase() }.take(60)
            s.copy(dictionary = merged)
        }
    }

    fun removeDictionaryTerm(term: String) {
        repo.update { s -> s.copy(dictionary = s.dictionary.filterNot { it == term }) }
    }

    // Models & Recommended Pack
    fun downloadModel(spec: LocalModelSpec) {
        downloader.startDownload(spec) {
            _modelsRefreshTick.update { it + 1 }
            when (spec.kind) {
                ModelKind.STT, ModelKind.LLM -> selectModel(spec)
                ModelKind.DENOISER -> {
                    if (spec.denoiserEngine == DenoiserEngineKind.DPDFNET) {
                        repo.update { it.copy(selectedDenoiserModelId = spec.id) }
                    }
                }
            }
            if (spec.kind == ModelKind.STT && pipeline.state.value is PipelineState.SetupRequired) {
                pipeline.dismissResult()
            }
            notify(str(R.string.toast_model_downloaded, spec.name))
        }
    }

    fun downloadModelById(modelId: String) {
        val spec = ModelCatalog.findById(modelId) ?: return
        downloadModel(spec)
    }

    fun downloadRecommendedPack() {
        val sttSpec = ModelCatalog.findById(deviceProfile.recommendedSttId)
        val llmSpec = ModelCatalog.findById(deviceProfile.recommendedLlmId)
        if (sttSpec != null && !isModelDownloaded(sttSpec)) {
            downloadModel(sttSpec)
        }
        if (llmSpec != null && !isModelDownloaded(llmSpec)) {
            downloadModel(llmSpec)
        }
    }

    fun cancelDownload(spec: LocalModelSpec) {
        downloader.cancelDownload(spec.id)
    }

    fun deleteModel(spec: LocalModelSpec) {
        downloader.deleteModel(spec)
        _modelsRefreshTick.update { it + 1 }
        notify(str(R.string.toast_model_deleted))
    }

    fun selectModel(spec: LocalModelSpec) {
        repo.update { s ->
            when (spec.kind) {
                ModelKind.STT -> s.copy(selectedSttModelId = spec.id, customSttPath = null)
                ModelKind.LLM -> s.copy(selectedLlmModelId = spec.id, customLlmPath = null)
                ModelKind.DENOISER -> when (spec.denoiserEngine) {
                    DenoiserEngineKind.DPDFNET -> s.copy(
                        selectedDenoiserModelId = spec.id,
                        noiseShieldMode = NoiseShieldMode.SUBWAY_DPDFNET,
                        noiseSuppression = true
                    )
                    DenoiserEngineKind.VOXLOCK -> s.copy(
                        noiseShieldMode = NoiseShieldMode.CROWD_VOXLOCK,
                        noiseSuppression = true
                    )
                    else -> s
                }
            }
        }
        _modelsRefreshTick.update { it + 1 }
    }

    fun importCustomModel(uri: Uri, kind: ModelKind) {
        if (kind == ModelKind.DENOISER) return
        viewModelScope.launch {
            try {
                notify(str(R.string.models_copying_file))
                val prefix = if (kind == ModelKind.STT) "stt" else "llm"
                val file = downloader.importModelFromUri(uri, prefix)
                repo.update { s ->
                    when (kind) {
                        ModelKind.STT -> s.copy(customSttPath = file.absolutePath)
                        ModelKind.LLM -> s.copy(customLlmPath = file.absolutePath)
                        ModelKind.DENOISER -> s
                    }
                }
                _modelsRefreshTick.update { it + 1 }
                notify(str(R.string.models_imported, file.name))
            } catch (e: Exception) {
                notify(str(R.string.models_import_failed, e.message ?: str(R.string.err_unknown)))
            }
        }
    }

    // Cloud BYOK
    fun updateCloudSttProvider(provider: CloudSttProvider) {
        repo.update { s -> s.copy(cloudConfig = s.cloudConfig.withSttProvider(provider)) }
        clearCloudTestStatus()
    }

    fun updateCloudSttBaseUrl(url: String) {
        repo.update { s ->
            val cfg = s.cloudConfig
            val next = if (cfg.sttProvider == CloudSttProvider.CUSTOM_WHISPER) {
                cfg.copy(sttBaseUrl = url, customSttBaseUrl = url)
            } else {
                cfg.copy(sttBaseUrl = url)
            }
            s.copy(cloudConfig = next)
        }
        clearCloudTestStatus()
    }

    fun updateCloudSttModel(model: String) {
        repo.update { s ->
            val cfg = s.cloudConfig
            val next = if (cfg.sttProvider == CloudSttProvider.CUSTOM_WHISPER) {
                cfg.copy(sttModel = model, customSttModel = model)
            } else {
                cfg.copy(sttModel = model)
            }
            s.copy(cloudConfig = next)
        }
        clearCloudTestStatus()
    }

    fun updateCloudSttApiKey(key: String) {
        _cloudSttApiKey.value = key
        repo.setCloudSttApiKey(key)
        clearCloudTestStatus()
    }

    fun updateCloudLlmProvider(provider: CloudLlmProvider) {
        repo.update { s -> s.copy(cloudConfig = s.cloudConfig.withLlmProvider(provider)) }
        clearCloudTestStatus()
    }

    fun updateCloudLlmBaseUrl(url: String) {
        repo.update { s ->
            val cfg = s.cloudConfig
            val next = if (cfg.llmProvider == CloudLlmProvider.CUSTOM_OPENAI_COMPAT) {
                cfg.copy(llmBaseUrl = url, customLlmBaseUrl = url)
            } else {
                cfg.copy(llmBaseUrl = url)
            }
            s.copy(cloudConfig = next)
        }
        clearCloudTestStatus()
    }

    fun updateCloudLlmModel(model: String) {
        repo.update { s ->
            val cfg = s.cloudConfig
            val next = if (cfg.llmProvider == CloudLlmProvider.CUSTOM_OPENAI_COMPAT) {
                cfg.copy(llmModel = model, customLlmModel = model)
            } else {
                cfg.copy(llmModel = model)
            }
            s.copy(cloudConfig = next)
        }
        clearCloudTestStatus()
    }

    fun updateCloudLlmApiKey(key: String) {
        _cloudLlmApiKey.value = key
        repo.setCloudLlmApiKey(key)
        clearCloudTestStatus()
    }

    fun updateCloudAutoFallback(enabled: Boolean) {
        repo.update { s -> s.copy(cloudConfig = s.cloudConfig.copy(autoFallbackOffline = enabled)) }
    }

    fun applyCloudPresetGroq() {
        repo.update { s ->
            val next = s.cloudConfig
                .withSttProvider(CloudSttProvider.GROQ_WHISPER)
                .withLlmProvider(CloudLlmProvider.GROQ_LLM)
            s.copy(cloudConfig = next)
        }
        clearCloudTestStatus()
    }

    fun applyCloudPresetOpenAi() {
        repo.update { s ->
            val next = s.cloudConfig
                .withSttProvider(CloudSttProvider.OPENAI_WHISPER)
                .withLlmProvider(CloudLlmProvider.OPENAI_LLM)
            s.copy(cloudConfig = next)
        }
        clearCloudTestStatus()
    }

    fun applyCloudPresetOllama() {
        repo.update { s ->
            val next = s.cloudConfig
                .withSttProvider(CloudSttProvider.USE_LOCAL_STT)
                .withCustomLlm(
                    baseUrl = "http://192.168.1.100:11434/v1",
                    model = "qwen2.5:3b"
                )
            s.copy(cloudConfig = next)
        }
        clearCloudTestStatus()
    }

    fun applyCloudPresetLmStudio() {
        repo.update { s ->
            val next = s.cloudConfig
                .withSttProvider(CloudSttProvider.USE_LOCAL_STT)
                .withCustomLlm(
                    baseUrl = "http://192.168.1.100:1234/v1",
                    model = "local-model"
                )
            s.copy(cloudConfig = next)
        }
        clearCloudTestStatus()
    }

    fun testCloudConnection() {
        cloudTestJob?.cancel()
        val cfg = repo.current.cloudConfig
        val sttLabel = str(localizedCloudSttProviderStageRes(cfg.sttProvider))
        val llmLabel = str(localizedCloudLlmProviderStageRes(cfg.llmProvider))

        cloudTestJob = viewModelScope.launch {
            _cloudTestStatus.value = CloudTestStatus(
                isTesting = true,
                success = null,
                message = str(R.string.cloud_testing)
            )
            try {
                val outcome = runCloudConnectionChecks(
                    cfg = cfg,
                    sttApiKey = repo.getCloudSttApiKey(),
                    llmApiKey = repo.getCloudLlmApiKey(),
                    sttStageLabel = sttLabel,
                    llmStageLabel = llmLabel,
                    runSttProbe = { baseUrl, apiKey, model ->
                        OpenAiCompatibleClient.transcribeSamples(
                            baseUrl = baseUrl,
                            apiKey = apiKey,
                            model = model,
                            samples = FloatArray(VoiceRecorder.SAMPLE_RATE / 4),
                            sampleRate = VoiceRecorder.SAMPLE_RATE,
                            language = repo.current.language
                        )
                    },
                    runLlmProbe = { baseUrl, apiKey, model ->
                        OpenAiCompatibleClient.polishText(
                            baseUrl = baseUrl,
                            apiKey = apiKey,
                            model = model,
                            systemPrompt = "Reply with OK.",
                            userPrompt = "ping"
                        )
                    }
                )

                _cloudTestStatus.value = when (outcome) {
                    is CloudConnectionCheckOutcome.MissingConfig -> CloudTestStatus(
                        isTesting = false,
                        success = false,
                        message = str(R.string.cloud_test_missing_config)
                    )

                    is CloudConnectionCheckOutcome.ValidationFailed -> {
                        val reason = when (val err = outcome.error) {
                            is CloudStageValidationError.UrlRequired -> str(
                                if (err.isStt) R.string.err_cloud_stt_url_required else R.string.err_cloud_llm_url_required
                            )
                            is CloudStageValidationError.HttpsRequired -> str(
                                R.string.cloud_https_required,
                                err.stageLabel
                            )
                            is CloudStageValidationError.ModelRequired -> str(
                                if (err.isStt) R.string.err_cloud_stt_model_required else R.string.err_cloud_llm_model_required
                            )
                            is CloudStageValidationError.ApiKeyRequired -> str(
                                R.string.cloud_key_required,
                                err.stageLabel
                            )
                        }
                        CloudTestStatus(
                            isTesting = false,
                            success = false,
                            message = str(R.string.cloud_test_failed, reason)
                        )
                    }

                    is CloudConnectionCheckOutcome.StageFailed -> {
                        val detail = outcome.detail?.takeIf { it.isNotBlank() } ?: str(R.string.err_unknown)
                        CloudTestStatus(
                            isTesting = false,
                            success = false,
                            message = str(R.string.cloud_test_failed, "${outcome.stageLabel}: $detail")
                        )
                    }

                    is CloudConnectionCheckOutcome.Success -> CloudTestStatus(
                        isTesting = false,
                        success = true,
                        message = str(R.string.cloud_test_ok, outcome.verifiedStages.joinToString(" + "))
                    )
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    private fun clearCloudTestStatus() {
        cloudTestJob?.cancel()
        cloudTestJob = null
        if (_cloudTestStatus.value.isTesting || _cloudTestStatus.value.message != null) {
            _cloudTestStatus.value = CloudTestStatus()
        }
    }

    // Runtime & Overlay Settings
    fun updateCpuThreads(threads: Int) {
        repo.update { it.copy(cpuThreads = threads.coerceIn(2, 6)) }
    }

    fun updateDynamicAudioCtx(enabled: Boolean) {
        repo.update { it.copy(dynamicAudioCtx = enabled) }
    }

    fun updateUseLlm(enabled: Boolean) {
        repo.update { it.copy(useLlmCleanup = enabled) }
    }

    fun updateKeepInRam(enabled: Boolean) {
        repo.update { it.copy(keepModelsInRam = enabled) }
    }

    fun updateAutoCopy(enabled: Boolean) {
        repo.update { it.copy(autoCopyResult = enabled) }
    }

    fun updateAutoInsert(enabled: Boolean) {
        repo.update { it.copy(autoInsertResult = enabled) }
    }

    fun updateBubbleScale(scale: Float) {
        repo.update { it.copy(bubbleScale = scale.coerceIn(0.7f, 1.15f)) }
    }

    fun updateBubbleOpacity(opacity: Float) {
        repo.update { it.copy(bubbleOpacity = opacity.coerceIn(0.45f, 1.0f)) }
    }

    fun updateAutoShrinkBubble(enabled: Boolean) {
        repo.update { it.copy(autoShrinkBubble = enabled) }
    }

    fun updateShowOnlyInTextFields(enabled: Boolean) {
        repo.update { it.copy(showOnlyInTextFields = enabled) }
    }

    fun preloadModels() {
        pipeline.preloadModels { rawStatus ->
            val localized = when (rawStatus) {
                "Loading speech model..." -> str(R.string.status_loading_model)
                "Warming up editor cache..." -> str(R.string.overlay_warming_cache)
                "Models ready" -> str(R.string.overlay_models_ready)
                else -> rawStatus
            }
            notify(localized)
        }
    }

    fun unloadModels() {
        pipeline.unloadModels()
        notify(str(R.string.toast_models_unloaded))
    }

    // History
    fun deleteHistoryEntry(id: String) {
        repo.deleteHistoryEntry(id)
    }

    fun clearAllHistory() {
        repo.update { it.copy(history = emptyList()) }
    }

    fun addSampleToStyle(text: String) {
        repo.addPersonalSample(text)
        notify(str(R.string.toast_saved_to_style))
    }

    fun copyText(text: String) {
        pipeline.copyToClipboard(text)
        notify(str(R.string.toast_copied))
    }

    fun isModelDownloaded(spec: LocalModelSpec): Boolean = ModelCatalog.isDownloaded(app, spec)

    override fun onCleared() {
        super.onCleared()
        cloudTestJob?.cancel()
        cancelVoiceEnrollmentIfRecording()
        audioPreview.stop()
    }

    private fun notify(msg: String) {
        _toastEvents.tryEmit(msg)
    }
}
