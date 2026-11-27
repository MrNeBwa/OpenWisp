package com.wispflow.app

import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wispflow.app.ai.PromptBuilder
import com.wispflow.app.ai.RuleBasedCleaner
import com.wispflow.app.ai.SherpaSttEngine
import com.wispflow.app.audio.AudioEnhanceConfig
import com.wispflow.app.audio.AudioEnhancer
import com.wispflow.app.audio.NeuralVadTrimmer
import com.wispflow.app.audio.SherpaSpeechDenoiser
import com.wispflow.app.audio.WavCodec
import com.wispflow.app.data.AppSettings
import com.wispflow.app.data.DeviceCapabilities
import com.wispflow.app.data.GermanFormality
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.data.NoiseShieldMode
import com.wispflow.app.data.SttEngineKind
import com.wispflow.app.data.VoiceBoostLevel
import com.wispflow.llama.LlamaEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * Real-hardware on-device verification & benchmark suite.
 * Runs bundled GTCRN + TEN-VAD on any Android device, and benchmarks optional downloaded
 * DPDFNet-2, NVIDIA Canary 180M Flash INT8, and Qwen3.5-0.8B Q4_K_M when present in app storage.
 */
@RunWith(AndroidJUnit4::class)
class OnDeviceHardwareBenchmarkTest {

