package com.wispflow.app.audio

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.TenVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlin.math.max

/**
 * Neural Voice Activity Detector backed by bundled TEN-VAD (`assets/models/ten-vad.int8.onnx`).
 * Concatenates detected speech regions with 220 ms lead/tail context padding while guarding
 * quiet whispers against aggressive trimming.
 */
object NeuralVadTrimmer {
    private const val TAG = "WispNeuralVad"
    private const val MODEL_ASSET_PATH = "models/ten-vad.int8.onnx"
    private const val SAMPLE_RATE = 16000
    private const val WINDOW_SIZE = 256
    private const val THRESHOLD = 0.45f
    private const val MIN_SILENCE_DURATION_SEC = 0.35f
    private const val MIN_SPEECH_DURATION_SEC = 0.12f
    private const val MAX_SPEECH_DURATION_SEC = 30f

    const val CONTEXT_PAD_MS = 220
    const val WHISPER_GUARD_RMS_THRESHOLD = 0.008f

    private val lock = Any()
    private var cachedVad: Vad? = null

    fun backendFor(context: Context): NeuralVadBackend {
        val appContext = context.applicationContext ?: context
        return object : NeuralVadBackend {
            override fun extractSpeech(samples: FloatArray, sampleRate: Int): VadTrimResult {
                return NeuralVadTrimmer.extractSpeech(appContext, samples, sampleRate)
            }
        }
    }

    fun extractSpeech(
        context: Context,
        samples: FloatArray,
        sampleRate: Int = SAMPLE_RATE
    ): VadTrimResult {
        if (samples.isEmpty() || sampleRate <= 0) {
            return VadTrimResult(FloatArray(0), speechDetected = false, speechFraction = 0f)
        }
        if (sampleRate != SAMPLE_RATE) {
            return fallbackOnVadUnavailable(samples, sampleRate)
        }

        synchronized(lock) {
            val vad = getOrCreateVadLocked(context)
                ?: return fallbackOnVadUnavailable(samples, sampleRate)

            return try {
                vad.reset()
                vad.clear()

                val frame = FloatArray(WINDOW_SIZE)
                var offset = 0
                while (offset < samples.size) {
                    val remaining = samples.size - offset
                    if (remaining >= WINDOW_SIZE) {
                        System.arraycopy(samples, offset, frame, 0, WINDOW_SIZE)
                    } else {
                        System.arraycopy(samples, offset, frame, 0, remaining)
                        frame.fill(0f, remaining, WINDOW_SIZE)
                    }
                    vad.acceptWaveform(frame)
                    offset += WINDOW_SIZE
                }
                vad.flush()

                val segments = mutableListOf<Pair<Int, Int>>()
                val maxLen = samples.size.toLong()
                while (!vad.empty()) {
                    val seg = vad.front()
                    val start = seg.start.coerceIn(0L, maxLen).toInt()
                    val end = (seg.start + seg.samples.size.toLong()).coerceIn(start.toLong(), maxLen).toInt()
                    if (end > start) {
                        segments.add(start to end)
                    }
                    vad.pop()
                }

                assembleSpeechSegments(
                    samples = samples,
                    sampleRate = sampleRate,
                    segments = segments,
                    contextPadMs = CONTEXT_PAD_MS
                )
            } catch (t: Throwable) {
                Log.w(TAG, "TEN-VAD processing failed; falling back to whisper guard", t)
                releaseLocked()
                fallbackOnVadUnavailable(samples, sampleRate)
            } finally {
                try {
                    cachedVad?.let {
                        it.reset()
                        it.clear()
                    }
                } catch (_: Throwable) {
                }
            }
        }
    }

