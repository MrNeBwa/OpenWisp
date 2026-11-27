package com.wispflow.app.audio

import com.wispflow.app.data.NoiseShieldMode
import com.wispflow.app.data.VoiceBoostLevel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * 4-stage speech audio enhancement pipeline engineered for noisy transit & quiet whispers:
 * 1. 80 Hz 2nd-order Butterworth high-pass filter (crushes sub-bass U-Bahn rumble & DC offset)
 * 2. Neural speech denoiser (GTCRN / DPDFNet / VoxLock) or adaptive soft noise gate fallback
 * 3. Neural TEN-VAD silence trimming (with quiet-whisper safety guard) or classical trim
 * 4. SNR-guarded loudness normalization to target 0.16f + smooth soft-knee peak limiter (< 0.99f)
 */
object AudioEnhancer {

    private const val FRAME_MS = 20
    private const val PEAK_FRAME_MS = 40
    private const val HIGH_PASS_HZ = 80.0
    private const val GATE_FLOOR_GAIN = 0.35f
    private const val SOFT_KNEE_START = 0.80f
    private const val SOFT_KNEE_HEADROOM = 0.18f
    private const val TARGET_AUTO_RMS = 0.16f
    private const val LABEL_CLASSICAL_DSP = "Classical DSP"
    private const val LABEL_OFF = "Off"

    fun enhance(
        rawSamples: FloatArray,
        sampleRate: Int = 16000,
        config: AudioEnhanceConfig = AudioEnhanceConfig()
    ): FloatArray {
        return enhancePipeline(
            rawSamples = rawSamples,
            sampleRate = sampleRate,
            config = config,
            denoiser = null,
            vad = null
        ).samples
    }

