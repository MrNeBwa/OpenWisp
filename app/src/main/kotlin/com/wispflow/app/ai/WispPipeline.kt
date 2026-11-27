package com.wispflow.app.ai

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import com.wispflow.app.ai.cloud.OpenAiCompatibleClient
import com.wispflow.app.ai.stt.LiveSystemSpeechEngine
import com.wispflow.app.audio.AudioDiagnostics
import com.wispflow.app.audio.AudioEnhanceConfig
import com.wispflow.app.audio.NeuralVadTrimmer
import com.wispflow.app.audio.SherpaSpeechDenoiser
import com.wispflow.app.audio.VoiceRecorder
import com.wispflow.app.data.AppSettings
import com.wispflow.app.data.DeviceCapabilities
import com.wispflow.app.data.DictationEntry
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.data.NoiseShieldMode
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
import java.io.IOException

sealed interface PipelineState {
    data object Idle : PipelineState
    data class Recording(
        val isLiveSystem: Boolean = false,
        val pushToTalk: Boolean = false,
        val partialText: String = ""
    ) : PipelineState

    data class Transcribing(val status: String = "Transcribing...") : PipelineState

    data class Polishing(
        val rawText: String,
        val streamingText: String = "",
        val status: String = "Polishing..."
    ) : PipelineState

    data class SetupRequired(
        val recommendedModelId: String,
        val reason: String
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
        val autoCopied: Boolean,
        val modeTag: String = "Local",
        val usedOfflineFallback: Boolean = false,
        val audioDiagnostics: AudioDiagnostics? = null
    ) : PipelineState {
        val totalProcessingMs: Long get() = sttMs + llmMs
    }

    data class Error(val message: String) : PipelineState
}

