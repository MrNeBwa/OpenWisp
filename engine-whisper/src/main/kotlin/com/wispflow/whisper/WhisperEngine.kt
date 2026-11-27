package com.wispflow.whisper

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object WhisperEngine {
    init {
        System.loadLibrary("wisp_whisper")
    }

    private external fun nativeLoadModel(modelPath: String, useGpu: Boolean): Boolean
    private external fun nativeTranscribe(
        samples: FloatArray,
        language: String,
        initialPrompt: String,
        threads: Int,
        dynamicAudioCtx: Boolean
    ): ByteArray
    private external fun nativeGetBackendName(): ByteArray
    private external fun nativeGetLastElapsedMs(): Long
    private external fun nativeCancel()
    private external fun nativeRelease()
    private external fun nativeIsLoaded(): Boolean

    @Volatile
    var loadedModelPath: String? = null
        private set

    @Volatile
    var loadedUseGpu: Boolean = true
        private set

    suspend fun loadModel(modelPath: String, useGpu: Boolean = true): Boolean = withContext(Dispatchers.IO) {
        val ok = nativeLoadModel(modelPath, useGpu)
        if (ok) {
            loadedModelPath = modelPath
            loadedUseGpu = useGpu
        } else {
            loadedModelPath = null
        }
        ok
    }

    suspend fun transcribe(
        samples: FloatArray,
        language: String = "auto",
        initialPrompt: String = "",
        threads: Int = 6,
        dynamicAudioCtx: Boolean = true
    ): String = withContext(Dispatchers.Default) {
        val bytes = nativeTranscribe(samples, language, initialPrompt, threads, dynamicAudioCtx)
        String(bytes, Charsets.UTF_8).trim()
    }

    fun backendName(): String = String(nativeGetBackendName(), Charsets.UTF_8)

    fun lastElapsedMs(): Long = nativeGetLastElapsedMs()

    fun cancel() {
        nativeCancel()
    }

    fun release() {
        nativeRelease()
        loadedModelPath = null
    }

    fun isLoaded(): Boolean = nativeIsLoaded()
}
