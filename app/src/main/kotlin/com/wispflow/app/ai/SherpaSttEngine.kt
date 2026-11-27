package com.wispflow.app.ai

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.wispflow.app.data.SttEngineKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * High-speed on-device ONNX speech recognizer powered by sherpa-onnx.
 * Supports:
 * - GigaAM v3 Russian (NeMo Conformer CTC INT8): ~0.2s latency on Snapdragon 8 Gen 3
 * - NVIDIA Parakeet TDT 0.6B v3 (NeMo Transducer INT8, 25 langs incl. RU + EN): ~0.4s latency
 */
object SherpaSttEngine {
    private const val TAG = "WispSherpa"

    private val lock = Any()
    private var recognizer: OfflineRecognizer? = null

    @Volatile
    var loadedModelId: String? = null
        private set

    @Volatile
    var lastElapsedMs: Long = 0L
        private set

    suspend fun loadModel(
        modelId: String,
        engineKind: SttEngineKind,
        modelDir: File,
        threads: Int = 6
    ): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (recognizer != null && loadedModelId == modelId) {
                return@withContext true
            }
            releaseLocked()

            val t0 = System.currentTimeMillis()
            try {
                val safeThreads = threads.coerceIn(2, 4)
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

                    else -> return@withContext false
                }

                recognizer = OfflineRecognizer(assetManager = null, config = config)
                loadedModelId = modelId
                val loadMs = System.currentTimeMillis() - t0
                Log.i(TAG, "Loaded Sherpa ONNX model '$modelId' ($engineKind) in ${loadMs}ms (threads=$safeThreads)")
                true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load Sherpa ONNX model '$modelId'", e)
                releaseLocked()
                false
            }
        }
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
    }
}
