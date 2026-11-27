package com.wispflow.app.audio

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiser
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserDpdfNetModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserGtcrnModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserVoxLockModelConfig
import com.wispflow.app.data.DenoiserEngineKind
import com.wispflow.app.data.LocalModelSpec
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.data.NoiseShieldMode
import java.io.File

/**
 * 3-tier neural speech denoiser backed by sherpa-onnx:
 * - Tier 1 (Bundled): GTCRN (`assets/models/gtcrn_simple.onnx`)
 * - Tier 2 (Optional): DPDFNet-2 / DPDFNet-4 (heavy non-stationary U-Bahn noise)
 * - Tier 3 (Optional + voiceprint): VoxLock INT8 (target-speaker isolation)
 */
object SherpaSpeechDenoiser {
    private const val TAG = "WispDenoiser"
    private const val GTCRN_ASSET_PATH = "models/gtcrn_simple.onnx"
    private const val DPDFNET_ATTENUATION_LIMIT_DB = 24f
    private const val MIN_VOICE_SAMPLE_BYTES = 45L

    const val LABEL_OFF = "Off"
    const val LABEL_GTCRN = "GTCRN"
    const val LABEL_GTCRN_FALLBACK = "GTCRN (fallback)"
    const val LABEL_DPDFNET_2 = "DPDFNet-2"
    const val LABEL_DPDFNET_4 = "DPDFNet-4"
    const val LABEL_VOXLOCK = "VoxLock"

    private val lock = Any()
    private var cachedKey: DenoiserCacheKey? = null
    private var cachedDenoiser: OfflineSpeechDenoiser? = null

    fun defaultVoiceSampleFile(context: Context): File {
        return File(File(context.filesDir, "voiceprint"), "voice_sample.wav")
    }

    fun resolveEffectiveEngine(
        requestedMode: NoiseShieldMode,
        hasDpdfnet: Boolean,
        hasVoxlock: Boolean,
        hasVoiceSample: Boolean,
        selectedDenoiserModelId: String = "dpdfnet-2"
    ): EffectiveDenoiserPlan {
        return when (requestedMode) {
            NoiseShieldMode.OFF -> EffectiveDenoiserPlan(
                requestedMode = requestedMode,
                effectiveMode = NoiseShieldMode.OFF,
                engineKind = null,
                isFallback = false,
                label = LABEL_OFF
            )

            NoiseShieldMode.BALANCED_GTCRN -> EffectiveDenoiserPlan(
                requestedMode = requestedMode,
                effectiveMode = NoiseShieldMode.BALANCED_GTCRN,
                engineKind = DenoiserEngineKind.GTCRN,
                isFallback = false,
                label = LABEL_GTCRN
            )

            NoiseShieldMode.SUBWAY_DPDFNET -> if (hasDpdfnet) {
                EffectiveDenoiserPlan(
                    requestedMode = requestedMode,
                    effectiveMode = NoiseShieldMode.SUBWAY_DPDFNET,
                    engineKind = DenoiserEngineKind.DPDFNET,
                    isFallback = false,
                    label = dpdfnetLabelFor(selectedDenoiserModelId)
                )
            } else {
                EffectiveDenoiserPlan(
                    requestedMode = requestedMode,
                    effectiveMode = NoiseShieldMode.BALANCED_GTCRN,
                    engineKind = DenoiserEngineKind.GTCRN,
                    isFallback = true,
                    label = LABEL_GTCRN_FALLBACK
                )
            }

            NoiseShieldMode.CROWD_VOXLOCK -> if (hasVoxlock && hasVoiceSample) {
                EffectiveDenoiserPlan(
                    requestedMode = requestedMode,
                    effectiveMode = NoiseShieldMode.CROWD_VOXLOCK,
                    engineKind = DenoiserEngineKind.VOXLOCK,
                    isFallback = false,
                    label = LABEL_VOXLOCK
                )
            } else {
                EffectiveDenoiserPlan(
                    requestedMode = requestedMode,
                    effectiveMode = NoiseShieldMode.BALANCED_GTCRN,
                    engineKind = DenoiserEngineKind.GTCRN,
                    isFallback = true,
                    label = LABEL_GTCRN_FALLBACK
                )
            }
        }
    }