    companion object {
        private const val TAG = "WispBench"
    }

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun benchmarkDeviceCapabilitiesAndBundledAudioShield() {
        val profile = DeviceCapabilities.inspect(context)
        Log.i(
            TAG,
            "DEVICE: totalRam=${profile.totalRamMb}MB avail=${profile.availRamMb}MB " +
                "cores=${profile.totalCores} (big=${profile.bigCores}) " +
                "dotProd=${profile.hasDotProd} i8mm=${profile.hasI8mm} tier=${profile.ramTier} " +
                "recStt=${profile.recommendedSttId} recLlm=${profile.recommendedLlmId} ctx=${profile.recommendedContextSize}"
        )
        assertTrue(profile.totalRamMb > 1000)

        // Load real noisy speech wav if pushed to bench_audio, else synthesize realistic 4s noisy speech
        val wavFile = File(ModelCatalog.modelsDir(context), "bench_audio/inp_16k.wav")
        val rawSamples: FloatArray = if (wavFile.exists()) {
            WavCodec.decodePcm16MonoWav(wavFile.readBytes()).first
        } else {
            FloatArray(16000 * 4) { i ->
                val rumble = 0.14f * sin(2.0 * PI * 55.0 * i / 16000.0).toFloat()
                val speech = if (i in 12000 until 52000) {
                    0.18f * sin(2.0 * PI * 280.0 * i / 16000.0).toFloat() +
                        0.08f * sin(2.0 * PI * 860.0 * i / 16000.0).toFloat()
                } else 0f
                (rumble + speech).coerceIn(-1f, 1f)
            }
        }
        val audioSec = rawSamples.size / 16000.0

        // 1. Bundled GTCRN + TEN-VAD
        val gtcrnBackend = SherpaSpeechDenoiser.backendFor(context, NoiseShieldMode.BALANCED_GTCRN, "dpdfnet-2", threads = 2)
        val vadBackend = NeuralVadTrimmer.backendFor(context)
        val gtcrnRes = AudioEnhancer.enhancePipeline(
            rawSamples = rawSamples,
            sampleRate = 16000,
            config = AudioEnhanceConfig(noiseSuppression = true, boostLevel = VoiceBoostLevel.AUTO, noiseShieldMode = NoiseShieldMode.BALANCED_GTCRN),
            denoiser = gtcrnBackend,
            vad = vadBackend
        )
        Log.i(
            TAG,
            String.format(
                "BENCH_GTCRN: audio=%.2fs engine=%s denoiseMs=%d vadMs=%d rtf=%.3f snrGainDb=%.1f speech=%b outSec=%.2f",
                audioSec,
                gtcrnRes.diagnostics.activeEngineLabel,
                gtcrnRes.diagnostics.denoiseMs,
                gtcrnRes.diagnostics.vadMs,
                gtcrnRes.diagnostics.denoiseMs / (audioSec * 1000.0),
                gtcrnRes.diagnostics.estimatedSnrGainDb,
                gtcrnRes.diagnostics.speechDetected,
                gtcrnRes.diagnostics.outputDurationMs / 1000.0
            )
        )
        assertTrue("GTCRN engine must run cleanly", gtcrnRes.diagnostics.activeEngineLabel.contains("GTCRN"))
        if (wavFile.exists()) {
            assertTrue("Speech should be detected on real speech clip", gtcrnRes.diagnostics.speechDetected)
        }

        // 2. Pure U-Bahn rumble must be rejected as non-speech by bundled TEN-VAD + GTCRN
        val pureRumble = FloatArray(16000 * 3) { i ->
            (0.18f * sin(2.0 * PI * 48.0 * i / 16000.0) +
                0.08f * sin(2.0 * PI * 110.0 * i / 16000.0)).toFloat()
        }
        val rumbleRes = AudioEnhancer.enhancePipeline(
            rawSamples = pureRumble,
            sampleRate = 16000,
            config = AudioEnhanceConfig(noiseSuppression = true, boostLevel = VoiceBoostLevel.AUTO, noiseShieldMode = NoiseShieldMode.BALANCED_GTCRN),
            denoiser = gtcrnBackend,
            vad = vadBackend
        )
        Log.i(
            TAG,
            "BENCH_PURE_RUMBLE: speechDetected=${rumbleRes.diagnostics.speechDetected} rawRms=${rumbleRes.diagnostics.rawRms} outRms=${rumbleRes.diagnostics.outputRms}"
        )
        assertFalse("Pure low-frequency subway rumble must be rejected as non-speech", rumbleRes.diagnostics.speechDetected)

        // 3. Optional DPDFNet-2 subway shield benchmark
        val dpdfFile = File(ModelCatalog.modelsDir(context), "dpdfnet2.onnx")
        if (dpdfFile.exists() && dpdfFile.length() > 5_000_000L) {
            val dpdfBackend = SherpaSpeechDenoiser.backendFor(context, NoiseShieldMode.SUBWAY_DPDFNET, "dpdfnet-2", threads = 2)
            val dpdfRes = AudioEnhancer.enhancePipeline(
                rawSamples = rawSamples,
                sampleRate = 16000,
                config = AudioEnhanceConfig(noiseSuppression = true, boostLevel = VoiceBoostLevel.AUTO, noiseShieldMode = NoiseShieldMode.SUBWAY_DPDFNET),
                denoiser = dpdfBackend,
                vad = vadBackend
            )
            Log.i(
                TAG,
                String.format(
                    "BENCH_DPDFNET2: audio=%.2fs engine=%s denoiseMs=%d vadMs=%d rtf=%.3f snrGainDb=%.1f speech=%b outSec=%.2f",
                    audioSec,
                    dpdfRes.diagnostics.activeEngineLabel,
                    dpdfRes.diagnostics.denoiseMs,
                    dpdfRes.diagnostics.vadMs,
                    dpdfRes.diagnostics.denoiseMs / (audioSec * 1000.0),
                    dpdfRes.diagnostics.estimatedSnrGainDb,
                    dpdfRes.diagnostics.speechDetected,
                    dpdfRes.diagnostics.outputDurationMs / 1000.0
                )
            )
            assertTrue("DPDFNet-2 should run when downloaded", dpdfRes.diagnostics.activeEngineLabel.contains("DPDFNet"))
        }

        SherpaSpeechDenoiser.release()
        NeuralVadTrimmer.release()

        // 4. Verify RuleBasedCleaner regexes compile & run cleanly on Android ART ICU across EN/DE/RU
        val defaultSettings = AppSettings()
        val deCleaned = RuleBasedCleaner.clean(
            "Ähm, ich bin um fünf Uhr in der U-Bahn und habe halt quasi die Fähigkeit überprüft.",
            defaultSettings.activeProfile(),
            defaultSettings.styleTraits
        )
        assertFalse("German filler 'Ähm' must be removed on Android ICU", deCleaned.contains("Ähm", ignoreCase = true))
        assertTrue("German preposition 'um' must be preserved", deCleaned.contains("um fünf"))
        assertTrue("German umlaut word 'Fähigkeit' must stay intact", deCleaned.contains("Fähigkeit"))
        val ruCleaned = RuleBasedCleaner.clean(
            "Эм, привет, ну типа встретимся завтра.",
            defaultSettings.activeProfile(),
            defaultSettings.styleTraits
        )
        assertFalse("Russian filler 'Эм' must be removed on Android ICU", ruCleaned.contains("Эм", ignoreCase = true))
        assertTrue("Russian message content must be preserved", ruCleaned.contains("встретимся"))
    }

