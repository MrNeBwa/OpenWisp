package com.wispflow.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.wispflow.app.data.VoiceBoostLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt

data class RecordedAudio(
    val rawSamples: FloatArray,
    val enhancedSamples: FloatArray,
    val durationMs: Long,
    val diagnostics: AudioDiagnostics
) {
    val samples: FloatArray get() = enhancedSamples

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RecordedAudio) return false
        return rawSamples.contentEquals(other.rawSamples) &&
            enhancedSamples.contentEquals(other.enhancedSamples) &&
            durationMs == other.durationMs &&
            diagnostics == other.diagnostics
    }

    override fun hashCode(): Int {
        var result = rawSamples.contentHashCode()
        result = 31 * result + enhancedSamples.contentHashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + diagnostics.hashCode()
        return result
    }
}

class VoiceRecorder {
    companion object {
        private const val TAG = "WispAudio"
        const val SAMPLE_RATE = 16000
        private const val MAX_SECONDS = 240
        private const val MAX_SAMPLES = SAMPLE_RATE * MAX_SECONDS
        private const val READ_CHUNK_SAMPLES = 512

        const val SPECTRUM_BAND_COUNT = 9
        private const val SPECTRUM_WINDOW_SAMPLES = 512
        val SPECTRUM_CENTER_FREQS_HZ = floatArrayOf(
            120f, 200f, 330f, 540f, 890f, 1460f, 2400f, 3950f, 6400f
        )

        private val HANN_512 = DoubleArray(SPECTRUM_WINDOW_SAMPLES) { i ->
            0.5 * (1.0 - cos(2.0 * PI * i / (SPECTRUM_WINDOW_SAMPLES - 1)))
        }
        private val GOERTZEL_COEFF_16K = DoubleArray(SPECTRUM_BAND_COUNT) { b ->
            2.0 * cos(2.0 * PI * SPECTRUM_CENTER_FREQS_HZ[b] / SAMPLE_RATE.toDouble())
        }

        fun computeSpectrumBands(
            samples: FloatArray,
            sampleRate: Int = SAMPLE_RATE,
            meterGain: Float = 9.5f
        ): FloatArray {
            val out = FloatArray(SPECTRUM_BAND_COUNT)
            computeSpectrumBandsInto(samples, samples.size, sampleRate, meterGain, out)
            return out
        }

        internal fun computeSpectrumBandsInto(
            samples: FloatArray,
            sampleCount: Int,
            sampleRate: Int,
            meterGain: Float,
            out: FloatArray
        ) {
            if (sampleCount < 16 || samples.isEmpty() || sampleRate <= 0) {
                out.fill(0f)
                return
            }
            val safeCount = sampleCount.coerceAtMost(samples.size)
            val n = safeCount.coerceAtMost(SPECTRUM_WINDOW_SAMPLES)
            val start = safeCount - n
            val usePrecomputedHann = n == SPECTRUM_WINDOW_SAMPLES
            val usePrecomputedCoeff = sampleRate == SAMPLE_RATE

            for (b in 0 until SPECTRUM_BAND_COUNT) {
                val freq = SPECTRUM_CENTER_FREQS_HZ[b].toDouble()
                if (freq >= sampleRate * 0.5) {
                    out[b] = 0f
                    continue
                }
                val coeff = if (usePrecomputedCoeff) {
                    GOERTZEL_COEFF_16K[b]
                } else {
                    2.0 * cos(2.0 * PI * freq / sampleRate.toDouble())
                }
                var s0: Double
                var s1 = 0.0
                var s2 = 0.0
                for (i in 0 until n) {
                    val sample = samples[start + i]
                    val safeSample = if (sample.isFinite()) sample.toDouble() else 0.0
                    val w = if (usePrecomputedHann) {
                        HANN_512[i]
                    } else {
                        0.5 * (1.0 - cos(2.0 * PI * i / (n - 1).coerceAtLeast(1)))
                    }
                    s0 = safeSample * w + coeff * s1 - s2
                    s2 = s1
                    s1 = s0
                }
                val power = max(0.0, s1 * s1 + s2 * s2 - coeff * s1 * s2)
                val mag = (4.0 * sqrt(power)) / n.toDouble()
                val tilt = 1.0f + b * 0.25f
                val scaled = (mag.toFloat() * meterGain * 0.5f * tilt).coerceAtLeast(0f)
                out[b] = sqrt(scaled).coerceIn(0f, 1f)
            }
        }
    }