    fun enhancePipeline(
        rawSamples: FloatArray,
        sampleRate: Int = 16000,
        config: AudioEnhanceConfig = AudioEnhanceConfig(),
        denoiser: NeuralDenoiserBackend? = null,
        vad: NeuralVadBackend? = null
    ): EnhancedAudioResult {
        if (rawSamples.isEmpty() || sampleRate <= 0) {
            return EnhancedAudioResult(
                samples = FloatArray(0),
                diagnostics = AudioDiagnostics(
                    rawDurationMs = 0L,
                    outputDurationMs = 0L,
                    rawRms = 0f,
                    outputRms = 0f,
                    estimatedSnrGainDb = 0f,
                    denoiseMs = 0L,
                    vadMs = 0L,
                    activeEngineLabel = LABEL_OFF,
                    speechDetected = false
                )
            )
        }

        val rawDurationMs = (rawSamples.size * 1000L) / sampleRate
        val rawRms = computeRms(rawSamples)
        val frameLen = (sampleRate * FRAME_MS / 1000).coerceAtLeast(160)
        val shieldActive = config.noiseSuppression && config.noiseShieldMode != NoiseShieldMode.OFF

        // Stage 1: 80 Hz Butterworth HPF (or DC offset removal when shield is off)
        val filtered = if (shieldActive) {
            applyHighPass80Hz(rawSamples, sampleRate)
        } else {
            removeDcOffset(rawSamples)
        }

        // Stage 2: Neural denoiser (or classical soft noise gate when no neural backend is attached)
        val denoised: FloatArray
        val denoiseMs: Long
        val activeEngineLabel: String
        val usedNeuralDenoiser: Boolean

        if (shieldActive && denoiser != null) {
            val t0 = System.nanoTime()
            val (denoisedSamples, label) = denoiser.denoise(filtered, sampleRate)
            denoiseMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(0L)
            denoised = if (denoisedSamples.isNotEmpty()) denoisedSamples else filtered
            activeEngineLabel = label
            usedNeuralDenoiser = true
        } else if (shieldActive) {
            val filteredRms = computeFrameRms(filtered, frameLen)
            val gateNoiseRms = if (filteredRms.isNotEmpty()) estimateNoiseFloor(filteredRms) else 0f
            denoised = if (filteredRms.isNotEmpty()) {
                applySoftNoiseGate(filtered, filteredRms, frameLen, gateNoiseRms)
            } else {
                filtered
            }
            denoiseMs = 0L
            activeEngineLabel = LABEL_CLASSICAL_DSP
            usedNeuralDenoiser = false
        } else {
            denoised = filtered
            denoiseMs = 0L
            activeEngineLabel = LABEL_OFF
            usedNeuralDenoiser = false
        }

        val denoisedFrameRms = computeFrameRms(denoised, frameLen)
        val denoisedNoiseRms = if (denoisedFrameRms.isNotEmpty()) estimateNoiseFloor(denoisedFrameRms) else 0f
        val estimatedSnrGainDb = if (shieldActive) {
            estimateSnrGainDb(rawSamples, denoised, frameLen)
        } else {
            0f
        }

        // Stage 3: Neural VAD trim (with quiet-whisper safety guard) or classical silence trim
        val trimmed: FloatArray
        val vadMs: Long
        val speechDetected: Boolean

        if (vad != null) {
            val t0 = System.nanoTime()
            val vadResult = vad.extractSpeech(denoised, sampleRate)
            vadMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(0L)
            if (vadResult.speechDetected && vadResult.samples.isNotEmpty()) {
                trimmed = vadResult.samples
                speechDetected = true
            } else if (computePeakFrameRms(denoised, sampleRate) >= NeuralVadTrimmer.WHISPER_GUARD_RMS_THRESHOLD) {
                trimmed = denoised
                speechDetected = true
            } else {
                trimmed = FloatArray(0)
                speechDetected = false
            }
        } else {
            vadMs = 0L
            trimmed = trimAdaptiveSilence(denoised, sampleRate, frameLen, denoisedNoiseRms)
            speechDetected = computePeakFrameRms(trimmed, sampleRate) >= 0.0003f
        }

        // Stage 4: SNR-guarded loudness normalization + smooth soft-knee peak limiter
        val output = if (!speechDetected || trimmed.isEmpty() || config.boostLevel == VoiceBoostLevel.OFF) {
            trimmed
        } else {
            applyAdaptiveGainAndLimiter(
                samples = trimmed,
                frameLen = frameLen,
                noiseRms = denoisedNoiseRms,
                noiseSuppression = shieldActive,
                usedNeuralDenoiser = usedNeuralDenoiser,
                boostLevel = config.boostLevel
            )
        }

        val outputDurationMs = (output.size * 1000L) / sampleRate
        val outputRms = computeRms(output)

        return EnhancedAudioResult(
            samples = output,
            diagnostics = AudioDiagnostics(
                rawDurationMs = rawDurationMs,
                outputDurationMs = outputDurationMs,
                rawRms = rawRms,
                outputRms = outputRms,
                estimatedSnrGainDb = estimatedSnrGainDb,
                denoiseMs = denoiseMs,
                vadMs = vadMs,
                activeEngineLabel = activeEngineLabel,
                speechDetected = speechDetected
            )
        )
    }

    private fun removeDcOffset(samples: FloatArray): FloatArray {
        var sum = 0.0
        for (s in samples) sum += s
        val mean = (sum / samples.size).toFloat()
        if (abs(mean) < 1e-5f) return samples.copyOf()
        return FloatArray(samples.size) { i -> (samples[i] - mean).coerceIn(-1f, 1f) }
    }

    /**
     * 2nd-order Butterworth high-pass biquad at 80 Hz (Direct Form II Transposed).
     */
    internal fun applyHighPass80Hz(samples: FloatArray, sampleRate: Int): FloatArray {
        if (samples.isEmpty() || sampleRate <= 0 || HIGH_PASS_HZ >= sampleRate * 0.5) {
            return samples.copyOf()
        }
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

    internal fun computeRms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sumSq = 0.0
        for (s in samples) {
            val v = s.toDouble()
            sumSq += v * v
        }
        return sqrt(sumSq / samples.size).toFloat()
    }

