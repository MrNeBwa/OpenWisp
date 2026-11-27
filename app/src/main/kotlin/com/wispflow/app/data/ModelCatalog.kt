package com.wispflow.app.data

import android.content.Context
import java.io.File

enum class ModelKind {
    STT,
    LLM
}

enum class SttEngineKind {
    WHISPER_GGML,
    SHERPA_NEMO_CTC,
    SHERPA_NEMO_TRANSDUCER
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
    val name: String,
    val badge: String,
    val description: String,
    val subDir: String? = null,
    val files: List<ModelFilePart>,
    val isRecommended: Boolean = false,
    val isQwen3Thinking: Boolean = false
) {
    val expectedBytes: Long
        get() = files.sumOf { it.expectedBytes }

    val sizeLabel: String
        get() {
            val mb = expectedBytes / (1024.0 * 1024.0)
            return if (mb >= 1024.0) {
                String.format("%.2f ГБ", mb / 1024.0)
            } else {
                String.format("%.0f МБ", mb)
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
    val sttModels: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = "gigaam-v3-ru-int8",
            kind = ModelKind.STT,
            sttEngine = SttEngineKind.SHERPA_NEMO_CTC,
            name = "GigaAM v3 (Русский)",
            badge = "Рекомендуется · ~0.2 с",
            description = "Быстрая и точная модель для русской речи (Conformer CTC INT8).",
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
            isRecommended = true
        ),
        LocalModelSpec(
            id = "parakeet-tdt-0.6b-v3-int8",
            kind = ModelKind.STT,
            sttEngine = SttEngineKind.SHERPA_NEMO_TRANSDUCER,
            name = "Parakeet TDT 0.6B v3",
            badge = "RU + EN · ~0.4 с",
            description = "25 языков, включая русский и английский, с автоматической пунктуацией.",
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
            isRecommended = true
        ),
        LocalModelSpec(
            id = "whisper-small-q8_0",
            kind = ModelKind.STT,
            sttEngine = SttEngineKind.WHISPER_GGML,
            name = "Whisper Small (Q8_0)",
            badge = "99 языков · ~1 с",
            description = "Компактный Whisper с поддержкой словаря терминов.",
            files = listOf(
                ModelFilePart(
                    relativeName = "ggml-small-q8_0.bin",
                    url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small-q8_0.bin",
                    expectedBytes = 264_464_607L
                )
            )
        ),
        LocalModelSpec(
            id = "whisper-large-v3-turbo-q8_0",
            kind = ModelKind.STT,
            sttEngine = SttEngineKind.WHISPER_GGML,
            name = "Whisper Large-v3-Turbo (Q8_0)",
            badge = "Высокая точность",
            description = "Старшая модель Whisper с поддержкой словаря.",
            files = listOf(
                ModelFilePart(
                    relativeName = "ggml-large-v3-turbo-q8_0.bin",
                    url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-large-v3-turbo-q8_0.bin",
                    expectedBytes = 874_188_075L
                )
            )
        ),
        LocalModelSpec(
            id = "whisper-large-v3-turbo-q5_0",
            kind = ModelKind.STT,
            sttEngine = SttEngineKind.WHISPER_GGML,
            name = "Whisper Large-v3-Turbo (Q5_0)",
            badge = "Компактная",
            description = "Облегчённая версия Large-v3-Turbo.",
            files = listOf(
                ModelFilePart(
                    relativeName = "ggml-large-v3-turbo-q5_0.bin",
                    url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-large-v3-turbo-q5_0.bin",
                    expectedBytes = 574_041_195L
                )
            )
        ),
        LocalModelSpec(
            id = "whisper-base-q5_1",
            kind = ModelKind.STT,
            sttEngine = SttEngineKind.WHISPER_GGML,
            name = "Whisper Base (Q5_1)",
            badge = "Минимальная",
            description = "Минимальный объём памяти для коротких заметок.",
            files = listOf(
                ModelFilePart(
                    relativeName = "ggml-base-q5_1.bin",
                    url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
                    expectedBytes = 59_707_625L
                )
            )
        )
    )

    val llmModels: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = "qwen2.5-1.5b-instruct-q4_k_m",
            kind = ModelKind.LLM,
            name = "Qwen 2.5 1.5B (Q4_K_M)",
            badge = "Рекомендуется · баланс",
            description = "Точная правка речи, пунктуация и личный стиль с кэшем промпта.",
            files = listOf(
                ModelFilePart(
                    relativeName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
                    url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
                    expectedBytes = 1_117_320_736L
                )
            ),
            isRecommended = true
        ),
        LocalModelSpec(
            id = "qwen2.5-1.5b-instruct-q3_k_m",
            kind = ModelKind.LLM,
            name = "Qwen 2.5 1.5B (Q3_K_M)",
            badge = "Быстрее · 3-бит",
            description = "Сильнее квантована: меньше памяти и быстрее отклик при качестве 1.5B.",
            files = listOf(
                ModelFilePart(
                    relativeName = "qwen2.5-1.5b-instruct-q3_k_m.gguf",
                    url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q3_k_m.gguf",
                    expectedBytes = 924_455_968L
                )
            ),
            isRecommended = true
        ),
        LocalModelSpec(
            id = "qwen2.5-1.5b-instruct-q2_k",
            kind = ModelKind.LLM,
            name = "Qwen 2.5 1.5B (Q2_K)",
            badge = "Сжатая · 2-бит",
            description = "Максимальное сжатие 1.5B для минимальной задержки.",
            files = listOf(
                ModelFilePart(
                    relativeName = "qwen2.5-1.5b-instruct-q2_k.gguf",
                    url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q2_k.gguf",
                    expectedBytes = 752_880_160L
                )
            )
        ),
        LocalModelSpec(
            id = "qwen2.5-0.5b-instruct-q4_k_m",
            kind = ModelKind.LLM,
            name = "Qwen 2.5 0.5B (Q4_K_M)",
            badge = "Лёгкая · ~0.3 с",
            description = "Самый быстрый отклик для короткой правки и пунктуации.",
            files = listOf(
                ModelFilePart(
                    relativeName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
                    url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
                    expectedBytes = 491_400_032L
                )
            )
        ),
        LocalModelSpec(
            id = "qwen2.5-3b-instruct-q4_k_m",
            kind = ModelKind.LLM,
            name = "Qwen 2.5 3B (Q4_K_M)",
            badge = "Выше качество",
            description = "Точнее переформулирует сложные мысли и держит тон.",
            files = listOf(
                ModelFilePart(
                    relativeName = "qwen2.5-3b-instruct-q4_k_m.gguf",
                    url = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf",
                    expectedBytes = 2_104_932_768L
                )
            )
        ),
        LocalModelSpec(
            id = "qwen3-4b-q4_k_m",
            kind = ModelKind.LLM,
            name = "Qwen 3 4B (Q4_K_M)",
            badge = "Максимальная",
            description = "Наиболее аккуратная редактура длинных сообщений.",
            files = listOf(
                ModelFilePart(
                    relativeName = "Qwen3-4B-Q4_K_M.gguf",
                    url = "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf",
                    expectedBytes = 2_497_280_256L
                )
            ),
            isQwen3Thinking = true
        )
    )

    val allModels: List<LocalModelSpec> = sttModels + llmModels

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
        return spec.files.all { part ->
            val f = fileFor(context, spec, part)
            val minSize = if (part.expectedBytes < 4096L) 16L else (part.expectedBytes * 0.95).toLong()
            f.exists() && f.length() >= minSize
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
            SttEngineKind.SHERPA_NEMO_TRANSDUCER -> ResolvedSttModel.SherpaDir(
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