    fun resolvePlan(
        context: Context,
        requestedMode: NoiseShieldMode,
        selectedDenoiserModelId: String = "dpdfnet-2",
        voiceSampleFile: File? = defaultVoiceSampleFile(context)
    ): EffectiveDenoiserPlan {
        val dpdfnetResolved = if (requestedMode == NoiseShieldMode.SUBWAY_DPDFNET) {
            resolveDpdfnetSpecAndFile(context, selectedDenoiserModelId)
        } else {
            null
        }
        val voxlockFiles = if (requestedMode == NoiseShieldMode.CROWD_VOXLOCK) {
            resolveVoxlockFiles(context)
        } else {
            null
        }
        val hasVoiceSample = if (requestedMode == NoiseShieldMode.CROWD_VOXLOCK) {
            isValidVoiceSample(voiceSampleFile)
        } else {
            false
        }
        val effectiveDpdfnetId = dpdfnetResolved?.first?.id ?: selectedDenoiserModelId
        return resolveEffectiveEngine(
            requestedMode = requestedMode,
            hasDpdfnet = dpdfnetResolved != null,
            hasVoxlock = voxlockFiles != null,
            hasVoiceSample = hasVoiceSample,
            selectedDenoiserModelId = effectiveDpdfnetId
        )
    }

    fun backendFor(
        context: Context,
        mode: NoiseShieldMode,
        selectedDenoiserModelId: String = "dpdfnet-2",
        voiceSampleFile: File? = defaultVoiceSampleFile(context),
        threads: Int = 2
    ): NeuralDenoiserBackend? {
        if (mode == NoiseShieldMode.OFF) return null
        val appContext = context.applicationContext ?: context
        return object : NeuralDenoiserBackend {
            override fun denoise(samples: FloatArray, sampleRate: Int): Pair<FloatArray, String> {
                return SherpaSpeechDenoiser.denoise(
                    context = appContext,
                    samples = samples,
                    sampleRate = sampleRate,
                    mode = mode,
                    selectedDenoiserModelId = selectedDenoiserModelId,
                    voiceSampleFile = voiceSampleFile,
                    threads = threads
                )
            }
        }
    }

