package com.wispflow.llama

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object LlamaEngine {
    init {
        System.loadLibrary("wisp_llama")
    }

    fun interface NativeChunkCallback {
        fun onChunk(utf8Bytes: ByteArray)
    }

    private external fun nativeLoadModel(
        pathUtf8: ByteArray,
        nCtx: Int,
        nThreads: Int,
        useGpu: Boolean,
        quantizeKv: Boolean
    ): Boolean

    private external fun nativeWarmupSystemPrompt(systemUtf8: ByteArray): Boolean

    private external fun nativeGenerate(
        systemUtf8: ByteArray,
        userUtf8: ByteArray,
        prefillUtf8: ByteArray,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        repeatPenalty: Float,
        callback: NativeChunkCallback?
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
    var loadedUseGpu: Boolean = false
        private set

    @Volatile
    var loadedQuantizeKvCache: Boolean = true
        private set

    suspend fun loadModel(
        modelPath: String,
        contextSize: Int = 2048,
        threads: Int = 4,
        useGpu: Boolean = false,
        quantizeKvCache: Boolean = true
    ): Boolean = withContext(Dispatchers.IO) {
        val ok = nativeLoadModel(
            modelPath.toByteArray(Charsets.UTF_8),
            contextSize,
            threads,
            useGpu,
            quantizeKvCache
        )
        if (ok) {
            loadedModelPath = modelPath
            loadedUseGpu = useGpu
            loadedQuantizeKvCache = quantizeKvCache
        } else {
            loadedModelPath = null
        }
        ok
    }

    /**
     * Pre-evaluates the active system prompt into the KV cache (e.g. while the user is speaking)
     * so subsequent generation only has to prefill the short user speech transcript.
     */
    suspend fun warmupSystemPrompt(systemPrompt: String): Boolean = withContext(Dispatchers.Default) {
        if (systemPrompt.isBlank() || !isLoaded()) return@withContext false
        nativeWarmupSystemPrompt(systemPrompt.toByteArray(Charsets.UTF_8))
    }

    suspend fun generate(
        systemPrompt: String,
        userPrompt: String,
        assistantPrefill: String = "",
        maxTokens: Int = 384,
        temperature: Float = 0.2f,
        topP: Float = 0.9f,
        repeatPenalty: Float = 1.08f,
        onDelta: ((String) -> Unit)? = null
    ): String = withContext(Dispatchers.Default) {
        val cb = onDelta?.let { handler ->
            NativeChunkCallback { bytes ->
                handler(String(bytes, Charsets.UTF_8))
            }
        }
        val bytes = nativeGenerate(
            systemPrompt.toByteArray(Charsets.UTF_8),
            userPrompt.toByteArray(Charsets.UTF_8),
            assistantPrefill.toByteArray(Charsets.UTF_8),
            maxTokens,
            temperature,
            topP,
            repeatPenalty,
            cb
        )
        String(bytes, Charsets.UTF_8)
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