    private val isRecordingFlag = AtomicBoolean(false)
    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null
    private var startTimeMs: Long = 0L
    @Volatile
    private var activeEnhanceConfig: AudioEnhanceConfig = AudioEnhanceConfig()

    private val bufferLock = Any()
    private var pcmBuffer = ShortArray(SAMPLE_RATE * 15)
    private var sampleCount = 0

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    private val _spectrumBands = MutableStateFlow(FloatArray(SPECTRUM_BAND_COUNT))
    val spectrumBands: StateFlow<FloatArray> = _spectrumBands.asStateFlow()

    val isRecording: Boolean
        get() = isRecordingFlag.get()

    @SuppressLint("MissingPermission")
    fun start(enhanceConfig: AudioEnhanceConfig = AudioEnhanceConfig()): Boolean {
        if (isRecordingFlag.get()) return true
        activeEnhanceConfig = enhanceConfig

        val minBufBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(SAMPLE_RATE / 4)

        val bufBytes = minBufBytes * 2
        // Prefer standard MIC over VOICE_RECOGNITION: OEM VOICE_RECOGNITION HALs often apply
        // an aggressive hardware gate that mutes quiet/whispered speech before PCM reaches the app.
        val record = createAudioRecord(MediaRecorder.AudioSource.MIC, bufBytes)
            ?: createAudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, bufBytes)
            ?: return false

        synchronized(bufferLock) {
            pcmBuffer = ShortArray(SAMPLE_RATE * 15)
            sampleCount = 0
        }

        audioRecord = record
        startTimeMs = System.currentTimeMillis()
        _elapsedMs.value = 0L
        _amplitude.value = 0f
        _spectrumBands.value = FloatArray(SPECTRUM_BAND_COUNT)
        isRecordingFlag.set(true)

        try {
            record.startRecording()
        } catch (_: Exception) {
            isRecordingFlag.set(false)
            record.release()
            audioRecord = null
            return false
        }

        val meterGain = meterGainFor(enhanceConfig.boostLevel)

        recordThread = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            val chunk = ShortArray(READ_CHUNK_SAMPLES)
            val chunkFloats = FloatArray(READ_CHUNK_SAMPLES)
            val rawBands = FloatArray(SPECTRUM_BAND_COUNT)
            val smoothedBands = FloatArray(SPECTRUM_BAND_COUNT)

