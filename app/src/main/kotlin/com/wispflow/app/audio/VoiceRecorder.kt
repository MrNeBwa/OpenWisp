package com.wispflow.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.wispflow.app.data.VoiceBoostLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

data class RecordedAudio(
    val samples: FloatArray,
    val durationMs: Long
)

class VoiceRecorder {
    companion object {
        private const val TAG = "WispAudio"
        const val SAMPLE_RATE = 16000
        private const val MAX_SECONDS = 240
        private const val MAX_SAMPLES = SAMPLE_RATE * MAX_SECONDS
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
        isRecordingFlag.set(true)

        try {
            record.startRecording()
        } catch (_: Exception) {
            isRecordingFlag.set(false)
            record.release()
            audioRecord = null
            return false
        }

        val meterGain = when (enhanceConfig.boostLevel) {
            VoiceBoostLevel.HIGH -> 16.0f
            VoiceBoostLevel.AUTO -> 9.5f
            VoiceBoostLevel.OFF -> 5.6f
        }

        recordThread = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            val chunk = ShortArray(1024)
            while (isRecordingFlag.get()) {
                val read = try {
                    record.read(chunk, 0, chunk.size)
                } catch (_: Exception) {
                    -1
                }
                if (read > 0) {
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val v = chunk[i].toDouble() / 32768.0
                        sumSq += v * v
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    _amplitude.value = (rms * meterGain).coerceIn(0f, 1f)
                    _elapsedMs.value = System.currentTimeMillis() - startTimeMs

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

    fun stop(): RecordedAudio {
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

        val rawFloats: FloatArray
        synchronized(bufferLock) {
            val n = sampleCount
            rawFloats = FloatArray(n)
            for (i in 0 until n) {
                rawFloats[i] = pcmBuffer[i] / 32768.0f
            }
            sampleCount = 0
        }

        val rawRms = computeRms(rawFloats)
        val enhanced = AudioEnhancer.enhance(rawFloats, SAMPLE_RATE, activeEnhanceConfig)
        val outRms = computeRms(enhanced)
        Log.i(
            TAG,
            String.format(
                "Captured %.2fs -> %.2fs | rawRms=%.4f -> outRms=%.4f (ns=%b, boost=%s)",
                rawFloats.size / SAMPLE_RATE.toFloat(),
                enhanced.size / SAMPLE_RATE.toFloat(),
                rawRms,
                outRms,
                activeEnhanceConfig.noiseSuppression,
                activeEnhanceConfig.boostLevel.name
            )
        )
        val durationMs = (enhanced.size * 1000L) / SAMPLE_RATE
        return RecordedAudio(enhanced, durationMs)
    }

    fun cancel() {
        stop()
    }

    private fun computeRms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sumSq = 0.0
        for (s in samples) sumSq += s.toDouble() * s.toDouble()
        return sqrt(sumSq / samples.size).toFloat()
    }
}
