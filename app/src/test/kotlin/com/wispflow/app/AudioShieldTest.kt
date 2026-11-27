package com.wispflow.app

import com.wispflow.app.audio.AudioEnhanceConfig
import com.wispflow.app.audio.AudioEnhancer
import com.wispflow.app.audio.NeuralDenoiserBackend
import com.wispflow.app.audio.NeuralVadBackend
import com.wispflow.app.audio.NeuralVadTrimmer
import com.wispflow.app.audio.SherpaSpeechDenoiser
import com.wispflow.app.audio.VadTrimResult
import com.wispflow.app.data.DenoiserEngineKind
import com.wispflow.app.data.NoiseShieldMode
import com.wispflow.app.data.VoiceBoostLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class AudioShieldTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun rmsOf(samples: FloatArray, start: Int = 0, end: Int = samples.size): Float {
        if (end <= start) return 0f
        var sumSq = 0.0
        for (i in start until end) {
            val v = samples[i].toDouble()
            sumSq += v * v
        }
        return sqrt(sumSq / (end - start)).toFloat()
    }

    private fun sineWave(freqHz: Double, amplitude: Float, durationSec: Double, sampleRate: Int = 16000): FloatArray {
        val count = (sampleRate * durationSec).toInt()
        return FloatArray(count) { i ->
            (amplitude * sin(2.0 * PI * freqHz * i / sampleRate)).toFloat()
        }
    }

    @Test
    fun highPass80HzAttenuatesSubBassAndPreservesSpeechEnergy() {
        val sr = 16000
        val rumble = sineWave(freqHz = 35.0, amplitude = 0.25f, durationSec = 1.5, sampleRate = sr)
        val speechTone = sineWave(freqHz = 300.0, amplitude = 0.25f, durationSec = 1.5, sampleRate = sr)

        val filteredRumble = AudioEnhancer.applyHighPass80Hz(rumble, sr)
        val filteredSpeech = AudioEnhancer.applyHighPass80Hz(speechTone, sr)

        val steadyStart = sr / 2
        val rumbleInRms = rmsOf(rumble, steadyStart, rumble.size)
        val rumbleOutRms = rmsOf(filteredRumble, steadyStart, filteredRumble.size)
        val attenuationDb = 20.0 * log10((rumbleInRms / rumbleOutRms.coerceAtLeast(1e-7f)).toDouble())
        assertTrue(
            "35 Hz U-Bahn sub-bass rumble must be attenuated by >12 dB (was ${attenuationDb} dB)",
            attenuationDb > 12.0
        )

        val speechInRms = rmsOf(speechTone, steadyStart, speechTone.size)
        val speechOutRms = rmsOf(filteredSpeech, steadyStart, filteredSpeech.size)
        val energyRatio = (speechOutRms * speechOutRms) / (speechInRms * speechInRms)
        assertTrue(
            "300 Hz speech energy must stay >85% after 80 Hz HPF (was ${energyRatio * 100}%)",
            energyRatio > 0.85f
        )
    }

    @Test
    fun enhancePipelineFlagsPureNoiseAsNoSpeechDetected() {
        val sr = 16000
        val pureNoise = FloatArray(sr * 2) { i ->
            (0.008f * sin(2.0 * PI * 40.0 * i / sr) + 0.0025f * sin(2.0 * PI * 1800.0 * i / sr)).toFloat()
        }

        val mockDenoiser = object : NeuralDenoiserBackend {
            override fun denoise(samples: FloatArray, sampleRate: Int): Pair<FloatArray, String> {
                val residual = FloatArray(samples.size) { idx -> samples[idx] * 0.4f }
                return residual to "DPDFNet-2"
            }
        }
        val mockVad = object : NeuralVadBackend {
            override fun extractSpeech(samples: FloatArray, sampleRate: Int): VadTrimResult {
                return VadTrimResult(
                    samples = FloatArray(0),
                    speechDetected = false,
                    speechFraction = 0f
                )
            }
        }

        val result = AudioEnhancer.enhancePipeline(
            rawSamples = pureNoise,
            sampleRate = sr,
            config = AudioEnhanceConfig(
                noiseSuppression = true,
                boostLevel = VoiceBoostLevel.AUTO,
                noiseShieldMode = NoiseShieldMode.SUBWAY_DPDFNET
            ),
            denoiser = mockDenoiser,
            vad = mockVad
        )

        assertFalse("Pure low-RMS noise must return speechDetected == false", result.diagnostics.speechDetected)
        assertTrue("Pure noise output must be empty to prevent STT hallucination", result.samples.isEmpty())
        assertEquals(0L, result.diagnostics.outputDurationMs)
        assertEquals("DPDFNet-2", result.diagnostics.activeEngineLabel)
    }

    @Test
    fun enhancePipelineWhisperSafetyGuardPreservesAndBoostsQuietSpeech() {
        val sr = 16000
        // Peak amplitude for RMS = 0.012f sine is 0.012f * sqrt(2)
        val targetWhisperRms = 0.012f
        val quietWhisper = sineWave(
            freqHz = 320.0,
            amplitude = (targetWhisperRms * sqrt(2.0)).toFloat(),
            durationSec = 1.5,
            sampleRate = sr
        )

        val mockDenoiser = object : NeuralDenoiserBackend {
            override fun denoise(samples: FloatArray, sampleRate: Int): Pair<FloatArray, String> {
                return samples.copyOf() to "GTCRN"
            }
        }
        val mockVad = object : NeuralVadBackend {
            override fun extractSpeech(samples: FloatArray, sampleRate: Int): VadTrimResult {
                return VadTrimResult(
                    samples = FloatArray(0),
                    speechDetected = false,
                    speechFraction = 0f
                )
            }
        }

        val result = AudioEnhancer.enhancePipeline(
            rawSamples = quietWhisper,
            sampleRate = sr,
            config = AudioEnhanceConfig(
                noiseSuppression = true,
                boostLevel = VoiceBoostLevel.AUTO,
                noiseShieldMode = NoiseShieldMode.BALANCED_GTCRN
            ),
            denoiser = mockDenoiser,
            vad = mockVad
        )

        assertTrue("Quiet whisper (RMS ~0.012f) must be rescued by safety guard", result.diagnostics.speechDetected)
        assertEquals(quietWhisper.size, result.samples.size)
        assertTrue(
            "Boosted whisper RMS (${result.diagnostics.outputRms}) must exceed 0.10f",
            result.diagnostics.outputRms > 0.10f
        )
        val peak = result.samples.maxOfOrNull { abs(it) } ?: 0f
        assertTrue("Soft-knee limiter must keep peak < 0.99f (was $peak)", peak < 0.99f)
        assertTrue(AudioEnhancer.softLimit(10.0f) < 0.99f)
        assertTrue(AudioEnhancer.softLimit(-10.0f) > -0.99f)
    }

    @Test
    fun enhancePipelineComputesDiagnosticsAndSnrGainOnSpeechInSubwayNoise() {
        val sr = 16000
        val total = sr * 2
        val raw = FloatArray(total) { i ->
            val rumble = 0.12f * sin(2.0 * PI * 180.0 * i / sr).toFloat()
            val speech = if (i in (sr / 2) until (sr * 3 / 2)) {
                0.06f * sin(2.0 * PI * 340.0 * i / sr).toFloat()
            } else {
                0f
            }
            rumble + speech
        }

        val mockDenoiser = object : NeuralDenoiserBackend {
            override fun denoise(samples: FloatArray, sampleRate: Int): Pair<FloatArray, String> {
                // Simulate DPDFNet stripping 180 Hz rumble down to 0.002f while keeping 340 Hz speech
                val cleaned = FloatArray(samples.size) { i ->
                    val residual = 0.002f * sin(2.0 * PI * 180.0 * i / sr).toFloat()
                    val speech = if (i in (sr / 2) until (sr * 3 / 2)) {
                        0.06f * sin(2.0 * PI * 340.0 * i / sr).toFloat()
                    } else {
                        0f
                    }
                    residual + speech
                }
                return cleaned to "DPDFNet-2"
            }
        }
        val mockVad = object : NeuralVadBackend {
            override fun extractSpeech(samples: FloatArray, sampleRate: Int): VadTrimResult {
                val slice = samples.copyOfRange(sr / 2, sr * 3 / 2)
                return VadTrimResult(samples = slice, speechDetected = true, speechFraction = 0.5f)
            }
        }

        val result = AudioEnhancer.enhancePipeline(
            rawSamples = raw,
            sampleRate = sr,
            config = AudioEnhanceConfig(
                noiseSuppression = true,
                boostLevel = VoiceBoostLevel.AUTO,
                noiseShieldMode = NoiseShieldMode.SUBWAY_DPDFNET
            ),
            denoiser = mockDenoiser,
            vad = mockVad
        )

        val d = result.diagnostics
        assertEquals(2000L, d.rawDurationMs)
        assertEquals(1000L, d.outputDurationMs)
        assertTrue(d.speechDetected)
        assertEquals("DPDFNet-2", d.activeEngineLabel)
        assertTrue("Expected significant SNR gain (>10 dB), got ${d.estimatedSnrGainDb}", d.estimatedSnrGainDb > 10f)
        assertTrue(d.rawRms > 0f)
        assertTrue(d.outputRms > 0.10f)
        assertTrue(d.denoiseMs >= 0L)
        assertTrue(d.vadMs >= 0L)
    }

    @Test
    fun enhancePipelineSkipsDenoiserWhenShieldModeIsOff() {
        val sr = 16000
        val speech = sineWave(freqHz = 300.0, amplitude = 0.15f, durationSec = 0.5, sampleRate = sr)
        var denoiserCalled = false
        val mockDenoiser = object : NeuralDenoiserBackend {
            override fun denoise(samples: FloatArray, sampleRate: Int): Pair<FloatArray, String> {
                denoiserCalled = true
                return samples to "GTCRN"
            }
        }

        val result = AudioEnhancer.enhancePipeline(
            rawSamples = speech,
            sampleRate = sr,
            config = AudioEnhanceConfig(
                noiseSuppression = false,
                boostLevel = VoiceBoostLevel.OFF,
                noiseShieldMode = NoiseShieldMode.OFF
            ),
            denoiser = mockDenoiser,
            vad = null
        )

        assertFalse("Denoiser must not run when Audio Shield is OFF", denoiserCalled)
        assertEquals("Off", result.diagnostics.activeEngineLabel)
        assertEquals(speech.size, result.samples.size)
    }

    @Test
    fun resolveEffectiveEngineHandlesFallbacksAndMissingVoiceprintSafely() {
        val voxMissingPrint = SherpaSpeechDenoiser.resolveEffectiveEngine(
            requestedMode = NoiseShieldMode.CROWD_VOXLOCK,
            hasDpdfnet = false,
            hasVoxlock = true,
            hasVoiceSample = false
        )
        assertEquals(NoiseShieldMode.BALANCED_GTCRN, voxMissingPrint.effectiveMode)
        assertEquals(DenoiserEngineKind.GTCRN, voxMissingPrint.engineKind)
        assertTrue(voxMissingPrint.isFallback)
        assertEquals("GTCRN (fallback)", voxMissingPrint.label)

        val voxMissingModel = SherpaSpeechDenoiser.resolveEffectiveEngine(
            requestedMode = NoiseShieldMode.CROWD_VOXLOCK,
            hasDpdfnet = true,
            hasVoxlock = false,
            hasVoiceSample = true
        )
        assertEquals(NoiseShieldMode.BALANCED_GTCRN, voxMissingModel.effectiveMode)
        assertTrue(voxMissingModel.isFallback)
        assertEquals("GTCRN (fallback)", voxMissingModel.label)

        val voxReady = SherpaSpeechDenoiser.resolveEffectiveEngine(
            requestedMode = NoiseShieldMode.CROWD_VOXLOCK,
            hasDpdfnet = false,
            hasVoxlock = true,
            hasVoiceSample = true
        )
        assertEquals(NoiseShieldMode.CROWD_VOXLOCK, voxReady.effectiveMode)
        assertEquals(DenoiserEngineKind.VOXLOCK, voxReady.engineKind)
        assertFalse(voxReady.isFallback)
        assertEquals("VoxLock", voxReady.label)

        val dpdfMissing = SherpaSpeechDenoiser.resolveEffectiveEngine(
            requestedMode = NoiseShieldMode.SUBWAY_DPDFNET,
            hasDpdfnet = false,
            hasVoxlock = false,
            hasVoiceSample = false
        )
        assertEquals(NoiseShieldMode.BALANCED_GTCRN, dpdfMissing.effectiveMode)
        assertTrue(dpdfMissing.isFallback)
        assertEquals("GTCRN (fallback)", dpdfMissing.label)

        val dpdf2Ready = SherpaSpeechDenoiser.resolveEffectiveEngine(
            requestedMode = NoiseShieldMode.SUBWAY_DPDFNET,
            hasDpdfnet = true,
            hasVoxlock = false,
            hasVoiceSample = false,
            selectedDenoiserModelId = "dpdfnet-2"
        )
        assertEquals(NoiseShieldMode.SUBWAY_DPDFNET, dpdf2Ready.effectiveMode)
        assertEquals(DenoiserEngineKind.DPDFNET, dpdf2Ready.engineKind)
        assertFalse(dpdf2Ready.isFallback)
        assertEquals("DPDFNet-2", dpdf2Ready.label)

        val dpdf4Ready = SherpaSpeechDenoiser.resolveEffectiveEngine(
            requestedMode = NoiseShieldMode.SUBWAY_DPDFNET,
            hasDpdfnet = true,
            hasVoxlock = false,
            hasVoiceSample = false,
            selectedDenoiserModelId = "dpdfnet-4"
        )
        assertEquals("DPDFNet-4", dpdf4Ready.label)

        val gtcrn = SherpaSpeechDenoiser.resolveEffectiveEngine(
            requestedMode = NoiseShieldMode.BALANCED_GTCRN,
            hasDpdfnet = true,
            hasVoxlock = true,
            hasVoiceSample = true
        )
        assertEquals(NoiseShieldMode.BALANCED_GTCRN, gtcrn.effectiveMode)
        assertFalse(gtcrn.isFallback)
        assertEquals("GTCRN", gtcrn.label)

        val off = SherpaSpeechDenoiser.resolveEffectiveEngine(
            requestedMode = NoiseShieldMode.OFF,
            hasDpdfnet = true,
            hasVoxlock = true,
            hasVoiceSample = true
        )
        assertEquals(NoiseShieldMode.OFF, off.effectiveMode)
        assertNull(off.engineKind)
        assertFalse(off.isFallback)
        assertEquals("Off", off.label)
    }

    @Test
    fun denoiserCacheKeyInvalidatesOnVoiceSampleModification() {
        val sampleFile = tempFolder.newFile("voice_sample.wav")
        sampleFile.writeBytes(ByteArray(128))
        assertTrue(sampleFile.setLastModified(1_700_000_000_000L))
        val key1 = SherpaSpeechDenoiser.buildCacheKey(
            effectiveMode = NoiseShieldMode.CROWD_VOXLOCK,
            modelPath = "/models/voxlock-int8",
            voiceSampleFile = sampleFile
        )

        assertTrue(sampleFile.setLastModified(1_700_000_005_000L))
        val key2 = SherpaSpeechDenoiser.buildCacheKey(
            effectiveMode = NoiseShieldMode.CROWD_VOXLOCK,
            modelPath = "/models/voxlock-int8",
            voiceSampleFile = sampleFile
        )
        assertNotEquals(key1, key2)
    }

    @Test
    fun neuralVadSegmentAssemblyPadsMergesOverlapsAndGuardsWhispers() {
        val sr = 16000
        val input = FloatArray(sr * 3) { i -> (i % 100) * 0.0001f }
        // Two segments separated by 2000 samples (125 ms) — 220 ms padding (3520 samples) overlaps!
        val assembled = NeuralVadTrimmer.assembleSpeechSegments(
            samples = input,
            sampleRate = sr,
            segments = listOf(16000 to 24000, 26000 to 32000)
        )
        assertTrue(assembled.speechDetected)
        // Merged range is [16000 - 3520, 32000 + 3520) = [12480, 35520) => 23040 samples
        assertEquals(23040, assembled.samples.size)
        assertEquals(input[12480], assembled.samples[0], 1e-6f)
        assertEquals(input[35519], assembled.samples.last(), 1e-6f)

        val lowNoise = sineWave(freqHz = 100.0, amplitude = 0.002f, durationSec = 1.0, sampleRate = sr)
        val emptyNoiseResult = NeuralVadTrimmer.assembleSpeechSegments(
            samples = lowNoise,
            sampleRate = sr,
            segments = emptyList()
        )
        assertFalse(emptyNoiseResult.speechDetected)
        assertTrue(emptyNoiseResult.samples.isEmpty())

        val quietWhisper = sineWave(
            freqHz = 300.0,
            amplitude = (0.012f * sqrt(2.0)).toFloat(),
            durationSec = 1.0,
            sampleRate = sr
        )
        val whisperResult = NeuralVadTrimmer.assembleSpeechSegments(
            samples = quietWhisper,
            sampleRate = sr,
            segments = emptyList()
        )
        assertTrue(whisperResult.speechDetected)
        assertEquals(quietWhisper.size, whisperResult.samples.size)
    }

    @Test
    fun stage4SnrGuardCapsResidualNoiseWithoutDoubleDiscount() {
        val sr = 16000
        val total = sr * 2 // 0.5s noise (0.02f RMS), 1.0s speech (0.033f RMS), 0.5s noise (0.02f RMS)
        val denoisedSignal = FloatArray(total) { i ->
            if (i in (sr / 2) until (sr * 3 / 2)) {
                (0.033f * sqrt(2.0) * sin(2.0 * PI * 350.0 * i / sr)).toFloat()
            } else {
                (0.020f * sqrt(2.0) * sin(2.0 * PI * 500.0 * i / sr)).toFloat()
            }
        }

        val mockDenoiser = object : NeuralDenoiserBackend {
            override fun denoise(samples: FloatArray, sampleRate: Int): Pair<FloatArray, String> {
                return denoisedSignal.copyOf() to "GTCRN"
            }
        }
        val mockVad = object : NeuralVadBackend {
            override fun extractSpeech(samples: FloatArray, sampleRate: Int): VadTrimResult {
                return VadTrimResult(samples = samples, speechDetected = true, speechFraction = 0.5f)
            }
        }

        val result = AudioEnhancer.enhancePipeline(
            rawSamples = denoisedSignal,
            sampleRate = sr,
            config = AudioEnhanceConfig(
                noiseSuppression = true,
                boostLevel = VoiceBoostLevel.AUTO,
                noiseShieldMode = NoiseShieldMode.BALANCED_GTCRN
            ),
            denoiser = mockDenoiser,
            vad = mockVad
        )

        // With residualNoise = 0.02f and noiseCapTarget = 0.08f (AUTO), gain must be capped <= 4.0x
        val trailingNoiseRms = rmsOf(result.samples, sr * 3 / 2 + 160, result.samples.size - 160)
        val measuredGain = trailingNoiseRms / 0.020f
        assertTrue(
            "Stage 4 SNR guard must cap gain <= 4.05x for 0.02f residual noise (was ${measuredGain}x)",
            measuredGain <= 4.05f
        )
        assertTrue(
            "Residual background noise must stay <= 0.085f (was $trailingNoiseRms)",
            trailingNoiseRms <= 0.085f
        )
    }
}
