package com.wispflow.app.audio

import com.wispflow.app.data.VoiceBoostLevel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

data class AudioEnhanceConfig(
    val noiseSuppression: Boolean = true,
    val boostLevel: VoiceBoostLevel = VoiceBoostLevel.AUTO
)

/**
 * Pure, low-latency speech DSP pipeline engineered for quiet/whispered voices:
 * 1. 85 Hz 2nd-order Butterworth high-pass filter (removes DC offset, AC hum, breath/desk rumble)
 * 2. Adaptive noise-floor estimation + lookahead smooth soft noise gate (suppresses hiss without chopping consonants)
 * 3. Adaptive speech-aware leading/trailing silence trimming (never clips quiet voices)
 * 4. SNR-guarded loudness normalization + smooth soft-knee peak limiter (boosts quiet speech cleanly)
 */
object AudioEnhancer {

    private const val FRAME_MS = 20
    private const val HIGH_PASS_HZ = 85.0
    private const val GATE_FLOOR_GAIN = 0.35f
    private const val SOFT_KNEE_START = 0.80f
    private const val SOFT_KNEE_HEADROOM = 0.18f

    fun enhance(
        rawSamples: FloatArray,
        sampleRate: Int = 16000,
        config: AudioEnhanceConfig = AudioEnhanceConfig()
    ): FloatArray {
        if (rawSamples.isEmpty()) return rawSamples

        val frameLen = (sampleRate * FRAME_MS / 1000).coerceAtLeast(160)
        val filtered = if (config.noiseSuppression) {
            applyHighPass85Hz(rawSamples, sampleRate)
        } else {
            removeDcOffset(rawSamples)
        }

        val frameRms = computeFrameRms(filtered, frameLen)
        if (frameRms.isEmpty()) return filtered

        val noiseRms = estimateNoiseFloor(frameRms)

        val denoised = if (config.noiseSuppression) {
            applySoftNoiseGate(filtered, frameRms, frameLen, noiseRms)
        } else {
            filtered
        }

        val trimmed = trimAdaptiveSilence(denoised, sampleRate, frameLen, noiseRms)

        return if (config.boostLevel != VoiceBoostLevel.OFF) {
            applyAdaptiveGainAndLimiter(trimmed, frameLen, noiseRms, config)
        } else {
            trimmed
        }
    }

    private fun removeDcOffset(samples: FloatArray): FloatArray {
        var sum = 0.0
        for (s in samples) sum += s
        val mean = (sum / samples.size).toFloat()
        if (abs(mean) < 1e-5f) return samples.copyOf()
        return FloatArray(samples.size) { i -> (samples[i] - mean).coerceIn(-1f, 1f) }
    }

    /**
     * 2nd-order Butterworth high-pass biquad (Direct Form II Transposed).
     */
    private fun applyHighPass85Hz(samples: FloatArray, sampleRate: Int): FloatArray {
        val w0 = 2.0 * PI * HIGH_PASS_HZ / sampleRate.toDouble()
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * 0.7071067811865476)

        val a0 = 1.0 + alpha
        val b0 = ((1.0 + cosW0) * 0.5) / a0
        val b1 = (-(1.0 + cosW0)) / a0
        val b2 = b0
        val a1 = (-2.0 * cosW0) / a0
        val a2 = (1.0 - alpha) / a0