    internal fun computePeakFrameRms(samples: FloatArray, sampleRate: Int): Float {
        if (samples.isEmpty()) return 0f
        if (sampleRate <= 0) return computeRms(samples)
        val frameLen = (sampleRate * PEAK_FRAME_MS / 1000).coerceAtLeast(160)
        if (samples.size <= frameLen) return computeRms(samples)
        val frameRms = computeFrameRms(samples, frameLen)
        return frameRms.maxOrNull() ?: 0f
    }

    private fun computeFrameRms(samples: FloatArray, frameLen: Int): FloatArray {
        if (samples.isEmpty()) return FloatArray(0)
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

    private fun percentile(values: FloatArray, fraction: Float): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sortedArray()
        val idx = (sorted.size * fraction).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[idx]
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

    private fun estimateSnrGainDb(raw: FloatArray, denoised: FloatArray, frameLen: Int): Float {
        val rawFrames = computeFrameRms(raw, frameLen)
        val denFrames = computeFrameRms(denoised, frameLen)
        if (rawFrames.isEmpty() || denFrames.isEmpty()) return 0f

        val rawNoise = percentile(rawFrames, 0.15f).coerceAtLeast(1e-6f)
        val rawPeak = percentile(rawFrames, 0.90f).coerceAtLeast(rawNoise)
        val rawSnrDb = 20f * log10(rawPeak / rawNoise)

        val denNoise = percentile(denFrames, 0.15f).coerceAtLeast(1e-6f)
        val denPeak = percentile(denFrames, 0.90f).coerceAtLeast(denNoise)
        val denSnrDb = 20f * log10(denPeak / denNoise)

        val snrDelta = denSnrDb - rawSnrDb
        val gainDb = if (snrDelta > 0.5f) {
            snrDelta
        } else {
            val rawOverall = computeRms(raw).coerceAtLeast(1e-6f)
            val denOverall = computeRms(denoised).coerceAtLeast(1e-6f)
            min(20f * log10(rawNoise / denNoise), 20f * log10(rawOverall / denOverall) + 6f)
        }
        return if (gainDb.isFinite()) gainDb.coerceIn(0f, 45f) else 0f
    }

    /**
     * Soft noise gate with 1-frame lookahead, ~80 ms hangover, and smooth sample-level envelope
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
        noiseSuppression: Boolean,
        usedNeuralDenoiser: Boolean,
        boostLevel: VoiceBoostLevel
    ): FloatArray {
        val rms = computeFrameRms(samples, frameLen)
        if (rms.isEmpty()) return samples
        val activeThreshold = max(noiseRms * 1.6f, 0.0012f)
        val activeValues = rms.filter { it >= activeThreshold }.sorted()

        val activeRms = if (activeValues.isNotEmpty()) {
            activeValues[(activeValues.size * 0.70f).toInt().coerceIn(0, activeValues.lastIndex)]
        } else {
            val sortedAll = rms.sortedArray()
            sortedAll[(sortedAll.size * 0.85f).toInt().coerceIn(0, sortedAll.lastIndex)]
        }

        if (activeRms < 0.0003f) return samples

        val (targetRms, maxGain, noiseCapTarget) = when (boostLevel) {
            VoiceBoostLevel.OFF -> return samples
            VoiceBoostLevel.AUTO -> Triple(TARGET_AUTO_RMS, 16.0f, 0.08f)
            VoiceBoostLevel.HIGH -> Triple(0.20f, 32.0f, 0.12f)
        }

        val desiredGain = (targetRms / activeRms).coerceIn(1.0f, maxGain)

        // SNR safety guard: keep background hiss controlled without starving whispered speech
        val residualNoise = if (usedNeuralDenoiser || noiseSuppression) {
            noiseRms * GATE_FLOOR_GAIN
        } else {
            noiseRms
        }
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
