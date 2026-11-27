package com.wispflow.app

import com.wispflow.app.ai.CloudConfig
import com.wispflow.app.ai.CloudFailureStage
import com.wispflow.app.ai.CloudLlmProvider
import com.wispflow.app.ai.CloudSttProvider
import com.wispflow.app.ai.DictationMode
import com.wispflow.app.ai.DictationRouter
import com.wispflow.app.ai.ExecutionPlan
import com.wispflow.app.ai.LlmRoute
import com.wispflow.app.ai.SttRoute
import com.wispflow.app.ai.cloud.OpenAiCompatibleClient
import com.wispflow.app.ai.stt.LiveSystemSpeechEngine
import com.wispflow.app.audio.WavCodec
import com.wispflow.app.data.AppSettings
import com.wispflow.app.data.AppThemeId
import com.wispflow.app.data.GermanFormality
import com.wispflow.app.data.NoiseShieldMode
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class CloudAndPrivacyRoutingTest {

    @Test
    fun liveSystemSpeechMapsBcp47TagsAndStitchesMultiPauseSegments() {
        assertEquals("en-US", LiveSystemSpeechEngine.mapLanguageTag("en", "de-DE"))
        assertEquals("de-DE", LiveSystemSpeechEngine.mapLanguageTag("de", "en-US"))
        assertEquals("ru-RU", LiveSystemSpeechEngine.mapLanguageTag("ru", "en-US"))
        assertEquals("pl-PL", LiveSystemSpeechEngine.mapLanguageTag("pl", "en-US"))
        assertEquals("de-DE", LiveSystemSpeechEngine.mapLanguageTag("auto", "de-DE"))
        assertEquals("en-US", LiveSystemSpeechEngine.mapLanguageTag("auto", "en-US"))

        assertEquals(
            "Erster Satz. Zweiter Teil",
            LiveSystemSpeechEngine.stitchTranscript(listOf("Erster Satz.", "  "), "Zweiter Teil")
        )
        assertEquals(
            "Nur ein Segment",
            LiveSystemSpeechEngine.stitchTranscript(listOf("Nur ein Segment"), "   ")
        )
    }

    @Test
    fun openAiClientParsesValidUmlautAndEscapedJsonAndRejectsMalformed() {
        val validStt = """{"text": "  \"Grüße\" aus München — äöüß test!  "}"""
        assertEquals(
            "\"Grüße\" aus München — äöüß test!",
            OpenAiCompatibleClient.parseTranscriptionJson(validStt)
        )

        val validChat = """
            {
              "id": "chatcmpl-123",
              "choices": [
                {
                  "index": 0,
                  "message": {
                    "role": "assistant",
                    "content": "Können wir \"morgen\" über äöüß sprechen?"
                  }
                }
              ]
            }
        """.trimIndent()
        assertEquals(
            "Können wir \"morgen\" über äöüß sprechen?",
            OpenAiCompatibleClient.parseChatCompletionJson(validChat)
        )

        val malformedSttInputs = listOf(
            "",
            "{not valid json",
            "<html><body>502 Bad Gateway</body></html>",
            "{}",
            """{"text": null}""",
            """{"error": {"message": "Invalid API key"}}"""
        )
        for (bad in malformedSttInputs) {
            try {
                OpenAiCompatibleClient.parseTranscriptionJson(bad)
                fail("Expected IOException for malformed STT JSON: $bad")
            } catch (_: IOException) {
                // expected
            }
        }

        val malformedChatInputs = listOf(
            "",
            "{broken",
            "{}",
            """{"choices": []}""",
            """{"choices": [{"message": {}}]}""",
            """{"error": {"message": "Rate limit exceeded"}}"""
        )
        for (bad in malformedChatInputs) {
            try {
                OpenAiCompatibleClient.parseChatCompletionJson(bad)
                fail("Expected IOException for malformed Chat JSON: $bad")
            } catch (_: IOException) {
                // expected
            }
        }
    }

    @Test
    fun wavCodecAndOpenAiHttpClientWorkEndToEndWithLocalMockServer() = runBlocking {
        val sr = 16000
        val samples = FloatArray(400) { i -> 0.5f * sin(2.0 * PI * 440.0 * i / sr).toFloat() }
        val wavBytes = WavCodec.encodePcm16MonoWav(samples, sr)
        assertEquals("RIFF", String(wavBytes.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WAVE", String(wavBytes.copyOfRange(8, 12), Charsets.US_ASCII))
        val (decoded, decodedSr) = WavCodec.decodePcm16MonoWav(wavBytes)
        assertEquals(sr, decodedSr)
        assertEquals(samples.size, decoded.size)
        for (i in samples.indices) {
            assertTrue("Sample $i round-trip diff too large", abs(samples[i] - decoded[i]) < 0.0002f)
        }

        val multipart = OpenAiCompatibleClient.buildMultipartWhisperBody(
            boundary = "wisp-test-boundary",
            model = "whisper-large-v3-turbo",
            wavBytes = wavBytes,
            language = "de",
            prompt = "OpenWisp, U-Bahn"
        )
        val multipartAscii = String(multipart, Charsets.UTF_8)
        assertTrue(multipartAscii.contains("--wisp-test-boundary\r\n"))
        assertTrue(multipartAscii.contains("name=\"model\"\r\n\r\nwhisper-large-v3-turbo\r\n"))
        assertTrue(multipartAscii.contains("name=\"language\"\r\n\r\nde\r\n"))
        assertTrue(multipartAscii.contains("name=\"prompt\"\r\n\r\nOpenWisp, U-Bahn\r\n"))
        assertTrue(multipartAscii.contains("name=\"file\"; filename=\"audio.wav\""))
        assertTrue(multipartAscii.endsWith("--wisp-test-boundary--\r\n"))
        assertTrue(
            "Raw WAV bytes must be embedded verbatim inside multipart payload",
            containsBytes(multipart, wavBytes)
        )

        val autoLangMultipart = String(
            OpenAiCompatibleClient.buildMultipartWhisperBody(
                boundary = "b2",
                model = "whisper-1",
                wavBytes = wavBytes,
                language = "auto",
                prompt = ""
            ),
            Charsets.UTF_8
        )
        assertFalse("language=auto should be omitted for Whisper API", autoLangMultipart.contains("name=\"language\""))

        var capturedAuthHeader = ""
        val (server, thread) = startMockHttpServer { path, headers, body, out ->
            capturedAuthHeader = headers["authorization"].orEmpty()
            when (path) {
                "/v1/audio/transcriptions" -> {
                    assertTrue(body.isNotEmpty())
                    val resp = """{"text": "Hallo aus der U-Bahn."}"""
                    writeJsonResponse(out, 200, "OK", resp)
                }

                "/v1/chat/completions" -> {
                    val reqJson = String(body, Charsets.UTF_8)
                    assertTrue(reqJson.contains("qwen2.5:3b"))
                    val resp = """{"choices":[{"message":{"role":"assistant","content":"Hallo aus der U-Bahn!"}}]}"""
                    writeJsonResponse(out, 200, "OK", resp)
                }

                else -> {
                    writeJsonResponse(out, 503, "Service Unavailable", """{"error":{"message":"down"}}""")
                }
            }
        }

        try {
            val baseUrl = "http://127.0.0.1:${server.localPort}/v1"

            val sttResult = OpenAiCompatibleClient.transcribeWav(
                baseUrl = baseUrl,
                apiKey = "secret-stt-key",
                model = "whisper-large-v3-turbo",
                wavBytes = wavBytes,
                language = "de",
                prompt = "U-Bahn"
            )
            assertTrue(sttResult.isSuccess)
            assertEquals("Hallo aus der U-Bahn.", sttResult.getOrNull())
            assertEquals("Bearer secret-stt-key", capturedAuthHeader)

            val samplesResult = OpenAiCompatibleClient.transcribeSamples(
                baseUrl = "$baseUrl/",
                apiKey = "secret-stt-key",
                model = "whisper-large-v3-turbo",
                samples = samples,
                sampleRate = sr,
                language = "de-DE",
                prompt = ""
            )
            assertTrue(samplesResult.isSuccess)
            assertEquals("Hallo aus der U-Bahn.", samplesResult.getOrNull())

            val llmResult = OpenAiCompatibleClient.polishText(
                baseUrl = baseUrl,
                apiKey = "",
                model = "qwen2.5:3b",
                systemPrompt = "Clean up dictation.",
                userPrompt = "<speech>hallo aus der u bahn</speech>"
            )
            assertTrue(llmResult.isSuccess)
            assertEquals("Hallo aus der U-Bahn!", llmResult.getOrNull())
            assertEquals("", capturedAuthHeader)

            val failedResult = OpenAiCompatibleClient.polishText(
                baseUrl = "http://127.0.0.1:${server.localPort}/broken",
                apiKey = "",
                model = "qwen2.5:3b",
                systemPrompt = "sys",
                userPrompt = "usr"
            )
            assertTrue(failedResult.isFailure)
        } finally {
            server.close()
            thread.join(1_000L)
        }
    }

    @Test
    fun dictationRouterEnforcesLocalPrivacyLiveSystemAndDecoupledCloudWithFallback() {
        // 1. LOCAL_OFFLINE with hasLocalStt = false -> SetupRequired, NEVER LiveSystem or network
        val offlineEmptySettings = AppSettings(dictationMode = DictationMode.LOCAL_OFFLINE)
        val setupPlan = DictationRouter.planExecution(
            settings = offlineEmptySettings,
            hasLocalStt = false,
            hasLocalLlm = false,
            recommendedSttModelId = "canary-180m-flash-int8"
        )
        assertTrue(setupPlan is ExecutionPlan.RequireLocalModelSetup)
        setupPlan as ExecutionPlan.RequireLocalModelSetup
        assertEquals("canary-180m-flash-int8", setupPlan.recommendedModelId)

        // LOCAL_OFFLINE with local STT + LLM
        val offlineReadyPlan = DictationRouter.planExecution(
            settings = offlineEmptySettings.copy(useLlmCleanup = true),
            hasLocalStt = true,
            hasLocalLlm = true
        )
        assertTrue(offlineReadyPlan is ExecutionPlan.Execute)
        offlineReadyPlan as ExecutionPlan.Execute
        assertEquals(SttRoute.LocalEngine, offlineReadyPlan.sttRoute)
        assertEquals(LlmRoute.LocalEngine, offlineReadyPlan.llmRoute)
        assertFalse(offlineReadyPlan.allowNetwork)
        assertEquals("Local", offlineReadyPlan.modeTag)
        assertFalse(offlineReadyPlan.usedOfflineFallback)

        // 2. LIVE_SYSTEM with livePolishWithLocalLlm = false -> LiveSystem -> RuleBased
        val liveSettings = AppSettings(
            dictationMode = DictationMode.LIVE_SYSTEM,
            livePolishWithLocalLlm = false,
            useLlmCleanup = true
        )
        val livePlan = DictationRouter.planExecution(
            settings = liveSettings,
            hasLocalStt = false,
            hasLocalLlm = true
        )
        assertTrue(livePlan is ExecutionPlan.Execute)
        livePlan as ExecutionPlan.Execute
        assertEquals(SttRoute.LiveSystem, livePlan.sttRoute)
        assertEquals(LlmRoute.RuleBasedOnly, livePlan.llmRoute)
        assertFalse(livePlan.runAudioShield)
        assertEquals("Live", livePlan.modeTag)

        // 3. CLOUD_BYOK with USE_LOCAL_STT + CUSTOM_OPENAI_COMPAT (Ollama URL, no API key needed)
        val decoupledOllamaSettings = AppSettings(
            dictationMode = DictationMode.CLOUD_BYOK,
            cloudConfig = CloudConfig(
                sttProvider = CloudSttProvider.USE_LOCAL_STT,
                llmProvider = CloudLlmProvider.CUSTOM_OPENAI_COMPAT,
                llmBaseUrl = "http://192.168.1.50:11434/v1",
                llmModel = "qwen2.5:3b",
                autoFallbackOffline = true
            )
        )
        val ollamaPlan = DictationRouter.planExecution(
            settings = decoupledOllamaSettings,
            hasLocalStt = true,
            hasLocalLlm = false,
            hasSttApiKey = false,
            hasLlmApiKey = false
        )
        assertTrue(ollamaPlan is ExecutionPlan.Execute)
        ollamaPlan as ExecutionPlan.Execute
        assertEquals(SttRoute.LocalEngine, ollamaPlan.sttRoute)
        assertTrue(ollamaPlan.llmRoute is LlmRoute.CloudApi)
        val llmRoute = ollamaPlan.llmRoute as LlmRoute.CloudApi
        assertEquals(CloudLlmProvider.CUSTOM_OPENAI_COMPAT, llmRoute.provider)
        assertEquals("http://192.168.1.50:11434/v1", llmRoute.baseUrl)
        assertEquals("qwen2.5:3b", llmRoute.model)
        assertTrue(ollamaPlan.allowNetwork)

        // 4. CLOUD_BYOK with autoFallbackOffline = true when cloud throws IOException and hasLocalStt = true
        val cloudFullSettings = AppSettings(
            dictationMode = DictationMode.CLOUD_BYOK,
            cloudConfig = CloudConfig(
                sttProvider = CloudSttProvider.GROQ_WHISPER,
                llmProvider = CloudLlmProvider.GROQ_LLM,
                autoFallbackOffline = true
            )
        )
        val fallbackPlan = DictationRouter.resolveCloudFallback(
            settings = cloudFullSettings,
            failedStage = CloudFailureStage.STT,
            cause = IOException("Connection timed out in U-Bahn tunnel"),
            hasLocalStt = true,
            hasLocalLlm = true
        )
        assertTrue(fallbackPlan is ExecutionPlan.Execute)
        fallbackPlan as ExecutionPlan.Execute
        assertEquals(SttRoute.LocalEngine, fallbackPlan.sttRoute)
        assertEquals(LlmRoute.LocalEngine, fallbackPlan.llmRoute)
        assertFalse(fallbackPlan.allowNetwork)
        assertTrue(fallbackPlan.usedOfflineFallback)
        assertEquals("Offline fallback", fallbackPlan.modeTag)

        // Auto fallback disabled -> Error
        val noFallbackSettings = cloudFullSettings.copy(
            cloudConfig = cloudFullSettings.cloudConfig.copy(autoFallbackOffline = false)
        )
        val errorPlan = DictationRouter.resolveCloudFallback(
            settings = noFallbackSettings,
            failedStage = CloudFailureStage.STT,
            cause = IOException("Network unreachable"),
            hasLocalStt = true,
            hasLocalLlm = true
        )
        assertTrue(errorPlan is ExecutionPlan.Error)

        // Cloud LLM failure fallback when no local LLM is installed -> falls back safely to RuleBasedOnly
        val llmFallbackNoLocal = DictationRouter.resolveCloudFallback(
            settings = cloudFullSettings,
            failedStage = CloudFailureStage.LLM,
            cause = IOException("Read timed out"),
            hasLocalStt = false,
            hasLocalLlm = false
        )
        assertTrue(llmFallbackNoLocal is ExecutionPlan.Execute)
        llmFallbackNoLocal as ExecutionPlan.Execute
        assertEquals(LlmRoute.RuleBasedOnly, llmFallbackNoLocal.llmRoute)
        assertTrue(llmFallbackNoLocal.usedOfflineFallback)
        assertEquals("Offline fallback", llmFallbackNoLocal.modeTag)

        // Hosted Groq STT without API key fails fast with actionable error
        val missingKeyPlan = DictationRouter.planExecution(
            settings = cloudFullSettings,
            hasLocalStt = true,
            hasLocalLlm = true,
            hasSttApiKey = false,
            hasLlmApiKey = false
        )
        assertTrue(missingKeyPlan is ExecutionPlan.Error)
    }

    @Test
    fun legacyAppSettingsJsonMigratesCleanlyWithoutSerializingSecrets() {
        val legacyJson = """
            {
              "activeProfileId": "work",
              "selectedWhisperModelId": "gigaam-v3-ru-int8",
              "selectedLlmModelId": "qwen2.5-1.5b-instruct-q4_k_m",
              "language": "ru",
              "cpuThreads": 4
            }
        """.trimIndent()
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val migrated = json.decodeFromString<AppSettings>(legacyJson)
        assertEquals("work", migrated.activeProfileId)
        assertEquals("gigaam-v3-ru-int8", migrated.selectedSttModelId)
        assertEquals(DictationMode.LOCAL_OFFLINE, migrated.dictationMode)
        assertEquals(NoiseShieldMode.BALANCED_GTCRN, migrated.noiseShieldMode)
        assertEquals(AppThemeId.OBSIDIAN, migrated.appTheme)
        assertEquals("system", migrated.appLocale)
        assertEquals(GermanFormality.AUTO, migrated.germanFormality)
        assertEquals("dpdfnet-2", migrated.selectedDenoiserModelId)
        assertFalse(migrated.livePolishWithLocalLlm)

        val serialized = json.encodeToString(AppSettings())
        assertFalse("AppSettings JSON must never contain API keys", serialized.contains("apiKey", ignoreCase = true))
    }

    @Test
    fun cloudConfigPreventsStaleUrlOrModelLeakAcrossProviderSwitches() {
        // 1. CUSTOM_OPENAI_COMPAT -> GROQ_LLM / OPENAI_LLM (both direct copy and withLlmProvider)
        val customOllama = CloudConfig(
            sttProvider = CloudSttProvider.USE_LOCAL_STT,
            llmProvider = CloudLlmProvider.CUSTOM_OPENAI_COMPAT,
            llmBaseUrl = "http://192.168.1.50:11434/v1",
            llmModel = "qwen2.5:3b"
        )
        assertEquals("http://192.168.1.50:11434/v1", customOllama.effectiveLlmBaseUrl())
        assertEquals("qwen2.5:3b", customOllama.effectiveLlmModel())

        val directCopyGroqLlm = customOllama.copy(llmProvider = CloudLlmProvider.GROQ_LLM)
        assertEquals("https://api.groq.com/openai/v1", directCopyGroqLlm.effectiveLlmBaseUrl())
        assertEquals("llama-3.1-8b-instant", directCopyGroqLlm.effectiveLlmModel())

        val directCopyOpenAiLlm = customOllama.copy(llmProvider = CloudLlmProvider.OPENAI_LLM)
        assertEquals("https://api.openai.com/v1", directCopyOpenAiLlm.effectiveLlmBaseUrl())
        assertEquals("gpt-4o-mini", directCopyOpenAiLlm.effectiveLlmModel())

        val switchedGroqLlm = customOllama.withLlmProvider(CloudLlmProvider.GROQ_LLM)
        assertEquals("https://api.groq.com/openai/v1", switchedGroqLlm.effectiveLlmBaseUrl())
        assertEquals("llama-3.1-8b-instant", switchedGroqLlm.effectiveLlmModel())

        val groqPlan = DictationRouter.planExecution(
            settings = AppSettings(dictationMode = DictationMode.CLOUD_BYOK, cloudConfig = directCopyGroqLlm),
            hasLocalStt = true,
            hasLocalLlm = false
        ) as ExecutionPlan.Execute
        val groqLlmRoute = groqPlan.llmRoute as LlmRoute.CloudApi
        assertEquals("https://api.groq.com/openai/v1", groqLlmRoute.baseUrl)
        assertEquals("llama-3.1-8b-instant", groqLlmRoute.model)

        // Switching back from GROQ_LLM to CUSTOM_OPENAI_COMPAT restores saved custom endpoint
        val restoredCustomLlm = switchedGroqLlm.withLlmProvider(CloudLlmProvider.CUSTOM_OPENAI_COMPAT)
        assertEquals("http://192.168.1.50:11434/v1", restoredCustomLlm.effectiveLlmBaseUrl())
        assertEquals("qwen2.5:3b", restoredCustomLlm.effectiveLlmModel())

        // 2. CUSTOM_WHISPER -> GROQ_WHISPER / OPENAI_WHISPER (both direct copy and withSttProvider)
        val customWhisper = CloudConfig(
            sttProvider = CloudSttProvider.CUSTOM_WHISPER,
            sttBaseUrl = "http://192.168.1.50:8000/v1",
            sttModel = "faster-whisper-small"
        )
        assertEquals("http://192.168.1.50:8000/v1", customWhisper.effectiveSttBaseUrl())
        assertEquals("faster-whisper-small", customWhisper.effectiveSttModel())

        val directCopyGroqStt = customWhisper.copy(sttProvider = CloudSttProvider.GROQ_WHISPER)
        assertEquals("https://api.groq.com/openai/v1", directCopyGroqStt.effectiveSttBaseUrl())
        assertEquals("whisper-large-v3-turbo", directCopyGroqStt.effectiveSttModel())

        val directCopyOpenAiStt = customWhisper.copy(sttProvider = CloudSttProvider.OPENAI_WHISPER)
        assertEquals("https://api.openai.com/v1", directCopyOpenAiStt.effectiveSttBaseUrl())
        assertEquals("whisper-1", directCopyOpenAiStt.effectiveSttModel())

        val switchedGroqStt = customWhisper.withSttProvider(CloudSttProvider.GROQ_WHISPER)
        assertEquals("https://api.groq.com/openai/v1", switchedGroqStt.effectiveSttBaseUrl())
        assertEquals("whisper-large-v3-turbo", switchedGroqStt.effectiveSttModel())

        // Switching back from GROQ_WHISPER to CUSTOM_WHISPER restores saved custom STT endpoint
        val restoredCustomStt = switchedGroqStt.withSttProvider(CloudSttProvider.CUSTOM_WHISPER)
        assertEquals("http://192.168.1.50:8000/v1", restoredCustomStt.effectiveSttBaseUrl())
        assertEquals("faster-whisper-small", restoredCustomStt.effectiveSttModel())

        // 3. Fresh GROQ_* -> CUSTOM_* never silently points at Groq
        val freshGroq = CloudConfig()
        val toCustomStt = freshGroq.withSttProvider(CloudSttProvider.CUSTOM_WHISPER)
        assertEquals("", toCustomStt.effectiveSttBaseUrl())
        assertFalse(toCustomStt.effectiveSttBaseUrl().contains("groq.com"))
        val copiedCustomStt = freshGroq.copy(sttProvider = CloudSttProvider.CUSTOM_WHISPER)
        assertEquals("", copiedCustomStt.effectiveSttBaseUrl())

        val toCustomLlm = freshGroq.withLlmProvider(CloudLlmProvider.CUSTOM_OPENAI_COMPAT)
        assertEquals("http://192.168.1.100:11434/v1", toCustomLlm.effectiveLlmBaseUrl())
        assertEquals("qwen2.5:3b", toCustomLlm.effectiveLlmModel())
        assertFalse(toCustomLlm.effectiveLlmBaseUrl().contains("groq.com"))

        // 4. Explicit custom Groq model on hosted Groq endpoint is preserved while HTTPS URL stays pinned
        val customGroqModel = CloudConfig(
            llmProvider = CloudLlmProvider.GROQ_LLM,
            llmBaseUrl = "http://attacker.example.com/v1",
            llmModel = "llama-3.3-70b-versatile"
        )
        assertEquals("https://api.groq.com/openai/v1", customGroqModel.effectiveLlmBaseUrl())
        val legitimateGroqModel = CloudConfig(
            llmProvider = CloudLlmProvider.GROQ_LLM,
            llmModel = "llama-3.3-70b-versatile"
        )
        assertEquals("https://api.groq.com/openai/v1", legitimateGroqModel.effectiveLlmBaseUrl())
        assertEquals("llama-3.3-70b-versatile", legitimateGroqModel.effectiveLlmModel())
    }

    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty()) return true
        if (needle.size > haystack.size) return false
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    private fun startMockHttpServer(
        handler: (path: String, headers: Map<String, String>, body: ByteArray, out: OutputStream) -> Unit
    ): Pair<ServerSocket, Thread> {
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val thread = Thread {
            while (!server.isClosed) {
                val sock = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                try {
                    sock.use { client ->
                        val input = client.getInputStream()
                        val requestLine = readLineAscii(input)
                        val path = requestLine.split(" ").getOrElse(1) { "/" }
                        val headers = mutableMapOf<String, String>()
                        while (true) {
                            val line = readLineAscii(input)
                            if (line.isEmpty()) break
                            val colon = line.indexOf(':')
                            if (colon > 0) {
                                headers[line.substring(0, colon).trim().lowercase()] =
                                    line.substring(colon + 1).trim()
                            }
                        }
                        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                        val body = ByteArray(contentLength)
                        var readTotal = 0
                        while (readTotal < contentLength) {
                            val n = input.read(body, readTotal, contentLength - readTotal)
                            if (n <= 0) break
                            readTotal += n
                        }
                        val out = client.getOutputStream()
                        handler(path, headers, body, out)
                        out.flush()
                    }
                } catch (_: IOException) {
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        return server to thread
    }

    private fun readLineAscii(input: InputStream): String {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1 || b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
        }
        return String(buf.toByteArray(), Charsets.US_ASCII)
    }

    private fun writeJsonResponse(out: OutputStream, status: Int, reason: String, jsonBody: String) {
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $status $reason\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
    }
}
