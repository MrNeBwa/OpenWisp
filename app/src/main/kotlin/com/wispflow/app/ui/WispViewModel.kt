package com.wispflow.app.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wispflow.app.WispApplication
import com.wispflow.app.ai.DownloadTaskState
import com.wispflow.app.ai.PipelineState
import com.wispflow.app.data.AppSettings
import com.wispflow.app.data.BubbleTheme
import com.wispflow.app.data.CleanupStrength
import com.wispflow.app.data.EmojiMode
import com.wispflow.app.data.LocalModelSpec
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.data.ModelKind
import com.wispflow.app.data.StyleAnalysisSummary
import com.wispflow.app.data.StyleAnalyzer
import com.wispflow.app.data.StyleProfile
import com.wispflow.app.data.VoiceBoostLevel
import com.wispflow.app.overlay.OverlayService
import com.wispflow.app.overlay.WispAccessibilityService
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PermissionStatus(
    val hasMic: Boolean = false,
    val hasOverlay: Boolean = false,
    val hasAccessibility: Boolean = false
)

class WispViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WispApplication
    private val repo = app.settingsRepository
    private val downloader = app.modelDownloader
    val pipeline = app.pipeline

    val settings: StateFlow<AppSettings> = repo.settings
    val pipelineState: StateFlow<PipelineState> = pipeline.state
    val downloads: StateFlow<Map<String, DownloadTaskState>> = downloader.downloads
    val isOverlayRunning: StateFlow<Boolean> = OverlayService.isRunning
    val sttLoadedName: StateFlow<String?> = pipeline.sttLoadedName
    val sttBackend: StateFlow<String> = pipeline.sttBackend
    val llmLoadedName: StateFlow<String?> = pipeline.llmLoadedName
    val llmBackend: StateFlow<String> = pipeline.llmBackend

    private val _permissions = MutableStateFlow(readPermissions())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _modelsRefreshTick = MutableStateFlow(0)
    val modelsRefreshTick: StateFlow<Int> = _modelsRefreshTick.asStateFlow()

    private val _lastAnalysis = MutableStateFlow<StyleAnalysisSummary?>(null)
    val lastAnalysis: StateFlow<StyleAnalysisSummary?> = _lastAnalysis.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    fun refreshPermissions() {
        _permissions.value = readPermissions()
        _modelsRefreshTick.value++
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
            notify("Нужны разрешения на микрофон и показ поверх окон")
        }
    }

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
            shortName = shortName.trim().ifEmpty { trimmedName.take(8) },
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
        notify("Режим «${profile.name}» добавлен")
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
            notify("Добавь хотя бы одну фразу от 4 символов")
            return
        }
        repo.update { s ->
            val merged = (parsed + s.personalSamples).distinctBy { it.lowercase() }.take(30)
            s.copy(personalSamples = merged)
        }
        notify("Добавлено образцов: ${parsed.size}")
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
            notify("Привычки обновлены по образцам")
        } else {
            notify("Сначала добавь 3–5 своих сообщений")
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

    fun downloadModel(spec: LocalModelSpec) {
        downloader.startDownload(spec) {
            _modelsRefreshTick.value++
            selectModel(spec)
            notify("Модель «${spec.name}» загружена")
        }
    }

    fun cancelDownload(spec: LocalModelSpec) {
        downloader.cancelDownload(spec.id)
    }

    fun deleteModel(spec: LocalModelSpec) {
        downloader.deleteModel(spec)
        _modelsRefreshTick.value++
        notify("Файл модели удалён")
    }

    fun selectModel(spec: LocalModelSpec) {
        repo.update { s ->
            when (spec.kind) {
                ModelKind.STT -> s.copy(selectedSttModelId = spec.id, customSttPath = null)
                ModelKind.LLM -> s.copy(selectedLlmModelId = spec.id, customLlmPath = null)
                ModelKind.DENOISER -> s
            }
        }
        _modelsRefreshTick.value++
    }

    fun importCustomModel(uri: Uri, kind: ModelKind) {
        if (kind == ModelKind.DENOISER) return
        viewModelScope.launch {
            try {
                notify("Копирование файла модели...")
                val prefix = if (kind == ModelKind.STT) "stt" else "llm"
                val file = downloader.importModelFromUri(uri, prefix)
                repo.update { s ->
                    when (kind) {
                        ModelKind.STT -> s.copy(customSttPath = file.absolutePath)
                        ModelKind.LLM -> s.copy(customLlmPath = file.absolutePath)
                        ModelKind.DENOISER -> s
                    }
                }
                _modelsRefreshTick.value++
                notify("Импортировано: ${file.name}")
            } catch (e: Exception) {
                notify("Ошибка импорта: ${e.message}")
            }
        }
    }

    fun updateLanguage(lang: String) {
        repo.update { it.copy(language = lang) }
    }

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

    fun updateBubbleTheme(theme: BubbleTheme) {
        repo.update { it.copy(bubbleTheme = theme) }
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

    fun updateNoiseSuppression(enabled: Boolean) {
        repo.update { it.copy(noiseSuppression = enabled) }
    }

    fun updateVoiceBoostLevel(level: VoiceBoostLevel) {
        repo.update { it.copy(voiceBoostLevel = level) }
    }

    fun preloadModels() {
        pipeline.preloadModels { msg -> notify(msg) }
    }

    fun unloadModels() {
        pipeline.unloadModels()
        notify("Память освобождена")
    }

    fun deleteHistoryEntry(id: String) {
        repo.deleteHistoryEntry(id)
    }

    fun addSampleToStyle(text: String) {
        repo.addPersonalSample(text)
        notify("Сохранено в образцы стиля")
    }

    fun copyText(text: String) {
        pipeline.copyToClipboard(text)
        notify("Скопировано")
    }

    fun isModelDownloaded(spec: LocalModelSpec): Boolean = ModelCatalog.isDownloaded(app, spec)

    private fun notify(msg: String) {
        _toastEvents.tryEmit(msg)
    }
}