    @Test
    fun benchmarkCanary180mFlashSttAndQwen35Llm() = runBlocking {
        val canarySpec = ModelCatalog.findById("canary-180m-flash-int8")!!
        val qwenSpec = ModelCatalog.findById("qwen3.5-0.8b-q4_k_m")!!
        val wavFile = File(ModelCatalog.modelsDir(context), "bench_audio/inp_16k.wav")
        assumeTrue("Canary 180M Flash not present", ModelCatalog.isDownloaded(context, canarySpec))
        assumeTrue("Qwen 3.5 0.8B not present", ModelCatalog.isDownloaded(context, qwenSpec))
        assumeTrue("Benchmark WAV not present", wavFile.exists())

        val profile = DeviceCapabilities.inspect(context)
        val rawSamples = WavCodec.decodePcm16MonoWav(wavFile.readBytes()).first
        val audioSec = rawSamples.size / 16000.0

        // Denoise first with DPDFNet-2 if available else GTCRN
        val shieldMode = if (File(ModelCatalog.modelsDir(context), "dpdfnet2.onnx").exists()) {
            NoiseShieldMode.SUBWAY_DPDFNET
        } else {
            NoiseShieldMode.BALANCED_GTCRN
        }
        val denoised = AudioEnhancer.enhancePipeline(
            rawSamples = rawSamples,
            sampleRate = 16000,
            config = AudioEnhanceConfig(noiseSuppression = true, boostLevel = VoiceBoostLevel.AUTO, noiseShieldMode = shieldMode),
            denoiser = SherpaSpeechDenoiser.backendFor(context, shieldMode, "dpdfnet-2", threads = 2),
            vad = NeuralVadTrimmer.backendFor(context)
        )

        // Load & benchmark NVIDIA Canary 180M Flash INT8 (EN)
        val canaryDir = ModelCatalog.dirFor(context, canarySpec)
        val tSttLoad0 = System.currentTimeMillis()
        val sttLoaded = SherpaSttEngine.loadModel(
            modelId = canarySpec.id,
            engineKind = SttEngineKind.SHERPA_NEMO_CANARY,
            modelDir = canaryDir,
            threads = profile.recommendedThreads,
            language = "en"
        )
        val sttLoadMs = System.currentTimeMillis() - tSttLoad0
        assertTrue("Canary 180M Flash must load cleanly on SM7150", sttLoaded)

        val rawTranscript = SherpaSttEngine.transcribe(rawSamples)
        val rawSttMs = SherpaSttEngine.lastElapsedMs
        val cleanTranscript = SherpaSttEngine.transcribe(denoised.samples)
        val cleanSttMs = SherpaSttEngine.lastElapsedMs

        // Verify live language reconfiguration to German works cleanly
        val deLoaded = SherpaSttEngine.loadModel(
            modelId = canarySpec.id,
            engineKind = SttEngineKind.SHERPA_NEMO_CANARY,
            modelDir = canaryDir,
            threads = profile.recommendedThreads,
            language = "de"
        )
        assertTrue("Canary live DE switch must succeed", deLoaded)

        Log.i(
            TAG,
            String.format(
                "BENCH_CANARY180M: loadMs=%d audio=%.2fs rawSttMs=%d cleanSttMs=%d rtf=%.3f | raw='%s' | clean='%s'",
                sttLoadMs,
                audioSec,
                rawSttMs,
                cleanSttMs,
                cleanSttMs / (audioSec * 1000.0),
                rawTranscript,
                cleanTranscript
            )
        )
        assertTrue("Canary transcript should be non-empty", cleanTranscript.isNotBlank())

        // Benchmark Qwen 3.5 0.8B Q4_K_M on SM7150 (armv8.2-a+fp16+dotprod + Q8_0 KV cache)
        val llmFile = ModelCatalog.fileFor(context, qwenSpec)
        val tLlmLoad0 = System.currentTimeMillis()
        val llmLoaded = LlamaEngine.loadModel(
            modelPath = llmFile.absolutePath,
            contextSize = profile.recommendedContextSize,
            threads = profile.recommendedThreads,
            useGpu = false,
            quantizeKvCache = true
        )
        val llmLoadMs = System.currentTimeMillis() - tLlmLoad0
        assertTrue("Qwen3.5-0.8B must load without SIGILL or OOM on SM7150", llmLoaded)

        val enSettings = AppSettings(language = "en", germanFormality = GermanFormality.AUTO)
        val enPrompt = PromptBuilder.buildLlmPrompt(
            "uh hey sorry I am stuck on the U8 train near Hermannplatz oh wait no actually Kottbusser Tor I will be there in ten minutes",
            enSettings.activeProfile(),
            enSettings,
            isQwen3Thinking = true
        )
        val tWarmEn0 = System.currentTimeMillis()
        LlamaEngine.warmupSystemPrompt(enPrompt.systemPrompt)
        val enWarmupMs = System.currentTimeMillis() - tWarmEn0
        val enRawOut = LlamaEngine.generate(
            systemPrompt = enPrompt.systemPrompt,
            userPrompt = enPrompt.userPrompt,
            assistantPrefill = enPrompt.assistantPrefill,
            maxTokens = 128,
            temperature = 0.2f
        )
        val enLlmMs = LlamaEngine.lastElapsedMs()
        val enPolished = PromptBuilder.cleanLlmOutput(enRawOut, enSettings.activeProfile(), enSettings)

        val deSieSettings = AppSettings(language = "de", germanFormality = GermanFormality.SIE)
        val dePrompt = PromptBuilder.buildLlmPrompt(
            "ähm guten Tag kannst du mir halt bitte noch den Vertrag für Montag schicken also am besten bis siebzehn Uhr",
            deSieSettings.activeProfile(),
            deSieSettings,
            isQwen3Thinking = true
        )
        LlamaEngine.warmupSystemPrompt(dePrompt.systemPrompt)
        val deRawOut = LlamaEngine.generate(
            systemPrompt = dePrompt.systemPrompt,
            userPrompt = dePrompt.userPrompt,
            assistantPrefill = dePrompt.assistantPrefill,
            maxTokens = 128,
            temperature = 0.2f
        )
        val deLlmMs = LlamaEngine.lastElapsedMs()
        val dePolished = PromptBuilder.cleanLlmOutput(deRawOut, deSieSettings.activeProfile(), deSieSettings)

        val memInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memInfo)
        val totalPssMb = memInfo.totalPss / 1024

        Log.i(
            TAG,
            "BENCH_QWEN35_0.8B: loadMs=$llmLoadMs warmupMs=$enWarmupMs ctx=${profile.recommendedContextSize} threads=${profile.recommendedThreads} " +
                "enMs=$enLlmMs deMs=$deLlmMs totalPssMb=${totalPssMb}MB | en='$enPolished' | deSie='$dePolished'"
        )
        assertTrue("EN polished output should be non-empty", enPolished.isNotBlank())
        assertTrue("DE polished output should be non-empty", dePolished.isNotBlank())

        LlamaEngine.release()
        SherpaSttEngine.release()
        SherpaSpeechDenoiser.release()
        NeuralVadTrimmer.release()
    }
}