            while (isRecordingFlag.get()) {
                val read = try {
                    record.read(chunk, 0, chunk.size)
                } catch (_: Exception) {
                    -1
                }
                if (read > 0) {
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val v = chunk[i].toFloat() / 32768.0f
                        chunkFloats[i] = v
                        sumSq += v.toDouble() * v.toDouble()
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    _amplitude.value = (rms * meterGain).coerceIn(0f, 1f)
                    _elapsedMs.value = System.currentTimeMillis() - startTimeMs

                    computeSpectrumBandsInto(
                        samples = chunkFloats,
                        sampleCount = read,
                        sampleRate = SAMPLE_RATE,
                        meterGain = meterGain,
                        out = rawBands
                    )
                    for (b in 0 until SPECTRUM_BAND_COUNT) {
                        val alpha = if (rawBands[b] >= smoothedBands[b]) 0.62f else 0.34f
                        smoothedBands[b] = (smoothedBands[b] + (rawBands[b] - smoothedBands[b]) * alpha)
                            .coerceIn(0f, 1f)
                    }
                    _spectrumBands.value = smoothedBands.copyOf()

                    synchronized(bufferLock) {
                        if (sampleCount + read <= MAX_SAMPLES) {
                            if (sampleCount + read > pcmBuffer.size) {
                                val nextCap = (pcmBuffer.size * 2).coerceAtMost(MAX_SAMPLES)
                                pcmBuffer = pcmBuffer.copyOf(nextCap.coerceAtLeast(sampleCount + read))
                            }
                            System.arraycopy(chunk, 0, pcmBuffer, sampleCount, read)
                            sampleCount += read
                        }
                    }
                }
            }
        }, "WispAudioRecorder").apply { start() }

        return true
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(source: Int, bufferSizeBytes: Int): AudioRecord? {
        return try {
            val ar = AudioRecord(
                source,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSizeBytes
            )
            if (ar.state == AudioRecord.STATE_INITIALIZED) ar else {
                ar.release()
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Stops AudioRecord immediately without blocking the caller on neural DSP/VAD inference,
     * returning captured 16 kHz mono float samples.
     */
    fun stopRaw(): FloatArray {
        isRecordingFlag.set(false)
        val record = audioRecord
        audioRecord = null
        try {
            record?.stop()
        } catch (_: Exception) {
        }
        try {
            recordThread?.join(500)
        } catch (_: Exception) {
        }
        recordThread = null
        try {
            record?.release()
        } catch (_: Exception) {
        }

        _amplitude.value = 0f
        _spectrumBands.value = FloatArray(SPECTRUM_BAND_COUNT)

        val rawFloats: FloatArray
        synchronized(bufferLock) {
            val n = sampleCount
            rawFloats = FloatArray(n)
            for (i in 0 until n) {
                rawFloats[i] = pcmBuffer[i] / 32768.0f
            }
            sampleCount = 0
        }
        return rawFloats
    }

    suspend fun enhanceCaptured(
        rawSamples: FloatArray,
        config: AudioEnhanceConfig = activeEnhanceConfig,
        denoiser: NeuralDenoiserBackend? = null,
        vad: NeuralVadBackend? = null
    ): RecordedAudio = withContext(Dispatchers.Default) {
        enhanceSamplesInternal(
            rawSamples = rawSamples,
            config = config,
            denoiser = denoiser,
            vad = vad
        )
    }

    suspend fun stopAndEnhance(
        denoiser: NeuralDenoiserBackend? = null,
        vad: NeuralVadBackend? = null,
        config: AudioEnhanceConfig = activeEnhanceConfig
    ): RecordedAudio {
        val raw = stopRaw()
        return enhanceCaptured(rawSamples = raw, config = config, denoiser = denoiser, vad = vad)
    }

    fun stop(
        denoiser: NeuralDenoiserBackend? = null,
        vad: NeuralVadBackend? = null
    ): RecordedAudio {
        val raw = stopRaw()
        return enhanceSamplesInternal(
            rawSamples = raw,
            config = activeEnhanceConfig,
            denoiser = denoiser,
            vad = vad
        )
    }

    fun cancel() {
        stopRaw()
    }

    internal fun enhanceSamplesInternal(
        rawSamples: FloatArray,
        config: AudioEnhanceConfig,
        denoiser: NeuralDenoiserBackend?,
        vad: NeuralVadBackend?
    ): RecordedAudio {
        val result = AudioEnhancer.enhancePipeline(
            rawSamples = rawSamples,
            sampleRate = SAMPLE_RATE,
            config = config,
            denoiser = denoiser,
            vad = vad
        )
        val d = result.diagnostics
        safeLogInfo(
            String.format(
                Locale.US,
                "Captured %.2fs -> %.2fs | engine=%s | speech=%b | rawRms=%.4f -> outRms=%.4f | snr=+%.1fdB | denoise=%dms vad=%dms",
                d.rawDurationMs / 1000f,
                d.outputDurationMs / 1000f,
                d.activeEngineLabel,
                d.speechDetected,
                d.rawRms,
                d.outputRms,
                d.estimatedSnrGainDb,
                d.denoiseMs,
                d.vadMs
            )
        )
        return RecordedAudio(
            rawSamples = rawSamples,
            enhancedSamples = result.samples,
            durationMs = d.outputDurationMs,
            diagnostics = d
        )
    }

    private fun meterGainFor(boostLevel: VoiceBoostLevel): Float = when (boostLevel) {
        VoiceBoostLevel.HIGH -> 16.0f
        VoiceBoostLevel.AUTO -> 9.5f
        VoiceBoostLevel.OFF -> 5.6f
    }

    private fun safeLogInfo(message: String) {
        runCatching { Log.i(TAG, message) }
    }
}
