package com.wispflow.app.data

import android.content.Context
import java.io.File
import java.util.Locale

enum class ModelKind {
    STT,
    LLM,
    DENOISER
}

enum class SttEngineKind {
    WHISPER_GGML,
    SHERPA_NEMO_CTC,
    SHERPA_NEMO_TRANSDUCER,
    SHERPA_NEMO_CANARY
}

enum class DenoiserEngineKind {
    GTCRN,
    DPDFNET,
    VOXLOCK
}

data class ModelFilePart(
    val relativeName: String,
    val url: String,
    val expectedBytes: Long
)

data class LocalModelSpec(
    val id: String,
    val kind: ModelKind,
    val sttEngine: SttEngineKind? = null,
    val denoiserEngine: DenoiserEngineKind? = null,
    val name: String,
    val badge: String,
    val description: String,
    val subDir: String? = null,
    val files: List<ModelFilePart>,
    val isRecommended: Boolean = false,
    val isQwen3Thinking: Boolean = false,
    val supportedLanguages: List<String> = emptyList(),
    val minRamTier: DeviceRamTier = DeviceRamTier.COMPACT_6GB,
    val isTarBz2Archive: Boolean = false,
    val requiredExtractedFiles: List<String> = emptyList()
) {
    val expectedBytes: Long
        get() = files.sumOf { it.expectedBytes }

    val sizeLabel: String
        get() {
            val mb = expectedBytes / (1024.0 * 1024.0)
            return if (mb >= 1024.0) {
                String.format(Locale.US, "%.2f GB", mb / 1024.0)
            } else {
                String.format(Locale.US, "%.0f MB", mb)
            }
        }
}

sealed interface ResolvedSttModel {
    data class WhisperFile(val file: File, val displayName: String) : ResolvedSttModel
    data class SherpaDir(
        val id: String,
        val dir: File,
        val engineKind: SttEngineKind,
        val displayName: String
    ) : ResolvedSttModel
}

object ModelCatalog {
    private const val MIN_EXTRACTED_FILE_BYTES = 100_000L