    fun denoise(
        context: Context,
        samples: FloatArray,
        sampleRate: Int = 16000,
        mode: NoiseShieldMode = NoiseShieldMode.BALANCED_GTCRN,
        selectedDenoiserModelId: String = "dpdfnet-2",
        voiceSampleFile: File? = defaultVoiceSampleFile(context),
        threads: Int = 2
    ): Pair<FloatArray, String> {
        if (mode == NoiseShieldMode.OFF) return samples to LABEL_OFF

        val dpdfnetResolved = if (mode == NoiseShieldMode.SUBWAY_DPDFNET) {
            resolveDpdfnetSpecAndFile(context, selectedDenoiserModelId)
        } else {
            null
        }
        val voxlockFiles = if (mode == NoiseShieldMode.CROWD_VOXLOCK) {
            resolveVoxlockFiles(context)
        } else {
            null
        }
        val validVoiceSample = if (mode == NoiseShieldMode.CROWD_VOXLOCK) {
            voiceSampleFile?.takeIf { isValidVoiceSample(it) }
        } else {
            null
        }
        val plan = resolveEffectiveEngine(
            requestedMode = mode,
            hasDpdfnet = dpdfnetResolved != null,
            hasVoxlock = voxlockFiles != null,
            hasVoiceSample = validVoiceSample != null,
            selectedDenoiserModelId = dpdfnetResolved?.first?.id ?: selectedDenoiserModelId
        )

        if (samples.isEmpty()) return samples to plan.label
        val safeThreads = threads.coerceIn(1, 4)

        synchronized(lock) {
            val primaryAttempt = runCatching {
                val denoiser = getOrCreateDenoiserLocked(
                    context = context,
                    plan = plan,
                    dpdfnetFile = dpdfnetResolved?.second,
                    voxlockFiles = voxlockFiles,
                    voiceSampleFile = validVoiceSample,
                    threads = safeThreads
                )
                val out = denoiser.run(samples, sampleRate)
                if (out.samples.isEmpty()) samples else out.samples
            }
            if (primaryAttempt.isSuccess) {
                return primaryAttempt.getOrThrow() to plan.label
            }

            Log.w(
                TAG,
                "Primary denoiser '${plan.label}' failed; attempting GTCRN fallback",
                primaryAttempt.exceptionOrNull()
            )
            releaseLocked()

            if (plan.engineKind != DenoiserEngineKind.GTCRN) {
                val fallbackPlan = EffectiveDenoiserPlan(
                    requestedMode = mode,
                    effectiveMode = NoiseShieldMode.BALANCED_GTCRN,
                    engineKind = DenoiserEngineKind.GTCRN,
                    isFallback = true,
                    label = LABEL_GTCRN_FALLBACK
                )
                val fallbackAttempt = runCatching {
                    val denoiser = getOrCreateDenoiserLocked(
                        context = context,
                        plan = fallbackPlan,
                        dpdfnetFile = null,
                        voxlockFiles = null,
                        voiceSampleFile = null,
                        threads = safeThreads
                    )
                    val out = denoiser.run(samples, sampleRate)
                    if (out.samples.isEmpty()) samples else out.samples
                }
                if (fallbackAttempt.isSuccess) {
                    return fallbackAttempt.getOrThrow() to LABEL_GTCRN_FALLBACK
                }
                Log.e(TAG, "GTCRN fallback denoiser also failed", fallbackAttempt.exceptionOrNull())
                releaseLocked()
            }

            return samples to "Passthrough"
        }
    }

    fun release() {
        synchronized(lock) { releaseLocked() }
    }

    private fun releaseLocked() {
        try {
            cachedDenoiser?.release()
        } catch (_: Throwable) {
        }
        cachedDenoiser = null
        cachedKey = null
    }

    internal fun buildCacheKey(
        effectiveMode: NoiseShieldMode,
        modelPath: String,
        voiceSampleFile: File?,
        threads: Int = 2
    ): DenoiserCacheKey {
        return DenoiserCacheKey(
            effectiveMode = effectiveMode,
            modelPath = modelPath,
            voiceSamplePath = voiceSampleFile?.absolutePath ?: "",
            voiceSampleLastModified = voiceSampleFile?.lastModified() ?: 0L,
            threads = threads
        )
    }

