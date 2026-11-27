package com.wispflow.app

import com.wispflow.app.ai.PipelineState
import com.wispflow.app.ai.WispPipeline
import com.wispflow.app.audio.AudioDiagnostics
import com.wispflow.app.audio.AudioEnhanceConfig
import com.wispflow.app.audio.AudioPreviewPlayer
import com.wispflow.app.audio.DrainStepResult
import com.wispflow.app.audio.NeuralDenoiserBackend
import com.wispflow.app.audio.NeuralVadBackend
import com.wispflow.app.audio.VadTrimResult
import com.wispflow.app.audio.VoiceEnrollmentManager
import com.wispflow.app.audio.VoiceRecorder
import com.wispflow.app.audio.WavCodec
import com.wispflow.app.data.AppSettings
import com.wispflow.app.data.NoiseShieldMode
import com.wispflow.app.data.StyleProfile
import com.wispflow.app.data.VoiceBoostLevel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class WavAndEnrollmentTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sineWave(
        freqHz: Double,
        amplitude: Float,
        durationSec: Double,
        sampleRate: Int = 16000
    ): FloatArray {
        val count = (sampleRate * durationSec).toInt()
        return FloatArray(count) { i ->
            (amplitude * sin(2.0 * PI * freqHz * i / sampleRate)).toFloat()
        }
    }

    @Test
    fun wavCodecRoundTripPreservesSamplesAndRiffWaveHeader() {
        val sr = 16000
        val samples = sineWave(freqHz = 440.0, amplitude = 0.65f, durationSec = 0.25, sampleRate = sr)

        val wavBytes = WavCodec.encodePcm16MonoWav(samples, sr)
        assertEquals(44 + samples.size * 2, wavBytes.size)
        assertEquals("RIFF", String(wavBytes.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WAVE", String(wavBytes.copyOfRange(8, 12), Charsets.US_ASCII))
        assertEquals("fmt ", String(wavBytes.copyOfRange(12, 16), Charsets.US_ASCII))
        assertEquals("data", String(wavBytes.copyOfRange(36, 40), Charsets.US_ASCII))

        // Little-endian sample rate at bytes 24..27 must equal 16000
        val headerSr = (wavBytes[24].toInt() and 0xFF) or
            ((wavBytes[25].toInt() and 0xFF) shl 8) or
            ((wavBytes[26].toInt() and 0xFF) shl 16) or
            ((wavBytes[27].toInt() and 0xFF) shl 24)
        assertEquals(sr, headerSr)

        val (decoded, decodedSr) = WavCodec.decodePcm16MonoWav(wavBytes)
        assertEquals(sr, decodedSr)
        assertEquals(samples.size, decoded.size)
        for (i in samples.indices) {
            assertTrue(
                "Round-trip diff at $i exceeded 0.0002f: ${abs(samples[i] - decoded[i])}",
                abs(samples[i] - decoded[i]) < 0.0002f
            )
        }
    }

    @Test
    fun voiceEnrollmentValidateSampleEnforcesDurationAndRmsBounds() {
        val sr = 16000

        // Too short: 2.0s (< 2.5s)
        val tooShort = sineWave(freqHz = 300.0, amplitude = 0.20f, durationSec = 2.0, sampleRate = sr)
        val shortRes = VoiceEnrollmentManager.validateSample(tooShort, sr)
        assertFalse("< 2.5s sample must be rejected", shortRes.isValid)
        assertEquals(2000L, shortRes.durationMs)
        assertNotNull(shortRes.error)

        // Too long: 10.5s (> 10.0s)
        val tooLong = sineWave(freqHz = 300.0, amplitude = 0.20f, durationSec = 10.5, sampleRate = sr)
        val longRes = VoiceEnrollmentManager.validateSample(tooLong, sr)
        assertFalse("> 10.0s sample must be rejected", longRes.isValid)
        assertNotNull(longRes.error)

        // Silent / too quiet: 4.0s with RMS < 0.012f
        val silent = FloatArray(sr * 4)
        val silentRes = VoiceEnrollmentManager.validateSample(silent, sr)
        assertFalse("Silent buffer must be rejected", silentRes.isValid)
        assertNotNull(silentRes.error)

        val tooQuiet = sineWave(freqHz = 300.0, amplitude = 0.006f, durationSec = 4.0, sampleRate = sr)
        val quietRes = VoiceEnrollmentManager.validateSample(tooQuiet, sr)
        assertFalse("Buffer with RMS < 0.012f must be rejected (rms=${quietRes.rms})", quietRes.isValid)
        assertTrue(quietRes.rms < 0.012f)

        // Valid 4.0s speech buffer (RMS = 0.15 / sqrt(2) ~= 0.106f >= 0.012f)
        val validSpeech = sineWave(freqHz = 280.0, amplitude = 0.15f, durationSec = 4.0, sampleRate = sr)
        val validRes = VoiceEnrollmentManager.validateSample(validSpeech, sr)
        assertTrue("Valid 4.0s speech buffer must be accepted: ${validRes.error}", validRes.isValid)
        assertEquals(4000L, validRes.durationMs)
        assertTrue(validRes.rms >= 0.012f)
        assertNull(validRes.error)

        // Exact boundaries & invalid edge inputs (empty, NaN)
        assertFalse(VoiceEnrollmentManager.validateSample(FloatArray(0), sr).isValid)
        val nanBuffer = FloatArray(sr * 3) { Float.NaN }
        assertFalse("NaN buffer must be rejected safely", VoiceEnrollmentManager.validateSample(nanBuffer, sr).isValid)
        val exactMin = sineWave(freqHz = 280.0, amplitude = 0.10f, durationSec = 2.5, sampleRate = sr)
        assertTrue("Exact 2500ms buffer must be accepted", VoiceEnrollmentManager.validateSample(exactMin, sr).isValid)
        val exactMax = sineWave(freqHz = 280.0, amplitude = 0.10f, durationSec = 10.0, sampleRate = sr)
        assertTrue("Exact 10000ms buffer must be accepted", VoiceEnrollmentManager.validateSample(exactMax, sr).isValid)
    }

    @Test
    fun voiceEnrollmentPersistsAndReloadsWavViaWavCodecWithoutOverwritingOnInvalidTake() {
        val sr = 16000
        val voiceDir = tempFolder.newFolder("voiceprint")
        val targetFile = File(voiceDir, "voice_sample.wav")

        val validSpeech = sineWave(freqHz = 260.0, amplitude = 0.18f, durationSec = 4.0, sampleRate = sr)
        val (savedOk, savedState) = VoiceEnrollmentManager.saveValidatedSample(validSpeech, sr, targetFile)
        assertTrue(savedOk)
        assertTrue(savedState.isEnrolled)
        assertEquals(4000L, savedState.durationMs)
        assertTrue(savedState.rms >= 0.012f)
        assertEquals(targetFile.absolutePath, savedState.filePath)
        assertTrue(targetFile.exists())

        val reloadedState = VoiceEnrollmentManager.loadStateFromFile(targetFile)
        assertTrue(reloadedState.isEnrolled)
        assertEquals(4000L, reloadedState.durationMs)
        assertEquals(targetFile.absolutePath, reloadedState.filePath)

        val (decoded, decodedSr) = WavCodec.decodePcm16MonoWav(targetFile.readBytes())
        assertEquals(sr, decodedSr)
        assertEquals(validSpeech.size, decoded.size)

        // Failed re-enrollment (< 2.5s) must keep existing enrolled file intact
        val tooShort = sineWave(freqHz = 260.0, amplitude = 0.18f, durationSec = 1.0, sampleRate = sr)
        val (failedOk, afterFailedState) = VoiceEnrollmentManager.saveValidatedSample(tooShort, sr, targetFile)
        assertFalse(failedOk)
        assertTrue("Existing enrolled sample should remain enrolled", afterFailedState.isEnrolled)
        assertNotNull(afterFailedState.error)
        assertEquals(4000L, VoiceEnrollmentManager.loadStateFromFile(targetFile).durationMs)
    }

    @Test
    fun voiceRecorderSpectrumBandsTrackLowAndHighFrequenciesWithinUnitRange() {
        val sr = 16000
        val silenceBands = VoiceRecorder.computeSpectrumBands(FloatArray(512), sr)
        assertEquals(9, silenceBands.size)
        assertTrue(silenceBands.all { it == 0f })

        val lowTone = sineWave(freqHz = 200.0, amplitude = 0.25f, durationSec = 512.0 / sr, sampleRate = sr)
        val lowBands = VoiceRecorder.computeSpectrumBands(lowTone, sr)
        assertEquals(9, lowBands.size)
        assertTrue(lowBands.all { it in 0f..1f })
        assertTrue("200 Hz band[1]=${lowBands[1]} must dominate 3950 Hz band[7]=${lowBands[7]}", lowBands[1] > lowBands[7] * 3f)

        val highTone = sineWave(freqHz = 3950.0, amplitude = 0.25f, durationSec = 512.0 / sr, sampleRate = sr)
        val highBands = VoiceRecorder.computeSpectrumBands(highTone, sr)
        assertEquals(9, highBands.size)
        assertTrue(highBands.all { it in 0f..1f })
        assertTrue("3950 Hz band[7]=${highBands[7]} must dominate 200 Hz band[1]=${highBands[1]}", highBands[7] > highBands[1] * 3f)
    }

    @Test
    fun voiceRecorderPreservesRawAndEnhancedBuffersAndFlagsPureNoise() {
        val sr = 16000
        val recorder = VoiceRecorder()

        val rawSpeech = FloatArray(sr * 2) { i ->
            val rumble = 0.10f * sin(2.0 * PI * 140.0 * i / sr).toFloat()
            val voice = 0.08f * sin(2.0 * PI * 320.0 * i / sr).toFloat()
            rumble + voice
        }

        val mockDenoiser = object : NeuralDenoiserBackend {
            override fun denoise(samples: FloatArray, sampleRate: Int): Pair<FloatArray, String> {
                val cleaned = FloatArray(samples.size) { i ->
                    0.08f * sin(2.0 * PI * 320.0 * i / sr).toFloat()
                }
                return cleaned to "GTCRN"
            }
        }
        val mockVad = object : NeuralVadBackend {
            override fun extractSpeech(samples: FloatArray, sampleRate: Int): VadTrimResult {
                return VadTrimResult(samples = samples, speechDetected = true, speechFraction = 1.0f)
            }
        }

        val recorded = recorder.enhanceSamplesInternal(
            rawSamples = rawSpeech,
            config = AudioEnhanceConfig(
                noiseSuppression = true,
                boostLevel = VoiceBoostLevel.AUTO,
                noiseShieldMode = NoiseShieldMode.BALANCED_GTCRN
            ),
            denoiser = mockDenoiser,
            vad = mockVad
        )

        assertTrue(recorded.rawSamples.contentEquals(rawSpeech))
        assertFalse(recorded.enhancedSamples.contentEquals(recorded.rawSamples))
        assertTrue(recorded.diagnostics.speechDetected)
        assertEquals("GTCRN", recorded.diagnostics.activeEngineLabel)
        assertEquals(recorded.diagnostics.outputDurationMs, recorded.durationMs)

        // Pure noise rejection keeps rawSamples intact for inspection while marking speechDetected = false
        val pureNoise = FloatArray(sr) { i -> (0.002f * sin(2.0 * PI * 50.0 * i / sr)).toFloat() }
        val noiseDenoiser = object : NeuralDenoiserBackend {
            override fun denoise(samples: FloatArray, sampleRate: Int): Pair<FloatArray, String> {
                return FloatArray(samples.size) { idx -> samples[idx] * 0.4f } to "GTCRN"
            }
        }
        val silentVad = object : NeuralVadBackend {
            override fun extractSpeech(samples: FloatArray, sampleRate: Int): VadTrimResult {
                return VadTrimResult(samples = FloatArray(0), speechDetected = false, speechFraction = 0f)
            }
        }
        val noiseOnly = recorder.enhanceSamplesInternal(
            rawSamples = pureNoise,
            config = AudioEnhanceConfig(
                noiseSuppression = true,
                boostLevel = VoiceBoostLevel.AUTO,
                noiseShieldMode = NoiseShieldMode.BALANCED_GTCRN
            ),
            denoiser = noiseDenoiser,
            vad = silentVad
        )
        assertFalse(noiseOnly.diagnostics.speechDetected)
        assertTrue(noiseOnly.enhancedSamples.isEmpty())
        assertTrue(noiseOnly.rawSamples.contentEquals(pureNoise))
    }

    @Test
    fun pipelineAudioShieldGatingAndResultDiagnosticsContractHold() {
        assertFalse(
            WispPipeline.shouldUseNeuralShield(
                settings = AppSettings(noiseSuppression = true, noiseShieldMode = NoiseShieldMode.OFF),
                runAudioShield = true
            )
        )
        assertFalse(
            WispPipeline.shouldUseNeuralShield(
                settings = AppSettings(noiseSuppression = false, noiseShieldMode = NoiseShieldMode.SUBWAY_DPDFNET),
                runAudioShield = true
            )
        )
        assertFalse(
            WispPipeline.shouldUseNeuralShield(
                settings = AppSettings(noiseSuppression = true, noiseShieldMode = NoiseShieldMode.BALANCED_GTCRN),
                runAudioShield = false
            )
        )
        assertTrue(
            WispPipeline.shouldUseNeuralShield(
                settings = AppSettings(noiseSuppression = true, noiseShieldMode = NoiseShieldMode.CROWD_VOXLOCK),
                runAudioShield = true
            )
        )

        val diag = AudioDiagnostics(
            rawDurationMs = 3000L,
            outputDurationMs = 2400L,
            rawRms = 0.04f,
            outputRms = 0.16f,
            estimatedSnrGainDb = 14.5f,
            denoiseMs = 42L,
            vadMs = 11L,
            activeEngineLabel = "DPDFNet-2",
            speechDetected = true
        )
        val result = PipelineState.Result(
            rawText = "hello",
            polishedText = "Hello.",
            profile = StyleProfile(name = "Work", shortName = "Work", description = "", instruction = ""),
            durationMs = 2400L,
            sttMs = 180L,
            llmMs = 210L,
            backendSummary = "ONNX + LLM",
            usedLlm = true,
            autoInserted = true,
            autoCopied = true,
            modeTag = "Local",
            audioDiagnostics = diag
        )
        assertEquals(diag, result.audioDiagnostics)
        assertEquals(390L, result.totalProcessingMs)
    }

    @Test
    fun enhanceCapturedExecutesOffCallingThreadOnDefaultDispatcher() = runBlocking {
        val sr = 16000
        val callerThreadId = Thread.currentThread().id
        var denoiserThreadId = callerThreadId
        val recorder = VoiceRecorder()
        val speech = sineWave(freqHz = 300.0, amplitude = 0.12f, durationSec = 1.0, sampleRate = sr)

        val threadCheckingDenoiser = object : NeuralDenoiserBackend {
            override fun denoise(samples: FloatArray, sampleRate: Int): Pair<FloatArray, String> {
                denoiserThreadId = Thread.currentThread().id
                return samples.copyOf() to "GTCRN"
            }
        }
        val passVad = object : NeuralVadBackend {
            override fun extractSpeech(samples: FloatArray, sampleRate: Int): VadTrimResult {
                return VadTrimResult(samples = samples, speechDetected = true, speechFraction = 1.0f)
            }
        }

        val captured = recorder.enhanceCaptured(
            rawSamples = speech,
            config = AudioEnhanceConfig(
                noiseSuppression = true,
                boostLevel = VoiceBoostLevel.AUTO,
                noiseShieldMode = NoiseShieldMode.BALANCED_GTCRN
            ),
            denoiser = threadCheckingDenoiser,
            vad = passVad
        )

        assertNotEquals(
            "Neural denoiser must run on Dispatchers.Default worker thread, not caller thread",
            callerThreadId,
            denoiserThreadId
        )
        assertTrue(captured.diagnostics.speechDetected)
        assertEquals("GTCRN", captured.diagnostics.activeEngineLabel)
    }

    @Test
    fun audioPreviewPlayerInputGuardsAndLifecycleKeepIsPlayingFalse() {
        val player = AudioPreviewPlayer()
        assertFalse(player.isPlaying.value)

        player.playPcm(FloatArray(0), 16000)
        assertFalse("Empty buffer must not mark player as playing", player.isPlaying.value)

        val validSample = floatArrayOf(0.1f, -0.1f, 0.2f, -0.2f)
        player.playPcm(validSample, sampleRate = 0)
        assertFalse("Zero sampleRate must not mark player as playing", player.isPlaying.value)

        player.playPcm(validSample, sampleRate = -16000)
        assertFalse("Negative sampleRate must not mark player as playing", player.isPlaying.value)

        player.stop()
        assertFalse(player.isPlaying.value)

        player.release()
        assertFalse(player.isPlaying.value)
    }

    @Test
    fun audioPreviewPlayerDrainCalculationAndLifecycleStepEvaluation() {
        assertEquals(0L, AudioPreviewPlayer.computeMaxDrainWaitMs(0, 8192, 16000))
        assertEquals(0L, AudioPreviewPlayer.computeMaxDrainWaitMs(16000, 8192, 0))

        // 8192-byte buffer = 4096 frames = 256 ms at 16 kHz; + 350 ms margin = 606 ms
        assertEquals(606L, AudioPreviewPlayer.computeMaxDrainWaitMs(16000, 8192, 16000))
        // Short 100 ms clip (1600 frames) caps buffered frames to 1600 -> 100 + 350 = 450 ms
        assertEquals(450L, AudioPreviewPlayer.computeMaxDrainWaitMs(1600, 8192, 16000))
        // Huge buffer clamps safely at 3000 ms upper bound
        assertEquals(3000L, AudioPreviewPlayer.computeMaxDrainWaitMs(320000, 128000, 16000))

        // Active forward progress continues
        assertEquals(
            DrainStepResult.CONTINUE,
            AudioPreviewPlayer.evaluateDrainStep(
                headFrames = 2000L,
                targetFrames = 4096,
                lastHeadFrames = 1500L,
                elapsedSinceProgressMs = 20L,
                elapsedTotalMs = 120L,
                maxWaitMs = 606L
            )
        )
        // Reached target written frames -> COMPLETE
        assertEquals(
            DrainStepResult.COMPLETE,
            AudioPreviewPlayer.evaluateDrainStep(
                headFrames = 4096L,
                targetFrames = 4096,
                lastHeadFrames = 3800L,
                elapsedSinceProgressMs = 0L,
                elapsedTotalMs = 260L,
                maxWaitMs = 606L
            )
        )
        // Stalled head with zero progress past stall timeout -> STALLED
        assertEquals(
            DrainStepResult.STALLED,
            AudioPreviewPlayer.evaluateDrainStep(
                headFrames = 4032L,
                targetFrames = 4096,
                lastHeadFrames = 4032L,
                elapsedSinceProgressMs = 220L,
                elapsedTotalMs = 450L,
                maxWaitMs = 606L
            )
        )
        // Total wait exceeded maxWaitMs -> TIMED_OUT
        assertEquals(
            DrainStepResult.TIMED_OUT,
            AudioPreviewPlayer.evaluateDrainStep(
                headFrames = 3900L,
                targetFrames = 4096,
                lastHeadFrames = 3800L,
                elapsedSinceProgressMs = 15L,
                elapsedTotalMs = 606L,
                maxWaitMs = 606L
            )
        )
    }
}
