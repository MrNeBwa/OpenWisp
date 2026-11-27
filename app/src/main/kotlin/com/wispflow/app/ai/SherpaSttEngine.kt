package com.wispflow.app.ai

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.wispflow.app.data.SttEngineKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * High-speed on-device ONNX speech recognizer powered by sherpa-onnx.
 * Supports:
 * - NVIDIA Canary 180M Flash (EN, DE, ES, FR with punctuation)
 * - NVIDIA Parakeet TDT 0.6B v3 (NeMo Transducer INT8, 25 EU langs)
 * - GigaAM v3 Russian (NeMo Conformer CTC INT8)
 */
object SherpaSttEngine {
    private const val TAG = "WispSherpa"
    private val CANARY_LANGUAGES = setOf("en", "de", "es", "fr")

    private val lock = Any()
    private var recognizer: OfflineRecognizer? = null

    @Volatile
    var loadedModelId: String? = null
        private set

    @Volatile
    var loadedLanguage: String? = null
        private set

    @Volatile
    var lastElapsedMs: Long = 0L
        private set

    fun resolveCanaryLanguage(
        requested: String,
        deviceLocaleLang: String = Locale.getDefault().language
    ): String {
        val req = normalizeLangCode(requested)
        if (req.isEmpty() || req == "auto") {
            val dev = normalizeLangCode(deviceLocaleLang)
            return if (dev in CANARY_LANGUAGES) dev else "en"
        }
        return if (req in CANARY_LANGUAGES) req else "en"
    }

    private fun normalizeLangCode(raw: String): String {
        return raw.trim()
            .lowercase(Locale.ROOT)
            .substringBefore('-')
            .substringBefore('_')
    }

    suspend fun loadModel(
        modelId: String,
        engineKind: SttEngineKind,
        modelDir: File,
        threads: Int = 4,
        language: String = "en"
    ): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val safeThreads = threads.coerceIn(2, 4)
            val resolvedLang = if (engineKind == SttEngineKind.SHERPA_NEMO_CANARY) {
                resolveCanaryLanguage(language)
            } else {
                language
            }

            val existing = recognizer
            if (existing != null && loadedModelId == modelId) {
                if (engineKind != SttEngineKind.SHERPA_NEMO_CANARY) {
                    return@withContext true
                }
                if (loadedLanguage == resolvedLang) {
                    return@withContext true
                }
                try {
                    val updatedConfig = buildCanaryConfig(modelDir, safeThreads, resolvedLang)
                    existing.setConfig(updatedConfig)
                    loadedLanguage = resolvedLang
                    Log.i(TAG, "Updated Canary language config to '$resolvedLang'")
                    return@withContext true
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to update Canary config in place; reloading", e)
                }
            }

            releaseLocked()

            val t0 = System.currentTimeMillis()
            try {
                val tokensPath = File(modelDir, "tokens.txt").absolutePath

                val config = when (engineKind) {
                    SttEngineKind.SHERPA_NEMO_CTC -> {
                        val modelPath = File(modelDir, "model.int8.onnx").absolutePath
                        OfflineRecognizerConfig(
                            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 64),
                            modelConfig = OfflineModelConfig(
                                nemo = OfflineNemoEncDecCtcModelConfig(model = modelPath),
                                tokens = tokensPath,
                                numThreads = safeThreads,
                                debug = false,
                                provider = "cpu",
                                modelType = "nemo_ctc"
                            ),
                            decodingMethod = "greedy_search"
                        )
                    }

                    SttEngineKind.SHERPA_NEMO_TRANSDUCER -> {
                        OfflineRecognizerConfig(
                            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 128),
                            modelConfig = OfflineModelConfig(
                                transducer = OfflineTransducerModelConfig(
                                    encoder = File(modelDir, "encoder.int8.onnx").absolutePath,
                                    decoder = File(modelDir, "decoder.int8.onnx").absolutePath,
                                    joiner = File(modelDir, "joiner.int8.onnx").absolutePath
                                ),
                                tokens = tokensPath,
                                numThreads = safeThreads,
                                debug = false,
                                provider = "cpu",
                                modelType = "nemo_transducer"
                            ),
                            decodingMethod = "greedy_search"
                        )
                    }

                    SttEngineKind.SHERPA_NEMO_CANARY -> {
                        buildCanaryConfig(modelDir, safeThreads, resolvedLang)
                    }

                    SttEngineKind.WHISPER_GGML -> return@withContext false
                }

                recognizer = OfflineRecognizer(assetManager = null, config = config)
                loadedModelId = modelId
                loadedLanguage = if (engineKind == SttEngineKind.SHERPA_NEMO_CANARY) resolvedLang else null
                val loadMs = System.currentTimeMillis() - t0
                Log.i(
                    TAG,
                    "Loaded Sherpa ONNX model '$modelId' ($engineKind, lang=$resolvedLang) in ${loadMs}ms (threads=$safeThreads)"
                )
                true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load Sherpa ONNX model '$modelId'", e)
                releaseLocked()
                false
            }
        }
    }

    private fun buildCanaryConfig(
        modelDir: File,
        threads: Int,
        resolvedLang: String
    ): OfflineRecognizerConfig {
        return OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 128),
            modelConfig = OfflineModelConfig(
                canary = OfflineCanaryModelConfig(
                    encoder = File(modelDir, "encoder.int8.onnx").absolutePath,
                    decoder = File(modelDir, "decoder.int8.onnx").absolutePath,
                    srcLang = resolvedLang,
                    tgtLang = resolvedLang,
                    usePnc = true
                ),
                tokens = File(modelDir, "tokens.txt").absolutePath,
                numThreads = threads,
                debug = false,
                provider = "cpu"
            ),
            decodingMethod = "greedy_search"
        )
    }

    suspend fun transcribe(samples: FloatArray): String = withContext(Dispatchers.Default) {
        synchronized(lock) {
            val rec = recognizer ?: return@withContext ""
            val t0 = System.currentTimeMillis()
            val stream = rec.createStream()
            try {
                stream.acceptWaveform(samples, 16000)
                rec.decode(stream)
                val text = rec.getResult(stream).text.trim()
                lastElapsedMs = System.currentTimeMillis() - t0
                Log.i(
                    TAG,
                    "Sherpa transcribed ${samples.size / 16000f}s audio in ${lastElapsedMs}ms (${text.length} chars)"
                )
                text
            } catch (e: Exception) {
                Log.e(TAG, "Sherpa transcribe error", e)
                ""
            } finally {
                stream.release()
            }
        }
    }

    fun isLoaded(): Boolean = synchronized(lock) { recognizer != null }

    fun release() {
        synchronized(lock) { releaseLocked() }
    }

    private fun releaseLocked() {
        try {
            recognizer?.release()
        } catch (_: Exception) {
        }
        recognizer = null
        loadedModelId = null
        loadedLanguage = null
    }
}