    val sttModels: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = "canary-180m-flash-int8",
            kind = ModelKind.STT,
            sttEngine = SttEngineKind.SHERPA_NEMO_CANARY,
            name = "NVIDIA Canary 180M Flash (INT8)",
            badge = "EN · DE · ES · FR · Default",
            description = "Compact multilingual NeMo Canary model with automatic punctuation, ideal for 6 GB+ phones.",
            subDir = "canary-180m-flash-int8",
            files = listOf(
                ModelFilePart(
                    relativeName = "encoder.int8.onnx",
                    url = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-canary-180m-flash-en-es-de-fr-int8/resolve/main/encoder.int8.onnx",
                    expectedBytes = 132_678_643L
                ),
                ModelFilePart(
                    relativeName = "decoder.int8.onnx",
                    url = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-canary-180m-flash-en-es-de-fr-int8/resolve/main/decoder.int8.onnx",
                    expectedBytes = 74_437_848L
                ),
                ModelFilePart(
                    relativeName = "tokens.txt",
                    url = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-canary-180m-flash-en-es-de-fr-int8/resolve/main/tokens.txt",
                    expectedBytes = 53_555L
                )
            ),
            isRecommended = true,
            supportedLanguages = listOf("en", "de", "es", "fr"),
            minRamTier = DeviceRamTier.COMPACT_6GB
        ),
        LocalModelSpec(
            id = "parakeet-tdt-0.6b-v3-int8",
            kind = ModelKind.STT,
            sttEngine = SttEngineKind.SHERPA_NEMO_TRANSDUCER,
            name = "NVIDIA Parakeet TDT 0.6B v3 (INT8)",
            badge = "25 EU langs · 8 GB+",
            description = "25 European languages (EN, DE, RU, PL, …) with automatic punctuation.",
            subDir = "parakeet-tdt-0.6b-v3-int8",
            files = listOf(
                ModelFilePart(
                    relativeName = "encoder.int8.onnx",
                    url = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/main/encoder.int8.onnx",
                    expectedBytes = 652_282_294L
                ),
                ModelFilePart(
                    relativeName = "decoder.int8.onnx",
                    url = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/main/decoder.int8.onnx",
                    expectedBytes = 11_845_274L
                ),
                ModelFilePart(
                    relativeName = "joiner.int8.onnx",
                    url = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/main/joiner.int8.onnx",
                    expectedBytes = 6_355_277L
                ),
                ModelFilePart(
                    relativeName = "tokens.txt",
                    url = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/main/tokens.txt",
                    expectedBytes = 93_939L
                )
            ),
            isRecommended = true,
            supportedLanguages = listOf("en", "de", "es", "fr", "it", "pt", "nl", "pl", "ru", "uk"),
            minRamTier = DeviceRamTier.STANDARD_8GB
        ),
        LocalModelSpec(
            id = "whisper-small-q8_0",
            kind = ModelKind.STT,
            sttEngine = SttEngineKind.WHISPER_GGML,
            name = "Whisper Small (Q8_0)",
            badge = "99 langs · Compact",
            description = "Compact Whisper model with custom dictionary prompt support across 99 languages.",
            files = listOf(
                ModelFilePart(
                    relativeName = "ggml-small-q8_0.bin",
                    url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q8_0.bin",
                    expectedBytes = 264_464_607L
                )
            ),
            supportedLanguages = listOf("99 langs"),
            minRamTier = DeviceRamTier.COMPACT_6GB
        ),
        LocalModelSpec(
            id = "whisper-large-v3-turbo-q5_0",
            kind = ModelKind.STT,
            sttEngine = SttEngineKind.WHISPER_GGML,
            name = "Whisper Large-v3-Turbo (Q5_0)",
            badge = "99 langs · High accuracy",
            description = "Quantized Whisper Large-v3-Turbo with custom dictionary prompt support.",
            files = listOf(
                ModelFilePart(
                    relativeName = "ggml-large-v3-turbo-q5_0.bin",
                    url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-large-v3-turbo-q5_0.bin",
                    expectedBytes = 574_041_195L
                )
            ),
            supportedLanguages = listOf("99 langs"),
            minRamTier = DeviceRamTier.STANDARD_8GB
        ),
        LocalModelSpec(
            id = "gigaam-v3-ru-int8",
            kind = ModelKind.STT,
            sttEngine = SttEngineKind.SHERPA_NEMO_CTC,
            name = "GigaAM v3 (Russian, INT8)",
            badge = "RU specialist · ~0.2 s",
            description = "Fast Conformer CTC INT8 model tuned specifically for Russian speech.",
            subDir = "gigaam-v3-ru-int8",
            files = listOf(
                ModelFilePart(
                    relativeName = "model.int8.onnx",
                    url = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-ctc-giga-am-v3-russian-2025-12-16/resolve/main/model.int8.onnx",
                    expectedBytes = 224_721_476L
                ),
                ModelFilePart(
                    relativeName = "tokens.txt",
                    url = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-ctc-giga-am-v3-russian-2025-12-16/resolve/main/tokens.txt",
                    expectedBytes = 196L
                )
            ),
            supportedLanguages = listOf("ru"),
            minRamTier = DeviceRamTier.COMPACT_6GB
        )
    )

    val llmModels: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = "qwen3.5-0.8b-q4_k_m",
            kind = ModelKind.LLM,
            name = "Qwen 3.5 0.8B (Q4_K_M)",
            badge = "Default · 6 GB+",
            description = "Ultra-fast EN/DE/multilingual cleanup and punctuation for compact memory devices.",
            files = listOf(
                ModelFilePart(
                    relativeName = "Qwen3.5-0.8B-Q4_K_M.gguf",
                    url = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
                    expectedBytes = 532_517_120L
                )
            ),
            isRecommended = true,
            isQwen3Thinking = true,
            supportedLanguages = listOf("en", "de", "multilingual"),
            minRamTier = DeviceRamTier.COMPACT_6GB
        ),
        LocalModelSpec(
            id = "qwen3.5-2b-q4_k_m",
            kind = ModelKind.LLM,
            name = "Qwen 3.5 2B (Q4_K_M)",
            badge = "Recommended · 8 GB+",
            description = "Strong German & English nuance, reliable register control, and crisp cleanup.",
            files = listOf(
                ModelFilePart(
                    relativeName = "Qwen3.5-2B-Q4_K_M.gguf",
                    url = "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf",
                    expectedBytes = 1_280_835_840L
                )
            ),
            isRecommended = true,
            isQwen3Thinking = true,
            supportedLanguages = listOf("en", "de", "multilingual"),
            minRamTier = DeviceRamTier.STANDARD_8GB
        ),
        LocalModelSpec(
            id = "qwen2.5-1.5b-instruct-q4_k_m",
            kind = ModelKind.LLM,
            name = "Qwen 2.5 1.5B (Q4_K_M)",
            badge = "Balanced · Fast KV cache",
            description = "Pure Transformer polisher with instant KV-cache prefix reuse.",
            files = listOf(
                ModelFilePart(
                    relativeName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
                    url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
                    expectedBytes = 1_117_320_736L
                )
            ),
            supportedLanguages = listOf("en", "de", "ru", "multilingual"),
            minRamTier = DeviceRamTier.STANDARD_8GB
        ),
        LocalModelSpec(
            id = "qwen3-4b-q4_k_m",
            kind = ModelKind.LLM,
            name = "Qwen 3 4B (Q4_K_M)",
            badge = "Flagship · 12 GB+",
            description = "Highest editorial quality for long-form rewriting on flagship devices.",
            files = listOf(
                ModelFilePart(
                    relativeName = "Qwen3-4B-Q4_K_M.gguf",
                    url = "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf",
                    expectedBytes = 2_497_280_256L
                )
            ),
            isQwen3Thinking = true,
            supportedLanguages = listOf("en", "de", "multilingual"),
            minRamTier = DeviceRamTier.FLAGSHIP_12GB
        )
    )

    val denoiserModels: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = "dpdfnet-2",
            kind = ModelKind.DENOISER,
            denoiserEngine = DenoiserEngineKind.DPDFNET,
            name = "DPDFNet-2 (16 kHz)",
            badge = "U-Bahn Shield",
            description = "Dual-path neural speech denoiser built for heavy subway roar and train screech.",
            files = listOf(
                ModelFilePart(
                    relativeName = "dpdfnet2.onnx",
                    url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models/dpdfnet2.onnx",
                    expectedBytes = 10_249_356L
                )
            ),
            isRecommended = true,
            minRamTier = DeviceRamTier.COMPACT_6GB
        ),
        LocalModelSpec(
            id = "dpdfnet-4",
            kind = ModelKind.DENOISER,
            denoiserEngine = DenoiserEngineKind.DPDFNET,
            name = "DPDFNet-4 (16 kHz)",
            badge = "Max Suppression",
            description = "Higher-capacity DPDFNet export for severe non-stationary background noise.",
            files = listOf(
                ModelFilePart(
                    relativeName = "dpdfnet4.onnx",
                    url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models/dpdfnet4.onnx",
                    expectedBytes = 11_707_436L
                )
            ),
            minRamTier = DeviceRamTier.COMPACT_6GB
        ),
        LocalModelSpec(
            id = "voxlock-int8",
            kind = ModelKind.DENOISER,
            denoiserEngine = DenoiserEngineKind.VOXLOCK,
            name = "VoxLock (INT8)",
            badge = "Crowd Voice Lock",
            description = "Target-speaker isolation using your 3–5 s voiceprint to filter out nearby speech.",
            subDir = "voxlock-int8",
            files = listOf(
                ModelFilePart(
                    relativeName = "sherpa-onnx-voxlock-int8.tar.bz2",
                    url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models/sherpa-onnx-voxlock-int8.tar.bz2",
                    expectedBytes = 72_508_647L
                )
            ),
            minRamTier = DeviceRamTier.COMPACT_6GB,
            isTarBz2Archive = true,
            requiredExtractedFiles = listOf("enroll.onnx", "chunk_int8.onnx")
        )
    )

    val allModels: List<LocalModelSpec> = sttModels + llmModels + denoiserModels

    fun findById(id: String): LocalModelSpec? = allModels.firstOrNull { it.id == id }

    fun modelsDir(context: Context): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun dirFor(context: Context, spec: LocalModelSpec): File {
        val base = modelsDir(context)
        return if (spec.subDir != null) {
            File(base, spec.subDir).also { if (!it.exists()) it.mkdirs() }
        } else {
            base
        }
    }

    fun fileFor(context: Context, spec: LocalModelSpec, part: ModelFilePart = spec.files.first()): File {
        return File(dirFor(context, spec), part.relativeName)
    }

    fun isDownloaded(context: Context, spec: LocalModelSpec): Boolean {
        return isDownloadedInDir(dirFor(context, spec), spec)
    }

    internal fun minExpectedBytes(expectedBytes: Long): Long {
        return if (expectedBytes < 4096L) 16L else (expectedBytes * 0.95).toLong()
    }

    internal fun isDownloadedInDir(dir: File, spec: LocalModelSpec): Boolean {
        if (spec.isTarBz2Archive && spec.requiredExtractedFiles.isNotEmpty()) {
            return spec.requiredExtractedFiles.all { relative ->
                val f = File(dir, relative)
                f.exists() && f.length() > MIN_EXTRACTED_FILE_BYTES
            }
        }
        return spec.files.all { part ->
            val f = File(dir, part.relativeName)
            f.exists() && f.length() >= minExpectedBytes(part.expectedBytes)
        }
    }

    fun resolveSttModel(context: Context, settings: AppSettings): ResolvedSttModel? {
        settings.customSttPath?.let { path ->
            val f = File(path)
            if (f.exists() && f.length() > 1_000_000L) {
                return ResolvedSttModel.WhisperFile(f, f.name)
            }
        }
        val selected = findById(settings.selectedSttModelId)
        if (selected != null && selected.kind == ModelKind.STT && isDownloaded(context, selected)) {
            return specToResolvedStt(context, selected)
        }
        val fallback = sttModels.firstOrNull { isDownloaded(context, it) } ?: return null
        return specToResolvedStt(context, fallback)
    }

    private fun specToResolvedStt(context: Context, spec: LocalModelSpec): ResolvedSttModel {
        return when (val eng = spec.sttEngine ?: SttEngineKind.WHISPER_GGML) {
            SttEngineKind.WHISPER_GGML -> ResolvedSttModel.WhisperFile(fileFor(context, spec), spec.name)
            SttEngineKind.SHERPA_NEMO_CTC,
            SttEngineKind.SHERPA_NEMO_TRANSDUCER,
            SttEngineKind.SHERPA_NEMO_CANARY -> ResolvedSttModel.SherpaDir(
                id = spec.id,
                dir = dirFor(context, spec),
                engineKind = eng,
                displayName = spec.name
            )
        }
    }

    fun resolveLlmFile(context: Context, settings: AppSettings): Pair<File, Boolean>? {
        settings.customLlmPath?.let { path ->
            val f = File(path)
            if (f.exists() && f.length() > 10_000_000L) {
                val isQwen3 = f.name.contains("qwen3", ignoreCase = true)
                return f to isQwen3
            }
        }
        val selected = findById(settings.selectedLlmModelId)
        if (selected != null && selected.kind == ModelKind.LLM && isDownloaded(context, selected)) {
            return fileFor(context, selected) to selected.isQwen3Thinking
        }
        val fallback = llmModels.firstOrNull { isDownloaded(context, it) } ?: return null
        return fileFor(context, fallback) to fallback.isQwen3Thinking
    }
}
