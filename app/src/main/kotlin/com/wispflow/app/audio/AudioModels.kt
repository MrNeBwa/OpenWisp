package com.wispflow.app.audio

import com.wispflow.app.data.DenoiserEngineKind
import com.wispflow.app.data.NoiseShieldMode
import com.wispflow.app.data.VoiceBoostLevel

data class AudioEnhanceConfig(
    val noiseSuppression: Boolean = true,
    val boostLevel: VoiceBoostLevel = VoiceBoostLevel.AUTO,
    val noiseShieldMode: NoiseShieldMode = NoiseShieldMode.BALANCED_GTCRN
)

data class AudioDiagnostics(
    val rawDurationMs: Long,
    val outputDurationMs: Long,
    val rawRms: Float,
    val outputRms: Float,
    val estimatedSnrGainDb: Float,
    val denoiseMs: Long,
    val vadMs: Long,
    val activeEngineLabel: String,
    val speechDetected: Boolean
)

data class EnhancedAudioResult(
    val samples: FloatArray,
    val diagnostics: AudioDiagnostics
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EnhancedAudioResult) return false
        return samples.contentEquals(other.samples) && diagnostics == other.diagnostics
    }

    override fun hashCode(): Int {
        var result = samples.contentHashCode()
        result = 31 * result + diagnostics.hashCode()
        return result
    }
}

data class VadTrimResult(
    val samples: FloatArray,
    val speechDetected: Boolean,
    val speechFraction: Float
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VadTrimResult) return false
        return samples.contentEquals(other.samples) &&
            speechDetected == other.speechDetected &&
            speechFraction == other.speechFraction
    }

    override fun hashCode(): Int {
        var result = samples.contentHashCode()
        result = 31 * result + speechDetected.hashCode()
        result = 31 * result + speechFraction.hashCode()
        return result
    }
}

interface NeuralDenoiserBackend {
    fun denoise(samples: FloatArray, sampleRate: Int): Pair<FloatArray, String>
}

interface NeuralVadBackend {
    fun extractSpeech(samples: FloatArray, sampleRate: Int): VadTrimResult
}

data class EffectiveDenoiserPlan(
    val requestedMode: NoiseShieldMode,
    val effectiveMode: NoiseShieldMode,
    val engineKind: DenoiserEngineKind?,
    val isFallback: Boolean,
    val label: String
)

internal data class DenoiserCacheKey(
    val effectiveMode: NoiseShieldMode,
    val modelPath: String,
    val voiceSamplePath: String,
    val voiceSampleLastModified: Long,
    val threads: Int = 2
)
