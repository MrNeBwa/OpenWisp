package com.wispflow.app.ai

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import com.wispflow.app.audio.AudioEnhanceConfig
import com.wispflow.app.audio.VoiceRecorder
import com.wispflow.app.data.AppSettings
import com.wispflow.app.data.DictationEntry
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.data.ResolvedSttModel
import com.wispflow.app.data.SettingsRepository
import com.wispflow.app.data.StyleProfile
import com.wispflow.app.overlay.WispAccessibilityService
import com.wispflow.llama.LlamaEngine
import com.wispflow.whisper.WhisperEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PipelineState {
    data object Idle : PipelineState
    data class Recording(
        val usingSystemFallback: Boolean = false,
        val pushToTalk: Boolean = false,
        val partialText: String = ""
    ) : PipelineState

    data class Transcribing(val status: String = "Распознавание...") : PipelineState

    data class Polishing(
        val rawText: String,
        val streamingText: String = "",
        val status: String = "Редактура..."
    ) : PipelineState

    data class Result(
        val rawText: String,
        val polishedText: String,
        val profile: StyleProfile,
        val durationMs: Long,
        val sttMs: Long,
        val llmMs: Long,
        val backendSummary: String,
        val usedLlm: Boolean,
        val autoInserted: Boolean,
        val autoCopied: Boolean
    ) : PipelineState {
        val totalProcessingMs: Long get() = sttMs + llmMs
    }

    data class Error(val message: String) : PipelineState
}