class WispPipeline(
    private val context: Context,
    private val settingsRepo: SettingsRepository,
    private val onBeforeStartRecording: () -> Unit = {}
) {
    companion object {
        private const val TAG = "WispPipeline"

        internal fun shouldUseNeuralShield(settings: AppSettings, runAudioShield: Boolean): Boolean {
            return runAudioShield && settings.noiseSuppression && settings.noiseShieldMode != NoiseShieldMode.OFF
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val recorder = VoiceRecorder()
    private val liveSystemSpeech = LiveSystemSpeechEngine(context)
    private val deviceProfile by lazy { DeviceCapabilities.inspect(context) }

    private var activeJob: Job? = null
    private var warmupJob: Job? = null
    private var recordingStartedAtMs: Long = 0L
    private var usingLiveSystem: Boolean = false
    private var activePlan: ExecutionPlan.Execute? = null

    private val _state = MutableStateFlow<PipelineState>(PipelineState.Idle)
    val state: StateFlow<PipelineState> = _state.asStateFlow()

    val amplitude: StateFlow<Float>
        get() = if (usingLiveSystem) liveSystemSpeech.amplitude else recorder.amplitude

    val elapsedMs: StateFlow<Long>
        get() = if (usingLiveSystem) liveSystemSpeech.elapsedMs else recorder.elapsedMs

    val spectrumBands: StateFlow<FloatArray> = recorder.spectrumBands

    private val _lastAudioPair = MutableStateFlow<Pair<FloatArray, FloatArray>?>(null)
    val lastAudioPair: StateFlow<Pair<FloatArray, FloatArray>?> = _lastAudioPair.asStateFlow()

    private val _lastDiagnostics = MutableStateFlow<AudioDiagnostics?>(null)
    val lastDiagnostics: StateFlow<AudioDiagnostics?> = _lastDiagnostics.asStateFlow()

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
        val llmModel = ModelCatalog.resolveLlmFile(context, settings)

        val plan = DictationRouter.planExecution(
            settings = settings,
            hasLocalStt = sttModel != null,
            hasLocalLlm = llmModel != null,
            recommendedSttModelId = deviceProfile.recommendedSttId,
            hasSttApiKey = settingsRepo.getCloudSttApiKey().isNotBlank(),
            hasLlmApiKey = settingsRepo.getCloudLlmApiKey().isNotBlank()
        )

        when (plan) {
            is ExecutionPlan.RequireLocalModelSetup -> {
                usingLiveSystem = false
                activePlan = null
                _state.value = PipelineState.SetupRequired(
                    recommendedModelId = plan.recommendedModelId,
                    reason = plan.reason
                )
                return false
            }

            is ExecutionPlan.Error -> {
                usingLiveSystem = false
                activePlan = null
                _state.value = PipelineState.Error(plan.message)
                return false
            }

            is ExecutionPlan.Execute -> {
                onBeforeStartRecording()
                activePlan = plan
                recordingStartedAtMs = System.currentTimeMillis()
                return startExecutionPlan(plan, settings, sttModel, pushToTalk)
            }
        }
    }

    fun updateLiveRecordingLanguage(language: String) {
        val current = _state.value
        if (current is PipelineState.Recording && current.isLiveSystem) {
            liveSystemSpeech.updateLanguage(language)
        }
    }

    private fun startExecutionPlan(
        plan: ExecutionPlan.Execute,
        settings: AppSettings,
        sttModel: ResolvedSttModel?,
        pushToTalk: Boolean
    ): Boolean {
        _lastAudioPair.value = null
        _lastDiagnostics.value = null

        if (plan.sttRoute is SttRoute.LiveSystem) {
            usingLiveSystem = true
            _state.value = PipelineState.Recording(
                isLiveSystem = true,
                pushToTalk = pushToTalk
            )
            if (plan.llmRoute is LlmRoute.LocalEngine && settings.keepModelsInRam && warmupJob?.isActive != true) {
                warmupJob = scope.launch(Dispatchers.IO) {
                    ensureLlmLoadedAndWarmupKv(settings, settings.activeProfile())
                }
            }
            liveSystemSpeech.start(
                language = settings.language,
                onPartial = { partial ->
                    val cur = _state.value
                    if (cur is PipelineState.Recording && cur.isLiveSystem) {
                        _state.value = cur.copy(partialText = partial)
                    }
                },
                onFinished = { text, err ->
                    val duration = System.currentTimeMillis() - recordingStartedAtMs
                    if (err != null || text.isNullOrBlank()) {
                        _state.value = PipelineState.Error(err ?: "No speech detected")
                    } else {
                        launchPolishStage(
                            rawText = text,
                            durationMs = duration,
                            sttMs = 0L,
                            sttTag = "Live System",
                            plan = plan,
                            usedOfflineFallback = false,
                            profileOverride = null
                        )
                    }
                }
            )
            return true
        }

        usingLiveSystem = false
        val enhanceConfig = AudioEnhanceConfig(
            noiseSuppression = settings.noiseSuppression,
            boostLevel = settings.voiceBoostLevel,
            noiseShieldMode = settings.noiseShieldMode
        )
        val started = recorder.start(enhanceConfig)
        if (!started) {
            _state.value = PipelineState.Error("Microphone permission required")
            return false
        }
        _state.value = PipelineState.Recording(
            isLiveSystem = false,
            pushToTalk = pushToTalk
        )

        if (warmupJob?.isActive != true) {
            val localSttForWarmup = sttModel?.takeIf { plan.sttRoute is SttRoute.LocalEngine }
            val needLocalLlmWarmup = plan.llmRoute is LlmRoute.LocalEngine && settings.keepModelsInRam
            if (localSttForWarmup != null || needLocalLlmWarmup) {
                warmupJob = scope.launch(Dispatchers.IO) {
                    if (localSttForWarmup != null) {
                        ensureSttLoaded(localSttForWarmup, settings.cpuThreads, settings.language)
                    }
                    if (needLocalLlmWarmup) {
                        ensureLlmLoadedAndWarmupKv(settings, settings.activeProfile())
                    }
                }
            }
        }
        return true
    }

    fun stopRecordingAndProcess() {
        val current = _state.value
        if (current !is PipelineState.Recording) return

        if (current.isLiveSystem) {
            _state.value = PipelineState.Transcribing("Finishing...")
            liveSystemSpeech.stopAndFinish()
            return
        }

        val rawSamples = recorder.stopRaw()
        if (rawSamples.size < VoiceRecorder.SAMPLE_RATE / 4) {
            _state.value = PipelineState.Idle
            return
        }

        val settings = settingsRepo.current
        val localSttModel = ModelCatalog.resolveSttModel(context, settings)
        val localLlmFile = ModelCatalog.resolveLlmFile(context, settings)
        val initialPlan = activePlan ?: when (
            val resolved = DictationRouter.planExecution(
                settings = settings,
                hasLocalStt = localSttModel != null,
                hasLocalLlm = localLlmFile != null,
                recommendedSttModelId = deviceProfile.recommendedSttId,
                hasSttApiKey = settingsRepo.getCloudSttApiKey().isNotBlank(),
                hasLlmApiKey = settingsRepo.getCloudLlmApiKey().isNotBlank()
            )
        ) {
            is ExecutionPlan.Execute -> resolved
            is ExecutionPlan.RequireLocalModelSetup -> {
                _state.value = PipelineState.SetupRequired(resolved.recommendedModelId, resolved.reason)
                return
            }
            is ExecutionPlan.Error -> {
                _state.value = PipelineState.Error(resolved.message)
                return
            }
        }

        _state.value = PipelineState.Transcribing("Cleaning audio...")

        activeJob = scope.launch {
            try {
                val enhanceConfig = AudioEnhanceConfig(
                    noiseSuppression = settings.noiseSuppression,
                    boostLevel = settings.voiceBoostLevel,
                    noiseShieldMode = settings.noiseShieldMode
                )
                val useNeuralShield = shouldUseNeuralShield(settings, initialPlan.runAudioShield)
                val denoiser = if (useNeuralShield) {
                    SherpaSpeechDenoiser.backendFor(
                        context = context,
                        mode = settings.noiseShieldMode,
                        selectedDenoiserModelId = settings.selectedDenoiserModelId,
                        threads = settings.cpuThreads.coerceIn(1, 4)
                    )
                } else {
                    null
                }
                val vad = if (useNeuralShield) {
                    NeuralVadTrimmer.backendFor(context)
                } else {
                    null
                }

                val audio = recorder.enhanceCaptured(
                    rawSamples = rawSamples,
                    config = enhanceConfig,
                    denoiser = denoiser,
                    vad = vad
                )
                _lastDiagnostics.value = audio.diagnostics
                _lastAudioPair.value = audio.rawSamples to audio.enhancedSamples

                if (!audio.diagnostics.speechDetected || audio.enhancedSamples.isEmpty()) {
                    _state.value = PipelineState.Error("No speech detected in background noise")
                    return@launch
                }

                var effectivePlan = initialPlan
                var usedOfflineFallback = false

                val sttOutcome: SttOutcome = when (val sttRoute = initialPlan.sttRoute) {
                    is SttRoute.LocalEngine -> {
                        if (localSttModel == null) {
                            _state.value = PipelineState.SetupRequired(
                                recommendedModelId = deviceProfile.recommendedSttId,
                                reason = "Download an offline speech model to dictate privately."
                            )
                            return@launch
                        }
                        runLocalStt(localSttModel, settings, audio.enhancedSamples)
                            ?: return@launch
                    }

                    is SttRoute.CloudApi -> {
                        if (!initialPlan.allowNetwork) {
                            _state.value = PipelineState.Error("Network calls are disabled in current mode")
                            return@launch
                        }
                        _state.value = PipelineState.Transcribing("Cloud STT...")
                        val t0 = System.currentTimeMillis()
                        val initialPrompt = PromptBuilder.buildSttInitialPrompt(settings)
                        val cloudRes = OpenAiCompatibleClient.transcribeSamples(
                            baseUrl = sttRoute.baseUrl,
                            apiKey = settingsRepo.getCloudSttApiKey(),
                            model = sttRoute.model,
                            samples = audio.enhancedSamples,
                            sampleRate = VoiceRecorder.SAMPLE_RATE,
                            language = settings.language,
                            prompt = initialPrompt
                        )
                        if (cloudRes.isSuccess) {
                            SttOutcome(
                                rawText = cloudRes.getOrThrow(),
                                sttMs = System.currentTimeMillis() - t0,
                                sttTag = sttRoute.provider.shortLabel
                            )
                        } else {
                            val cause = cloudRes.exceptionOrNull() ?: IOException("Cloud STT failed")
                            Log.w(TAG, "Cloud STT failed: ${cause.message}")
                            when (
                                val fallback = DictationRouter.resolveCloudFallback(
                                    settings = settings,
                                    failedStage = CloudFailureStage.STT,
                                    cause = cause,
                                    hasLocalStt = localSttModel != null,
                                    hasLocalLlm = localLlmFile != null
                                )
                            ) {
                                is ExecutionPlan.Execute -> {
                                    usedOfflineFallback = true
                                    effectivePlan = fallback
                                    if (localSttModel == null) {
                                        _state.value = PipelineState.Error("No local STT model for offline fallback")
                                        return@launch
                                    }
                                    runLocalStt(localSttModel, settings, audio.enhancedSamples)
                                        ?: return@launch
                                }

                                is ExecutionPlan.Error -> {
                                    _state.value = PipelineState.Error(fallback.message)
                                    return@launch
                                }

                                is ExecutionPlan.RequireLocalModelSetup -> {
                                    _state.value = PipelineState.SetupRequired(
                                        recommendedModelId = fallback.recommendedModelId,
                                        reason = fallback.reason
                                    )
                                    return@launch
                                }
                            }
                        }
                    }

                    is SttRoute.LiveSystem -> {
                        _state.value = PipelineState.Error("Invalid STT route for audio buffer")
                        return@launch
                    }
                }

                if (sttOutcome.rawText.isBlank()) {
                    _state.value = PipelineState.Error("No speech detected")
                    return@launch
                }

                runPolishInternal(
                    rawText = sttOutcome.rawText,
                    durationMs = audio.durationMs,
                    sttMs = sttOutcome.sttMs,
                    sttTag = sttOutcome.sttTag,
                    plan = effectivePlan,
                    usedOfflineFallback = usedOfflineFallback,
                    profileOverride = null,
                    audioDiagnostics = audio.diagnostics
                )
            } catch (_: CancellationException) {
                _state.value = PipelineState.Idle
            } catch (e: Exception) {
                _state.value = PipelineState.Error(e.message ?: "Speech processing failed")
            }
        }
    }

    private data class SttOutcome(
        val rawText: String,
        val sttMs: Long,
        val sttTag: String
    )

    private suspend fun runLocalStt(
        sttModel: ResolvedSttModel,
        settings: AppSettings,
        samples: FloatArray
    ): SttOutcome? {
        _state.value = PipelineState.Transcribing("Loading model...")
        val loaded = ensureSttLoaded(sttModel, settings.cpuThreads, settings.language)
        if (!loaded) {
            _state.value = PipelineState.Error("Failed to load local speech model")
            return null
        }

        _state.value = PipelineState.Transcribing("Transcribing...")
        val (rawText, sttMs, sttTag) = when (sttModel) {
            is ResolvedSttModel.SherpaDir -> {
                val txt = SherpaSttEngine.transcribe(samples)
                Triple(txt, SherpaSttEngine.lastElapsedMs, "ONNX")
            }

            is ResolvedSttModel.WhisperFile -> {
                val initialPrompt = PromptBuilder.buildSttInitialPrompt(settings)
                val txt = WhisperEngine.transcribe(
                    samples = samples,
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
        return SttOutcome(rawText = rawText, sttMs = sttMs, sttTag = sttTag)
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
                contextSize = deviceProfile.recommendedContextSize,
                threads = settings.cpuThreads,
                useGpu = false,
                quantizeKvCache = true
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
        val settings = settingsRepo.current
        val profile = settings.profiles.firstOrNull { it.id == profileId }
            ?: settings.activeProfile()
        val plan = resolveManualPolishPlan(settings) ?: return
        launchPolishStage(
            rawText = rawText,
            durationMs = 0L,
            sttMs = 0L,
            sttTag = "",
            plan = plan,
            usedOfflineFallback = false,
            profileOverride = profile
        )
    }

    fun processManualText(rawText: String, profileOverride: StyleProfile? = null) {
        if (rawText.isBlank()) return
        cancelInternal()
        val settings = settingsRepo.current
        val plan = resolveManualPolishPlan(settings) ?: return
        launchPolishStage(
            rawText = rawText,
            durationMs = 0L,
            sttMs = 0L,
            sttTag = "",
            plan = plan,
            usedOfflineFallback = false,
            profileOverride = profileOverride
        )
    }

    private fun resolveManualPolishPlan(settings: AppSettings): ExecutionPlan.Execute? {
        val localLlm = ModelCatalog.resolveLlmFile(context, settings)
        return when (
            val plan = DictationRouter.planManualPolish(
                settings = settings,
                hasLocalLlm = localLlm != null,
                hasLlmApiKey = settingsRepo.getCloudLlmApiKey().isNotBlank()
            )
        ) {
            is ExecutionPlan.Execute -> plan
            is ExecutionPlan.Error -> {
                _state.value = PipelineState.Error(plan.message)
                null
            }
            is ExecutionPlan.RequireLocalModelSetup -> {
                _state.value = PipelineState.SetupRequired(plan.recommendedModelId, plan.reason)
                null
            }
        }
    }

    private fun launchPolishStage(
        rawText: String,
        durationMs: Long,
        sttMs: Long,
        sttTag: String,
        plan: ExecutionPlan.Execute,
        usedOfflineFallback: Boolean,
        profileOverride: StyleProfile?,
        audioDiagnostics: AudioDiagnostics? = null
    ) {
        activeJob = scope.launch {
            try {
                runPolishInternal(
                    rawText = rawText,
                    durationMs = durationMs,
                    sttMs = sttMs,
                    sttTag = sttTag,
                    plan = plan,
                    usedOfflineFallback = usedOfflineFallback,
                    profileOverride = profileOverride,
                    audioDiagnostics = audioDiagnostics
                )
            } catch (_: CancellationException) {
                _state.value = PipelineState.Idle
            } catch (e: Exception) {
                _state.value = PipelineState.Error(e.message ?: "Processing error")
            }
        }
    }

    private suspend fun runPolishInternal(
        rawText: String,
        durationMs: Long,
        sttMs: Long,
        sttTag: String,
        plan: ExecutionPlan.Execute,
        usedOfflineFallback: Boolean,
        profileOverride: StyleProfile?,
        audioDiagnostics: AudioDiagnostics? = null
    ) {
        val settings = settingsRepo.current
        val profile = profileOverride ?: settings.activeProfile()

        var effectiveFallback = usedOfflineFallback
        var usedLlm = false
        var llmMs = 0L
        var llmTag = ""

        val polished: String = when (val llmRoute = plan.llmRoute) {
            is LlmRoute.RuleBasedOnly -> {
                RuleBasedCleaner.clean(rawText, profile, settings.styleTraits)
            }

            is LlmRoute.LocalEngine -> {
                val (text, elapsed, didUseLlm) = runLocalLlmPolish(rawText, profile, settings)
                llmMs = elapsed
                usedLlm = didUseLlm
                if (didUseLlm) llmTag = "LLM"
                text
            }

            is LlmRoute.CloudApi -> {
                if (!plan.allowNetwork) {
                    RuleBasedCleaner.clean(rawText, profile, settings.styleTraits)
                } else {
                    _state.value = PipelineState.Polishing(
                        rawText = rawText,
                        status = "Cloud polishing..."
                    )
                    val sysPrompt = PromptBuilder.buildSystemPromptOnly(profile, settings)
                    val userPrompt = "<speech>${rawText.trim()}</speech>"
                    val t0 = System.currentTimeMillis()
                    val cloudRes = OpenAiCompatibleClient.polishText(
                        baseUrl = llmRoute.baseUrl,
                        apiKey = settingsRepo.getCloudLlmApiKey(),
                        model = llmRoute.model,
                        systemPrompt = sysPrompt,
                        userPrompt = userPrompt
                    )
                    if (cloudRes.isSuccess) {
                        llmMs = System.currentTimeMillis() - t0
                        usedLlm = true
                        llmTag = llmRoute.provider.shortLabel
                        val cleaned = PromptBuilder.cleanLlmOutput(cloudRes.getOrThrow(), profile, settings)
                        cleaned.ifBlank { RuleBasedCleaner.clean(rawText, profile, settings.styleTraits) }
                    } else {
                        val cause = cloudRes.exceptionOrNull() ?: IOException("Cloud LLM failed")
                        Log.w(TAG, "Cloud LLM failed: ${cause.message}")
                        val hasLocalLlm = ModelCatalog.resolveLlmFile(context, settings) != null
                        val hasLocalStt = ModelCatalog.resolveSttModel(context, settings) != null
                        when (
                            val fallback = DictationRouter.resolveCloudFallback(
                                settings = settings,
                                failedStage = CloudFailureStage.LLM,
                                cause = cause,
                                hasLocalStt = hasLocalStt,
                                hasLocalLlm = hasLocalLlm
                            )
                        ) {
                            is ExecutionPlan.Execute -> {
                                effectiveFallback = true
                                if (fallback.llmRoute is LlmRoute.LocalEngine) {
                                    val (text, elapsed, didUseLlm) = runLocalLlmPolish(rawText, profile, settings)
                                    llmMs = elapsed
                                    usedLlm = didUseLlm
                                    if (didUseLlm) llmTag = "LLM"
                                    text
                                } else {
                                    RuleBasedCleaner.clean(rawText, profile, settings.styleTraits)
                                }
                            }

                            is ExecutionPlan.Error -> {
                                _state.value = PipelineState.Error(fallback.message)
                                return
                            }

                            is ExecutionPlan.RequireLocalModelSetup -> {
                                RuleBasedCleaner.clean(rawText, profile, settings.styleTraits)
                            }
                        }
                    }
                }
            }
        }

        val finalModeTag = if (effectiveFallback) "Offline fallback" else plan.modeTag
        val totalMs = sttMs + llmMs
        val backendSummary = listOfNotNull(
            sttTag.ifBlank { null },
            if (usedLlm) llmTag.ifBlank { "LLM" } else null
        ).joinToString(" + ").ifBlank { finalModeTag }

        settingsRepo.addHistoryEntry(
            DictationEntry(
                rawText = rawText,
                polishedText = polished,
                profileId = profile.id,
                profileName = profile.name,
                durationMs = durationMs,
                processingMs = totalMs,
                usedLlm = usedLlm,
                modeTag = finalModeTag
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
            autoCopied = copied,
            modeTag = finalModeTag,
            usedOfflineFallback = effectiveFallback,
            audioDiagnostics = audioDiagnostics
        )
    }

    private suspend fun runLocalLlmPolish(
        rawText: String,
        profile: StyleProfile,
        settings: AppSettings
    ): Triple<String, Long, Boolean> {
        val llmResolved = ModelCatalog.resolveLlmFile(context, settings)
            ?: return Triple(RuleBasedCleaner.clean(rawText, profile, settings.styleTraits), 0L, false)

        val (llmFile, isQwen3) = llmResolved
        if (LlamaEngine.loadedModelPath != llmFile.absolutePath || !LlamaEngine.isLoaded()) {
            _state.value = PipelineState.Polishing(
                rawText = rawText,
                status = "Loading editor..."
            )
            val loaded = LlamaEngine.loadModel(
                modelPath = llmFile.absolutePath,
                contextSize = deviceProfile.recommendedContextSize,
                threads = settings.cpuThreads,
                useGpu = false,
                quantizeKvCache = true
            )
            if (loaded) {
                _llmLoadedName.value = llmFile.nameWithoutExtension
                _llmBackend.value = "CPU"
            }
        }

        if (!LlamaEngine.isLoaded()) {
            return Triple(RuleBasedCleaner.clean(rawText, profile, settings.styleTraits), 0L, false)
        }

        _state.value = PipelineState.Polishing(
            rawText = rawText,
            streamingText = "",
            status = "Polishing..."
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
                    status = "Polishing..."
                )
            }
        )
        val llmMs = LlamaEngine.lastElapsedMs()
        Log.i(TAG, "LLM finished in ${llmMs}ms")

        if (!settings.keepModelsInRam) {
            LlamaEngine.release()
            _llmLoadedName.value = null
            _llmBackend.value = ""
        }

        val cleaned = PromptBuilder.cleanLlmOutput(generated, profile, settings)
        val finalText = cleaned.ifBlank { RuleBasedCleaner.clean(rawText, profile, settings.styleTraits) }
        return Triple(finalText, llmMs, true)
    }

    fun copyToClipboard(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("OpenWisp", text))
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
        val st = _state.value
        if (st is PipelineState.Result || st is PipelineState.Error || st is PipelineState.SetupRequired) {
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
                onStatus("Loading speech model...")
                ensureSttLoaded(stt, settings.cpuThreads, settings.language)
            }
            if (settings.useLlmCleanup) {
                onStatus("Warming up editor cache...")
                ensureLlmLoadedAndWarmupKv(settings, settings.activeProfile())
            }
            onStatus("Models ready")
        }
    }

    fun unloadModels() {
        scope.launch(Dispatchers.IO) {
            WhisperEngine.release()
            SherpaSttEngine.release()
            LlamaEngine.release()
            SherpaSpeechDenoiser.release()
            NeuralVadTrimmer.release()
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
        activePlan = null
        if (recorder.isRecording) recorder.cancel()
        liveSystemSpeech.cancel()
        WhisperEngine.cancel()
        if (cancelWarmup || wasActive) {
            LlamaEngine.cancel()
        }
    }
}
