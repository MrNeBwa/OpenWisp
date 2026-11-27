package com.wispflow.app.audio

import android.content.Context
import com.wispflow.app.data.NoiseShieldMode
import com.wispflow.app.data.VoiceBoostLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class VoiceEnrollmentState(
    val isEnrolled: Boolean,
    val durationMs: Long,
    val rms: Float,
    val filePath: String?,
    val isRecording: Boolean = false,
    val error: String? = null
)

data class VoiceSampleValidation(
    val isValid: Boolean,
    val durationMs: Long,
    val rms: Float,
    val error: String? = null
)

/**
 * Manages recording, validation, persistence (16 kHz mono WAV via WavCodec), and playback
 * of the user's 2.5–10 s voiceprint for Tier-3 VoxLock target-speaker isolation.
 */
class VoiceEnrollmentManager(
    context: Context,
    private val previewPlayer: AudioPreviewPlayer = AudioPreviewPlayer()
) {
    companion object {
        const val SAMPLE_RATE = VoiceRecorder.SAMPLE_RATE
        const val MIN_DURATION_MS = 2500L
        const val MAX_DURATION_MS = 10000L
        const val MIN_SPEECH_RMS = 0.012f

        fun validateSample(
            samples: FloatArray,
            sampleRate: Int = SAMPLE_RATE
        ): VoiceSampleValidation {
            if (sampleRate <= 0 || samples.isEmpty()) {
                return VoiceSampleValidation(
                    isValid = false,
                    durationMs = 0L,
                    rms = 0f,
                    error = "No audio recorded"
                )
            }
            val durationMs = (samples.size * 1000L) / sampleRate
            val rms = AudioEnhancer.computeRms(samples)
            if (durationMs < MIN_DURATION_MS) {
                return VoiceSampleValidation(
                    isValid = false,
                    durationMs = durationMs,
                    rms = rms,
                    error = "Voice sample too short (speak at least 2.5 s)"
                )
            }
            if (durationMs > MAX_DURATION_MS) {
                return VoiceSampleValidation(
                    isValid = false,
                    durationMs = durationMs,
                    rms = rms,
                    error = "Voice sample too long (keep under 10 s)"
                )
            }
            if (!rms.isFinite() || rms < MIN_SPEECH_RMS) {
                return VoiceSampleValidation(
                    isValid = false,
                    durationMs = durationMs,
                    rms = if (rms.isFinite()) rms else 0f,
                    error = "Voice too quiet — speak clearly near the microphone"
                )
            }
            return VoiceSampleValidation(
                isValid = true,
                durationMs = durationMs,
                rms = rms,
                error = null
            )
        }

        internal fun saveValidatedSample(
            samples: FloatArray,
            sampleRate: Int = SAMPLE_RATE,
            targetFile: File
        ): Pair<Boolean, VoiceEnrollmentState> {
            val validation = validateSample(samples, sampleRate)
            if (!validation.isValid) {
                val existing = loadStateFromFile(targetFile)
                return false to existing.copy(isRecording = false, error = validation.error)
            }

            val wavBytes = WavCodec.encodePcm16MonoWav(samples, sampleRate)
            val dir = targetFile.parentFile
            if (dir != null && !dir.exists()) {
                dir.mkdirs()
            }
            val tmp = File(dir, "${targetFile.name}.tmp")
            tmp.writeBytes(wavBytes)
            if (!tmp.renameTo(targetFile)) {
                targetFile.writeBytes(wavBytes)
                tmp.delete()
            }

            return true to VoiceEnrollmentState(
                isEnrolled = true,
                durationMs = validation.durationMs,
                rms = validation.rms,
                filePath = targetFile.absolutePath,
                isRecording = false,
                error = null
            )
        }

        internal fun loadStateFromFile(targetFile: File): VoiceEnrollmentState {
            if (!targetFile.exists() || !targetFile.isFile || targetFile.length() <= 44L) {
                return VoiceEnrollmentState(
                    isEnrolled = false,
                    durationMs = 0L,
                    rms = 0f,
                    filePath = null
                )
            }
            val decoded = runCatching {
                WavCodec.decodePcm16MonoWav(targetFile.readBytes())
            }.getOrNull() ?: return VoiceEnrollmentState(
                isEnrolled = false,
                durationMs = 0L,
                rms = 0f,
                filePath = null
            )

            val (samples, sr) = decoded
            if (samples.isEmpty() || sr <= 0) {
                return VoiceEnrollmentState(
                    isEnrolled = false,
                    durationMs = 0L,
                    rms = 0f,
                    filePath = null
                )
            }
            val durationMs = (samples.size * 1000L) / sr
            val rms = AudioEnhancer.computeRms(samples)
            val validOnDisk = durationMs in MIN_DURATION_MS..MAX_DURATION_MS &&
                rms.isFinite() &&
                rms >= MIN_SPEECH_RMS * 0.95f
            return if (validOnDisk) {
                VoiceEnrollmentState(
                    isEnrolled = true,
                    durationMs = durationMs,
                    rms = rms,
                    filePath = targetFile.absolutePath
                )
            } else {
                VoiceEnrollmentState(
                    isEnrolled = false,
                    durationMs = 0L,
                    rms = 0f,
                    filePath = null
                )
            }
        }
    }

    private val appContext = context.applicationContext ?: context
    private val sampleFile = SherpaSpeechDenoiser.defaultVoiceSampleFile(appContext)
    private val recorder = VoiceRecorder()

    private val _state = MutableStateFlow(loadStateFromFile(sampleFile))
    val state: StateFlow<VoiceEnrollmentState> = _state.asStateFlow()

    val amplitude: StateFlow<Float> = recorder.amplitude
    val elapsedMs: StateFlow<Long> = recorder.elapsedMs
    val spectrumBands: StateFlow<FloatArray> = recorder.spectrumBands
    val isPlaying: StateFlow<Boolean> = previewPlayer.isPlaying

    fun voiceSampleFile(): File? {
        return sampleFile.takeIf { it.exists() && it.isFile && it.length() > 44L }
    }

    fun startEnrollment() {
        if (recorder.isRecording) return
        previewPlayer.stop()
        val started = recorder.start(
            AudioEnhanceConfig(
                noiseSuppression = false,
                boostLevel = VoiceBoostLevel.OFF,
                noiseShieldMode = NoiseShieldMode.OFF
            )
        )
        if (!started) {
            _state.value = _state.value.copy(
                isRecording = false,
                error = "Microphone permission required"
            )
            return
        }
        _state.value = _state.value.copy(
            isRecording = true,
            error = null
        )
    }

    fun stopAndSaveEnrollment(): Boolean {
        if (!recorder.isRecording) {
            _state.value = _state.value.copy(isRecording = false)
            return false
        }
        val rawSamples = recorder.stopRaw()
        val cleanedSamples = AudioEnhancer.applyHighPass80Hz(rawSamples, SAMPLE_RATE)
        val (savedOk, nextState) = saveValidatedSample(
            samples = cleanedSamples,
            sampleRate = SAMPLE_RATE,
            targetFile = sampleFile
        )
        if (savedOk) {
            SherpaSpeechDenoiser.release()
        }
        _state.value = nextState
        return savedOk
    }

    fun cancelEnrollment() {
        if (recorder.isRecording) {
            recorder.stopRaw()
        }
        _state.value = loadStateFromFile(sampleFile).copy(isRecording = false, error = null)
    }

    fun clearEnrollment() {
        if (recorder.isRecording) {
            recorder.stopRaw()
        }
        previewPlayer.stop()
        if (sampleFile.exists()) {
            sampleFile.delete()
        }
        SherpaSpeechDenoiser.release()
        _state.value = VoiceEnrollmentState(
            isEnrolled = false,
            durationMs = 0L,
            rms = 0f,
            filePath = null,
            isRecording = false,
            error = null
        )
    }

    fun playEnrolledSample() {
        if (recorder.isRecording) return
        val file = voiceSampleFile()
        if (file == null) {
            _state.value = _state.value.copy(error = "No voiceprint enrolled")
            return
        }
        val decoded = runCatching {
            WavCodec.decodePcm16MonoWav(file.readBytes())
        }.getOrNull()
        if (decoded == null || decoded.first.isEmpty()) {
            _state.value = _state.value.copy(error = "Failed to read voiceprint audio")
            return
        }
        _state.value = _state.value.copy(error = null)
        previewPlayer.playPcm(decoded.first, decoded.second)
    }

    fun stopPreview() {
        previewPlayer.stop()
    }
}