    internal fun assembleSpeechSegments(
        samples: FloatArray,
        sampleRate: Int,
        segments: List<Pair<Int, Int>>,
        contextPadMs: Int = CONTEXT_PAD_MS
    ): VadTrimResult {
        if (samples.isEmpty() || sampleRate <= 0) {
            return VadTrimResult(FloatArray(0), speechDetected = false, speechFraction = 0f)
        }

        val padSamples = ((sampleRate.toLong() * contextPadMs.coerceAtLeast(0)) / 1000L).toInt()
        val padded = segments.mapNotNull { (rawStart, rawEnd) ->
            val clampedStart = rawStart.coerceIn(0, samples.size)
            val clampedEnd = rawEnd.coerceIn(clampedStart, samples.size)
            if (clampedEnd <= clampedStart) return@mapNotNull null
            val paddedStart = (clampedStart - padSamples).coerceAtLeast(0)
            val paddedEnd = (clampedEnd + padSamples).coerceAtMost(samples.size)
            if (paddedEnd > paddedStart) paddedStart to paddedEnd else null
        }.sortedBy { it.first }

        if (padded.isEmpty()) {
            val peakRms = AudioEnhancer.computePeakFrameRms(samples, sampleRate)
            return if (peakRms >= WHISPER_GUARD_RMS_THRESHOLD) {
                VadTrimResult(
                    samples = samples.copyOf(),
                    speechDetected = true,
                    speechFraction = 1.0f
                )
            } else {
                VadTrimResult(
                    samples = FloatArray(0),
                    speechDetected = false,
                    speechFraction = 0f
                )
            }
        }

        val merged = mutableListOf<Pair<Int, Int>>()
        var current = padded.first()
        for (idx in 1 until padded.size) {
            val next = padded[idx]
            if (next.first <= current.second) {
                current = current.first to max(current.second, next.second)
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)

        val totalOutputSamples = merged.sumOf { it.second - it.first }
        val output = FloatArray(totalOutputSamples)
        var writeOffset = 0
        for ((start, end) in merged) {
            val len = end - start
            System.arraycopy(samples, start, output, writeOffset, len)
            writeOffset += len
        }

        val rawSpeechSamples = segments.sumOf { (s, e) ->
            val cs = s.coerceIn(0, samples.size)
            val ce = e.coerceIn(cs, samples.size)
            ce - cs
        }
        val speechFraction = (rawSpeechSamples.toFloat() / samples.size.toFloat()).coerceIn(0f, 1f)

        return VadTrimResult(
            samples = output,
            speechDetected = true,
            speechFraction = speechFraction
        )
    }

    fun release() {
        synchronized(lock) { releaseLocked() }
    }

    private fun releaseLocked() {
        try {
            cachedVad?.release()
        } catch (_: Throwable) {
        }
        cachedVad = null
    }

    private fun getOrCreateVadLocked(context: Context): Vad? {
        cachedVad?.let { return it }
        return try {
            val config = VadModelConfig(
                tenVadModelConfig = TenVadModelConfig(
                    model = MODEL_ASSET_PATH,
                    threshold = THRESHOLD,
                    minSilenceDuration = MIN_SILENCE_DURATION_SEC,
                    minSpeechDuration = MIN_SPEECH_DURATION_SEC,
                    windowSize = WINDOW_SIZE,
                    maxSpeechDuration = MAX_SPEECH_DURATION_SEC
                ),
                sampleRate = SAMPLE_RATE,
                numThreads = 1,
                provider = "cpu",
                debug = false
            )
            Vad(context.assets, config).also {
                cachedVad = it
                Log.i(TAG, "Initialized TEN-VAD ($MODEL_ASSET_PATH)")
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize TEN-VAD", t)
            null
        }
    }

    private fun fallbackOnVadUnavailable(samples: FloatArray, sampleRate: Int): VadTrimResult {
        val peakRms = AudioEnhancer.computePeakFrameRms(samples, sampleRate)
        return if (peakRms >= WHISPER_GUARD_RMS_THRESHOLD) {
            VadTrimResult(
                samples = samples.copyOf(),
                speechDetected = true,
                speechFraction = 1.0f
            )
        } else {
            VadTrimResult(
                samples = FloatArray(0),
                speechDetected = false,
                speechFraction = 0f
            )
        }
    }
}