        val out = FloatArray(samples.size)
        var z1 = 0.0
        var z2 = 0.0
        for (i in samples.indices) {
            val x = samples[i].toDouble()
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            out[i] = y.toFloat()
        }
        return out
    }

    private fun computeFrameRms(samples: FloatArray, frameLen: Int): FloatArray {
        val numFrames = (samples.size + frameLen - 1) / frameLen
        val rms = FloatArray(numFrames)
        for (f in 0 until numFrames) {
            val start = f * frameLen
            val end = min(start + frameLen, samples.size)
            var sumSq = 0.0
            for (i in start until end) {
                val v = samples[i].toDouble()
                sumSq += v * v
            }
            rms[f] = sqrt(sumSq / (end - start).coerceAtLeast(1)).toFloat()
        }
        return rms
    }

    /**
     * Estimates stationary background noise RMS using the 15th percentile of frame energies,
     * with a guard so continuous quiet speech without long pauses is never mistaken for noise.
     */
    private fun estimateNoiseFloor(frameRms: FloatArray): Float {
        val sorted = frameRms.sortedArray()
        val p15 = sorted[(sorted.size * 0.15f).toInt().coerceIn(0, sorted.lastIndex)]
        val p85 = sorted[(sorted.size * 0.85f).toInt().coerceIn(0, sorted.lastIndex)]
        return if (p85 > 0f && p15 > p85 * 0.65f) {
            // Almost continuous speech with very little pause: stay conservative
            min(p15 * 0.5f, 0.004f)
        } else {
            p15
        }
    }

    /**
     * Soft noise gate with 1-frame lookahead, ~100ms hangover, and smooth sample-level envelope
     * so quiet vocal onsets and unvoiced consonants are preserved cleanly.
     */
    private fun applySoftNoiseGate(
        samples: FloatArray,
        frameRms: FloatArray,
        frameLen: Int,
        noiseRms: Float
    ): FloatArray {
        val gateLow = max(noiseRms * 1.05f, 0.0005f)
        val gateHigh = max(noiseRms * 1.65f, 0.0018f)
        val span = (gateHigh - gateLow).coerceAtLeast(0.0004f)

        val rawFrameGain = FloatArray(frameRms.size) { f ->
            val e = frameRms[f]
            when {
                e >= gateHigh -> 1.0f
                e <= gateLow -> GATE_FLOOR_GAIN
                else -> {
                    val t = (e - gateLow) / span
                    GATE_FLOOR_GAIN + (1.0f - GATE_FLOOR_GAIN) * (t * t)
                }
            }
        }

        // 1-frame lookahead + 4-frame (~80ms) hangover to preserve soft consonant tails
        val targetGain = FloatArray(rawFrameGain.size)
        var hangover = 0
        for (f in rawFrameGain.indices) {
            val nextG = if (f + 1 < rawFrameGain.size) rawFrameGain[f + 1] else GATE_FLOOR_GAIN
            val peakG = max(rawFrameGain[f], nextG)
            if (peakG >= 0.92f) {
                hangover = 4
                targetGain[f] = 1.0f
            } else if (hangover > 0) {
                hangover--
                targetGain[f] = max(peakG, 0.75f)
            } else {
                targetGain[f] = peakG
            }
        }

        val out = FloatArray(samples.size)
        var env = targetGain[0]
        val attackCoeff = 0.020f   // ~3ms fast attack
        val releaseCoeff = 0.0014f // ~45ms smooth release

        for (i in samples.indices) {
            val f = (i / frameLen).coerceAtMost(targetGain.lastIndex)
            val tgt = targetGain[f]
            val coeff = if (tgt > env) attackCoeff else releaseCoeff
            env += (tgt - env) * coeff
            out[i] = samples[i] * env
        }
        return out
    }

    private fun trimAdaptiveSilence(
        samples: FloatArray,
        sampleRate: Int,
        frameLen: Int,
        noiseRms: Float
    ): FloatArray {
        if (samples.size <= (sampleRate * 1.2f).toInt()) return samples

        val rms = computeFrameRms(samples, frameLen)
        val speechThreshold = max(noiseRms * 1.45f, 0.0012f)
        var firstFrame = -1
        var lastFrame = -1
        for (f in rms.indices) {
            if (rms[f] >= speechThreshold) {
                if (firstFrame < 0) firstFrame = f
                lastFrame = f
            }
        }

        if (firstFrame < 0 || lastFrame < firstFrame) return samples

        val padSamples = (sampleRate * 0.28f).toInt()
        val start = (firstFrame * frameLen - padSamples).coerceAtLeast(0)
        val end = ((lastFrame + 1) * frameLen + padSamples).coerceAtMost(samples.size)
        if (end - start < (sampleRate * 0.45f).toInt()) return samples
        return samples.copyOfRange(start, end)
    }

    private fun applyAdaptiveGainAndLimiter(
        samples: FloatArray,
        frameLen: Int,
        noiseRms: Float,
        config: AudioEnhanceConfig
    ): FloatArray {
        val rms = computeFrameRms(samples, frameLen)
        val activeThreshold = max(noiseRms * 1.6f, 0.0012f)
        val activeValues = rms.filter { it >= activeThreshold }.sorted()

        val activeRms = if (activeValues.isNotEmpty()) {
            activeValues[(activeValues.size * 0.70f).toInt().coerceIn(0, activeValues.lastIndex)]
        } else {
            val sortedAll = rms.sortedArray()
            sortedAll[(sortedAll.size * 0.85f).toInt().coerceIn(0, sortedAll.lastIndex)]
        }

        if (activeRms < 0.0003f) return samples

        val (targetRms, maxGain, noiseCapTarget) = when (config.boostLevel) {
            VoiceBoostLevel.OFF -> return samples
            VoiceBoostLevel.AUTO -> Triple(0.14f, 14.0f, 0.08f)
            VoiceBoostLevel.HIGH -> Triple(0.20f, 32.0f, 0.12f)
        }

        val desiredGain = (targetRms / activeRms).coerceIn(1.0f, maxGain)

        // SNR safety guard: keep background hiss controlled without starving whispered speech
        val residualNoise = noiseRms * if (config.noiseSuppression) GATE_FLOOR_GAIN else 1.0f
        val noiseSafeCap = if (residualNoise > 0.0004f) {
            (noiseCapTarget / residualNoise).coerceAtLeast(1.0f)
        } else {
            maxGain
        }
        val gain = min(desiredGain, noiseSafeCap).coerceIn(1.0f, maxGain)
        if (gain <= 1.02f) return samples

        return FloatArray(samples.size) { i -> softLimit(samples[i] * gain) }
    }

    internal fun softLimit(x: Float): Float {
        val ax = abs(x)
        if (ax <= SOFT_KNEE_START) return x
        val excess = (ax - SOFT_KNEE_START) / SOFT_KNEE_HEADROOM
        val compressed = SOFT_KNEE_START + SOFT_KNEE_HEADROOM * tanh(excess.toDouble()).toFloat()
        return if (x >= 0f) compressed else -compressed
    }
}