class WispPipeline(
    private val context: Context,
    private val settingsRepo: SettingsRepository
) {
    companion object {
        private const val TAG = "WispPipeline"
        private const val LLM_CONTEXT_SIZE = 2048
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val recorder = VoiceRecorder()
    private val speechFallback = AndroidSpeechFallback(context)

    private var activeJob: Job? = null
    private var warmupJob: Job? = null
    private var recordingStartedAtMs: Long = 0L
    private var usingSystemFallback: Boolean = false

    private val _state = MutableStateFlow<PipelineState>(PipelineState.Idle)
    val state: StateFlow<PipelineState> = _state.asStateFlow()

    val amplitude: StateFlow<Float>
        get() = if (usingSystemFallback) speechFallback.amplitude else recorder.amplitude

    val elapsedMs: StateFlow<Long>
        get() = recorder.elapsedMs

    private val _sttLoadedName = MutableStateFlow<String?>(null)
    val sttLoadedName: StateFlow<String?> = _sttLoadedName.asStateFlow()

    private val _sttBackend = MutableStateFlow("")
    val sttBackend: StateFlow<String> = _sttBackend.asStateFlow()

    private val _llmLoadedName = MutableStateFlow<String?>(null)
    val llmLoadedName: StateFlow<String?> = _llmLoadedName.asStateFlow()

    private val _llmBackend = MutableStateFlow("")
    val llmBackend: StateFlow<String> = _llmBackend.asStateFlow()

    fun startRecording(pushToTalk: Boolean = false): Boolean {
        if (_state.value is PipelineState.Recording) return true
        cancelInternal(cancelWarmup = false)

        val settings = settingsRepo.current
        val sttModel = ModelCatalog.resolveSttModel(context, settings)
        recordingStartedAtMs = System.currentTimeMillis()

        if (sttModel != null) {
            usingSystemFallback = false
            val enhanceConfig = AudioEnhanceConfig(
                noiseSuppression = settings.noiseSuppression,
                boostLevel = settings.voiceBoostLevel
            )
            val started = recorder.start(enhanceConfig)
            if (!started) {
                _state.value = PipelineState.Error("Нет доступа к микрофону")
                return false
            }
            _state.value = PipelineState.Recording(
                usingSystemFallback = false,
                pushToTalk = pushToTalk
            )
            // Warm up STT + LLM + system-prompt KV cache in parallel while the user speaks.
            // If an identical warmup is already running, let it complete rather than aborting it.
            if (warmupJob?.isActive != true) {
                warmupJob = scope.launch(Dispatchers.IO) {
                    ensureSttLoaded(sttModel, settings.cpuThreads, settings.language)
                    if (settings.useLlmCleanup && settings.keepModelsInRam) {
                        ensureLlmLoadedAndWarmupKv(settings, settings.activeProfile())
                    }
                }
            }
            return true
        } else {
            usingSystemFallback = true
            _state.value = PipelineState.Recording(
                usingSystemFallback = true,
                pushToTalk = pushToTalk
            )
            if (settings.useLlmCleanup && settings.keepModelsInRam && warmupJob?.isActive != true) {
                warmupJob = scope.launch(Dispatchers.IO) {
                    ensureLlmLoadedAndWarmupKv(settings, settings.activeProfile())
                }
            }
            speechFallback.start(
                language = settings.language,
                onPartial = { partial ->
                    val cur = _state.value
                    if (cur is PipelineState.Recording) {
                        _state.value = cur.copy(partialText = partial)
                    }
                },
                onFinished = { text, err ->
                    val duration = System.currentTimeMillis() - recordingStartedAtMs
                    if (err != null || text.isNullOrBlank()) {
                        _state.value = PipelineState.Error(err ?: "Речь не распознана")
                    } else {
                        launchPolishStage(rawText = text, durationMs = duration, sttMs = 0L, sttTag = "System STT", profileOverride = null)
                    }
                }
            )
            return true
        }
    }

    fun stopRecordingAndProcess() {
        val current = _state.value
        if (current !is PipelineState.Recording) return

        if (usingSystemFallback) {
            _state.value = PipelineState.Transcribing("Распознавание...")
            speechFallback.stopAndFinish()
            return
        }

        val audio = recorder.stop()
        if (audio.samples.size < VoiceRecorder.SAMPLE_RATE / 4) {
            _state.value = PipelineState.Idle
            return
        }

        activeJob = scope.launch {
            try {
                val settings = settingsRepo.current
                val sttModel = ModelCatalog.resolveSttModel(context, settings)
                if (sttModel == null) {
                    _state.value = PipelineState.Error("Модель распознавания не найдена")
                    return@launch
                }

                _state.value = PipelineState.Transcribing("Загрузка модели...")
                val loaded = ensureSttLoaded(sttModel, settings.cpuThreads, settings.language)
                if (!loaded) {
                    _state.value = PipelineState.Error("Не удалось загрузить модель распознавания")
                    return@launch
                }

                _state.value = PipelineState.Transcribing("Распознавание...")
                val (rawText, sttMs, sttTag) = when (sttModel) {
                    is ResolvedSttModel.SherpaDir -> {
                        val txt = SherpaSttEngine.transcribe(audio.samples)
                        Triple(txt, SherpaSttEngine.lastElapsedMs, "ONNX")
                    }

                    is ResolvedSttModel.WhisperFile -> {
                        val initialPrompt = PromptBuilder.buildSttInitialPrompt(settings)
                        val txt = WhisperEngine.transcribe(
                            samples = audio.samples,
                            language = settings.language,
                            initialPrompt = initialPrompt,
                            threads = settings.cpuThreads,
                            dynamicAudioCtx = settings.dynamicAudioCtx
                        )
                        Triple(txt, WhisperEngine.lastElapsedMs(), "Whisper")
                    }
                }

                Log.i(TAG, "STT [$sttTag] finished in ${sttMs}ms: ${rawText.length} chars")

                if (!settings.keepModelsInRam) {
                    WhisperEngine.release()
                    SherpaSttEngine.release()
                    _sttLoadedName.value = null
                    _sttBackend.value = ""
                }

                if (rawText.isBlank()) {
                    _state.value = PipelineState.Error("Не удалось разобрать речь")
                    return@launch
                }

                runPolishInternal(
                    rawText = rawText,
                    durationMs = audio.durationMs,
                    sttMs = sttMs,
                    sttTag = sttTag,
                    profileOverride = null
                )
            } catch (_: CancellationException) {
                _state.value = PipelineState.Idle
            } catch (e: Exception) {
                _state.value = PipelineState.Error(e.message ?: "Ошибка обработки речи")
            }
        }
    }

    private suspend fun ensureSttLoaded(
        model: ResolvedSttModel,
        threads: Int,
        language: String = "en"
    ): Boolean {
        return when (model) {
            is ResolvedSttModel.SherpaDir -> {
                if (WhisperEngine.isLoaded()) WhisperEngine.release()
                val ok = SherpaSttEngine.loadModel(model.id, model.engineKind, model.dir, threads, language)
                if (ok) {
                    _sttLoadedName.value = model.displayName
                    _sttBackend.value = "ONNX"
                }
                ok
            }

            is ResolvedSttModel.WhisperFile -> {
                if (SherpaSttEngine.isLoaded()) SherpaSttEngine.release()
                val ok = WhisperEngine.loadModel(model.file.absolutePath, useGpu = false)
                if (ok) {
                    _sttLoadedName.value = model.displayName
                    _sttBackend.value = "Whisper"
                }
                ok
            }
        }
    }

    private suspend fun ensureLlmLoadedAndWarmupKv(settings: AppSettings, profile: StyleProfile): Boolean {
        val llmResolved = ModelCatalog.resolveLlmFile(context, settings) ?: return false
        val (llmFile, _) = llmResolved
        if (LlamaEngine.loadedModelPath != llmFile.absolutePath || !LlamaEngine.isLoaded()) {
            val ok = LlamaEngine.loadModel(
                modelPath = llmFile.absolutePath,
                contextSize = LLM_CONTEXT_SIZE,
                threads = settings.cpuThreads,
                useGpu = false
            )
            if (!ok) return false
            _llmLoadedName.value = llmFile.nameWithoutExtension
            _llmBackend.value = "CPU"
        }
        val sysPrompt = PromptBuilder.buildSystemPromptOnly(profile, settings)
        LlamaEngine.warmupSystemPrompt(sysPrompt)
        return true
    }

    fun restyleExisting(rawText: String, profileId: String) {
        if (rawText.isBlank()) return
        cancelInternal()
        val profile = settingsRepo.current.profiles.firstOrNull { it.id == profileId }
            ?: settingsRepo.current.activeProfile()
        launchPolishStage(rawText = rawText, durationMs = 0L, sttMs = 0L, sttTag = "", profileOverride = profile)
    }

    fun processManualText(rawText: String, profileOverride: StyleProfile? = null) {
        if (rawText.isBlank()) return
        cancelInternal()
        launchPolishStage(rawText = rawText, durationMs = 0L, sttMs = 0L, sttTag = "", profileOverride = profileOverride)
    }

    private fun launchPolishStage(
        rawText: String,
        durationMs: Long,
        sttMs: Long,
        sttTag: String,
        profileOverride: StyleProfile?
    ) {
        activeJob = scope.launch {
            try {
                runPolishInternal(rawText, durationMs, sttMs, sttTag, profileOverride)
            } catch (_: CancellationException) {
                _state.value = PipelineState.Idle
            } catch (e: Exception) {
                _state.value = PipelineState.Error(e.message ?: "Ошибка обработки")
            }
        }
    }

    private suspend fun runPolishInternal(
        rawText: String,
        durationMs: Long,
        sttMs: Long,
        sttTag: String,
        profileOverride: StyleProfile?
    ) {
        val settings = settingsRepo.current
        val profile = profileOverride ?: settings.activeProfile()
        val llmResolved = if (settings.useLlmCleanup) ModelCatalog.resolveLlmFile(context, settings) else null

        var usedLlm = false
        var llmMs = 0L
        val polished: String = if (llmResolved != null) {
            val (llmFile, isQwen3) = llmResolved
            if (LlamaEngine.loadedModelPath != llmFile.absolutePath || !LlamaEngine.isLoaded()) {
                _state.value = PipelineState.Polishing(
                    rawText = rawText,
                    status = "Загрузка редактора..."
                )
                val loaded = LlamaEngine.loadModel(
                    modelPath = llmFile.absolutePath,
                    contextSize = LLM_CONTEXT_SIZE,
                    threads = settings.cpuThreads,
                    useGpu = false
                )
                if (loaded) {
                    _llmLoadedName.value = llmFile.nameWithoutExtension
                    _llmBackend.value = "CPU"
                }
            }

            if (LlamaEngine.isLoaded()) {
                usedLlm = true
                _state.value = PipelineState.Polishing(
                    rawText = rawText,
                    streamingText = "",
                    status = "Редактура..."
                )
                val built = PromptBuilder.buildLlmPrompt(rawText, profile, settings, isQwen3)
                val sb = StringBuilder()
                val maxOutTokens = ((rawText.length * 2) + 96).coerceIn(160, 640)

                val generated = LlamaEngine.generate(
                    systemPrompt = built.systemPrompt,
                    userPrompt = built.userPrompt,
                    assistantPrefill = built.assistantPrefill,
                    maxTokens = maxOutTokens,
                    temperature = 0.2f,
                    topP = 0.9f,
                    repeatPenalty = 1.08f,
                    onDelta = { delta ->
                        sb.append(delta)
                        val live = sb.toString()
                            .replace(Regex("(?s)<think>.*?</think>"), "")
                            .replace("<think>", "")
                            .trimStart()
                        _state.value = PipelineState.Polishing(
                            rawText = rawText,
                            streamingText = live,
                            status = "Редактура..."
                        )
                    }
                )
                llmMs = LlamaEngine.lastElapsedMs()
                Log.i(TAG, "LLM finished in ${llmMs}ms")

                if (!settings.keepModelsInRam) {
                    LlamaEngine.release()
                    _llmLoadedName.value = null
                    _llmBackend.value = ""
                }

                val cleaned = PromptBuilder.cleanLlmOutput(generated, profile, settings)
                cleaned.ifBlank { RuleBasedCleaner.clean(rawText, profile, settings.styleTraits) }
            } else {
                RuleBasedCleaner.clean(rawText, profile, settings.styleTraits)
            }
        } else {
            RuleBasedCleaner.clean(rawText, profile, settings.styleTraits)
        }

        val totalMs = sttMs + llmMs
        val backendSummary = listOfNotNull(
            sttTag.ifBlank { null },
            if (usedLlm) "LLM" else null
        ).joinToString(" + ").ifBlank { "Local" }

        settingsRepo.addHistoryEntry(
            DictationEntry(
                rawText = rawText,
                polishedText = polished,
                profileId = profile.id,
                profileName = profile.name,
                durationMs = durationMs,
                processingMs = totalMs,
                usedLlm = usedLlm
            )
        )

        val (inserted, copied) = withContext(Dispatchers.Main) {
            var didInsert = false
            var didCopy = false
            if (settings.autoInsertResult && WispAccessibilityService.isConnected.value) {
                didInsert = WispAccessibilityService.insertText(polished)
            }
            if (settings.autoCopyResult || !didInsert) {
                copyToClipboard(polished)
                didCopy = true
            }
            didInsert to didCopy
        }

        _state.value = PipelineState.Result(
            rawText = rawText,
            polishedText = polished,
            profile = profile,
            durationMs = durationMs,
            sttMs = sttMs,
            llmMs = llmMs,
            backendSummary = backendSummary,
            usedLlm = usedLlm,
            autoInserted = inserted,
            autoCopied = copied
        )
    }

    fun copyToClipboard(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("WispFlow", text))
    }

    fun insertNow(text: String): Boolean {
        val ok = WispAccessibilityService.insertText(text)
        if (!ok) {
            copyToClipboard(text)
        }
        return ok
    }

    fun cancel() {
        cancelInternal()
        _state.value = PipelineState.Idle
    }

    fun dismissResult() {
        if (_state.value is PipelineState.Result || _state.value is PipelineState.Error) {
            _state.value = PipelineState.Idle
        }
    }

    fun refreshPromptCacheIfLoaded() {
        if (!LlamaEngine.isLoaded()) return
        val settings = settingsRepo.current
        if (!settings.useLlmCleanup) return
        scope.launch(Dispatchers.IO) {
            val sysPrompt = PromptBuilder.buildSystemPromptOnly(settings.activeProfile(), settings)
            LlamaEngine.warmupSystemPrompt(sysPrompt)
        }
    }

    fun preloadModels(onStatus: (String) -> Unit = {}) {
        scope.launch(Dispatchers.IO) {
            val settings = settingsRepo.current
            ModelCatalog.resolveSttModel(context, settings)?.let { stt ->
                onStatus("Загрузка распознавания...")
                ensureSttLoaded(stt, settings.cpuThreads, settings.language)
            }
            if (settings.useLlmCleanup) {
                onStatus("Загрузка и прогрев редактора...")
                ensureLlmLoadedAndWarmupKv(settings, settings.activeProfile())
            }
            onStatus("Модели и кэш готовы")
        }
    }

    fun unloadModels() {
        scope.launch(Dispatchers.IO) {
            WhisperEngine.release()
            SherpaSttEngine.release()
            LlamaEngine.release()
            _sttLoadedName.value = null
            _sttBackend.value = ""
            _llmLoadedName.value = null
            _llmBackend.value = ""
        }
    }

    private fun cancelInternal(cancelWarmup: Boolean = true) {
        if (cancelWarmup) {
            warmupJob?.cancel()
            warmupJob = null
        }
        val wasActive = activeJob?.isActive == true
        activeJob?.cancel()
        activeJob = null
        if (recorder.isRecording) recorder.cancel()
        speechFallback.cancel()
        WhisperEngine.cancel()
        if (cancelWarmup || wasActive) {
            LlamaEngine.cancel()
        }
    }
}