    private fun getOrCreateDenoiserLocked(
        context: Context,
        plan: EffectiveDenoiserPlan,
        dpdfnetFile: File?,
        voxlockFiles: Pair<File, File>?,
        voiceSampleFile: File?,
        threads: Int
    ): OfflineSpeechDenoiser {
        val key = when (plan.engineKind) {
            DenoiserEngineKind.DPDFNET -> {
                val modelFile = requireNotNull(dpdfnetFile) { "Missing DPDFNet model file" }
                buildCacheKey(
                    effectiveMode = plan.effectiveMode,
                    modelPath = modelFile.absolutePath,
                    voiceSampleFile = null,
                    threads = threads
                )
            }

            DenoiserEngineKind.VOXLOCK -> {
                val (enrollFile, chunkFile) = requireNotNull(voxlockFiles) { "Missing VoxLock model files" }
                val sampleFile = requireNotNull(voiceSampleFile) { "Missing VoxLock voiceprint sample" }
                buildCacheKey(
                    effectiveMode = plan.effectiveMode,
                    modelPath = "${enrollFile.absolutePath}|${chunkFile.absolutePath}",
                    voiceSampleFile = sampleFile,
                    threads = threads
                )
            }

            DenoiserEngineKind.GTCRN, null -> buildCacheKey(
                effectiveMode = NoiseShieldMode.BALANCED_GTCRN,
                modelPath = "assets/$GTCRN_ASSET_PATH",
                voiceSampleFile = null,
                threads = threads
            )
        }

        val existing = cachedDenoiser
        if (existing != null && cachedKey == key) {
            return existing
        }

        releaseLocked()

        val created = when (plan.engineKind) {
            DenoiserEngineKind.DPDFNET -> {
                val modelFile = requireNotNull(dpdfnetFile)
                val config = OfflineSpeechDenoiserConfig(
                    model = OfflineSpeechDenoiserModelConfig(
                        dpdfnet = OfflineSpeechDenoiserDpdfNetModelConfig(
                            model = modelFile.absolutePath,
                            attenuationLimitDb = DPDFNET_ATTENUATION_LIMIT_DB
                        ),
                        numThreads = threads,
                        debug = false,
                        provider = "cpu"
                    )
                )
                OfflineSpeechDenoiser(assetManager = null, config = config)
            }

            DenoiserEngineKind.VOXLOCK -> {
                val (enrollFile, chunkFile) = requireNotNull(voxlockFiles)
                val sampleFile = requireNotNull(voiceSampleFile)
                val config = OfflineSpeechDenoiserConfig(
                    model = OfflineSpeechDenoiserModelConfig(
                        voxlock = OfflineSpeechDenoiserVoxLockModelConfig(
                            enrollModel = enrollFile.absolutePath,
                            chunkModel = chunkFile.absolutePath,
                            voiceSample = sampleFile.absolutePath
                        ),
                        numThreads = threads,
                        debug = false,
                        provider = "cpu"
                    )
                )
                OfflineSpeechDenoiser(assetManager = null, config = config)
            }

            DenoiserEngineKind.GTCRN, null -> {
                val config = OfflineSpeechDenoiserConfig(
                    model = OfflineSpeechDenoiserModelConfig(
                        gtcrn = OfflineSpeechDenoiserGtcrnModelConfig(model = GTCRN_ASSET_PATH),
                        numThreads = threads,
                        debug = false,
                        provider = "cpu"
                    )
                )
                OfflineSpeechDenoiser(assetManager = context.assets, config = config)
            }
        }

        cachedDenoiser = created
        cachedKey = key
        Log.i(TAG, "Initialized speech denoiser: ${plan.label} (threads=$threads)")
        return created
    }

    private fun dpdfnetLabelFor(modelId: String): String {
        return if (modelId == "dpdfnet-4") LABEL_DPDFNET_4 else LABEL_DPDFNET_2
    }

    private fun resolveDpdfnetSpecAndFile(
        context: Context,
        selectedDenoiserModelId: String
    ): Pair<LocalModelSpec, File>? {
        val preferred = ModelCatalog.findById(selectedDenoiserModelId)
        if (preferred != null &&
            preferred.denoiserEngine == DenoiserEngineKind.DPDFNET &&
            ModelCatalog.isDownloaded(context, preferred)
        ) {
            return preferred to ModelCatalog.fileFor(context, preferred)
        }
        val fallback = ModelCatalog.denoiserModels.firstOrNull {
            it.denoiserEngine == DenoiserEngineKind.DPDFNET && ModelCatalog.isDownloaded(context, it)
        } ?: return null
        return fallback to ModelCatalog.fileFor(context, fallback)
    }

    private fun resolveVoxlockFiles(context: Context): Pair<File, File>? {
        val spec = ModelCatalog.findById("voxlock-int8") ?: return null
        if (!ModelCatalog.isDownloaded(context, spec)) return null
        val dir = ModelCatalog.dirFor(context, spec)
        val enroll = File(dir, "enroll.onnx")
        val chunk = File(dir, "chunk_int8.onnx")
        if (!enroll.exists() || !chunk.exists()) return null
        return enroll to chunk
    }

    private fun isValidVoiceSample(file: File?): Boolean {
        return file != null && file.exists() && file.isFile && file.length() >= MIN_VOICE_SAMPLE_BYTES
    }
}
