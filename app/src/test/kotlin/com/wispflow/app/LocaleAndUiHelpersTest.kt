package com.wispflow.app

import com.wispflow.app.ai.CloudConfig
import com.wispflow.app.ai.CloudLlmProvider
import com.wispflow.app.ai.CloudSttProvider
import com.wispflow.app.audio.SherpaSpeechDenoiser
import com.wispflow.app.data.AppThemeId
import com.wispflow.app.data.LocaleHelper
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.ui.CloudConnectionCheckOutcome
import com.wispflow.app.ui.CloudStageValidationError
import com.wispflow.app.ui.WispViewModel
import com.wispflow.app.ui.components.localizedAudioEngineLabelRes
import com.wispflow.app.ui.components.localizedCloudLlmProviderStageRes
import com.wispflow.app.ui.components.localizedCloudSttProviderStageRes
import com.wispflow.app.ui.components.localizedModeTagRes
import com.wispflow.app.ui.components.localizedModelBadgeRes
import com.wispflow.app.ui.components.localizedModelDescRes
import com.wispflow.app.ui.components.localizedPipelineErrorRes
import com.wispflow.app.ui.components.localizedPipelineStatusRes
import com.wispflow.app.ui.components.localizedVoiceErrorRes
import com.wispflow.app.ui.components.shortLanguageLabelRes
import com.wispflow.app.ui.theme.OpenWispPalettes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LocaleAndUiHelpersTest {

    @Test
    fun localeHelperNormalizesSupportedCodes() {
        assertEquals("en", LocaleHelper.normalizeLocaleCode("en"))
        assertEquals("en", LocaleHelper.normalizeLocaleCode("  EN "))
        assertEquals("de", LocaleHelper.normalizeLocaleCode("de"))
        assertEquals("de", LocaleHelper.normalizeLocaleCode("DE"))
        assertEquals("system", LocaleHelper.normalizeLocaleCode("system"))
        assertEquals("system", LocaleHelper.normalizeLocaleCode(""))
        assertEquals("system", LocaleHelper.normalizeLocaleCode(null))
        assertEquals("system", LocaleHelper.normalizeLocaleCode("fr"))
    }

    @Test
    fun localizedResourceMappingsCoverAllKnownStatusesModesEnginesErrorsAndModels() {
        assertEquals(R.string.history_mode_local, localizedModeTagRes("Local"))
        assertEquals(R.string.history_mode_live, localizedModeTagRes("Live"))
        assertEquals(R.string.history_mode_cloud, localizedModeTagRes("Cloud"))
        assertEquals(R.string.history_mode_fallback, localizedModeTagRes("Offline fallback"))
        assertNull(localizedModeTagRes("unknown"))

        val statuses = listOf(
            "Cleaning audio...",
            "Transcribing...",
            "Polishing...",
            "Cloud STT...",
            "Cloud polishing...",
            "Loading model...",
            "Loading editor...",
            "Finishing..."
        )
        statuses.forEach { status ->
            assertNotNull("Expected @StringRes mapping for '$status'", localizedPipelineStatusRes(status))
        }
        assertNull(localizedPipelineStatusRes("Custom status"))

        val engines = listOf(
            SherpaSpeechDenoiser.LABEL_OFF,
            "Classical DSP",
            SherpaSpeechDenoiser.LABEL_GTCRN,
            SherpaSpeechDenoiser.LABEL_GTCRN_FALLBACK,
            SherpaSpeechDenoiser.LABEL_DPDFNET_2,
            SherpaSpeechDenoiser.LABEL_DPDFNET_4,
            SherpaSpeechDenoiser.LABEL_VOXLOCK,
            "Passthrough"
        )
        engines.forEach { engine ->
            assertNotNull("Expected @StringRes mapping for engine '$engine'", localizedAudioEngineLabelRes(engine))
        }

        val voiceErrors = listOf(
            "No audio recorded",
            "Voice sample too short (speak at least 2.5 s)",
            "Voice sample too long (keep under 10 s)",
            "Voice too quiet — speak clearly near the microphone",
            "Microphone permission required",
            "No voiceprint enrolled",
            "Failed to read voiceprint audio"
        )
        voiceErrors.forEach { err ->
            assertNotNull("Expected @StringRes mapping for voice error '$err'", localizedVoiceErrorRes(err))
        }

        val pipelineErrors = listOf(
            "No speech detected",
            "No speech detected in background noise",
            "Microphone permission required",
            "Microphone unavailable",
            "Microphone audio error",
            "System speech recognition is unavailable on this device",
            "Failed to create speech recognizer",
            "Speech recognizer failed to start",
            "Network error during Live speech recognition",
            "Network calls are disabled in current mode",
            "No local STT model for offline fallback",
            "Failed to load local speech model",
            "Speech processing failed",
            "Processing error",
            "Cloud STT base URL is required",
            "Cloud STT model name is required",
            "Cloud LLM base URL is required",
            "Cloud LLM model name is required"
        )
        pipelineErrors.forEach { err ->
            assertNotNull("Expected @StringRes mapping for pipeline error '$err'", localizedPipelineErrorRes(err))
        }

        ModelCatalog.allModels.forEach { spec ->
            assertNotNull("Expected localized badge for model '${spec.id}'", localizedModelBadgeRes(spec.id))
            assertNotNull("Expected localized description for model '${spec.id}'", localizedModelDescRes(spec.id))
        }

        CloudSttProvider.entries.forEach { provider ->
            assertTrue(localizedCloudSttProviderStageRes(provider) != 0)
        }
        CloudLlmProvider.entries.forEach { provider ->
            assertTrue(localizedCloudLlmProviderStageRes(provider) != 0)
        }

        assertEquals(R.string.home_lang_short_en, shortLanguageLabelRes("en"))
        assertEquals(R.string.home_lang_short_de, shortLanguageLabelRes("de"))
        assertEquals(R.string.home_lang_short_ru, shortLanguageLabelRes("ru"))
        assertEquals(R.string.home_lang_short_pl, shortLanguageLabelRes("pl"))
        assertEquals(R.string.home_lang_short_auto, shortLanguageLabelRes("auto"))
        assertEquals(R.string.home_lang_short_auto, shortLanguageLabelRes(""))
    }

    @Test
    fun cloudConnectionChecksVerifyBothSttAndLlmWhenBothEnabled() = runBlocking {
        val dualCfg = CloudConfig()
            .withSttProvider(CloudSttProvider.GROQ_WHISPER)
            .withLlmProvider(CloudLlmProvider.GROQ_LLM)

        var sttCalled = false
        var llmCalled = false
        val okOutcome = WispViewModel.runCloudConnectionChecks(
            cfg = dualCfg,
            sttApiKey = "gsk_stt",
            llmApiKey = "gsk_llm",
            sttStageLabel = "Groq STT",
            llmStageLabel = "Groq LLM",
            runSttProbe = { _, _, _ ->
                sttCalled = true
                Result.success("")
            },
            runLlmProbe = { _, _, _ ->
                llmCalled = true
                Result.success("OK")
            }
        )
        assertTrue(sttCalled)
        assertTrue(llmCalled)
        assertEquals(CloudConnectionCheckOutcome.Success(listOf("Groq STT", "Groq LLM")), okOutcome)

        // When STT fails, overall test fails with STT stage even if LLM would succeed
        var llmCalledOnSttFail = false
        val sttFailOutcome = WispViewModel.runCloudConnectionChecks(
            cfg = dualCfg,
            sttApiKey = "bad_key",
            llmApiKey = "gsk_llm",
            sttStageLabel = "Groq STT",
            llmStageLabel = "Groq LLM",
            runSttProbe = { _, _, _ -> Result.failure(IOException("HTTP 401")) },
            runLlmProbe = { _, _, _ ->
                llmCalledOnSttFail = true
                Result.success("OK")
            }
        )
        assertFalse(llmCalledOnSttFail)
        assertEquals(CloudConnectionCheckOutcome.StageFailed("Groq STT", "HTTP 401"), sttFailOutcome)

        // Missing STT API key fails validation before probing either endpoint
        var anyProbeCalled = false
        val missingKeyOutcome = WispViewModel.runCloudConnectionChecks(
            cfg = dualCfg,
            sttApiKey = "",
            llmApiKey = "gsk_llm",
            sttStageLabel = "Groq STT",
            llmStageLabel = "Groq LLM",
            runSttProbe = { _, _, _ ->
                anyProbeCalled = true
                Result.success("")
            },
            runLlmProbe = { _, _, _ ->
                anyProbeCalled = true
                Result.success("OK")
            }
        )
        assertFalse(anyProbeCalled)
        assertEquals(
            CloudConnectionCheckOutcome.ValidationFailed(CloudStageValidationError.ApiKeyRequired("Groq STT")),
            missingKeyOutcome
        )

        // Local STT + Ollama Custom LLM probes LLM only
        val ollamaCfg = CloudConfig()
            .withSttProvider(CloudSttProvider.USE_LOCAL_STT)
            .withCustomLlm("http://192.168.1.100:11434/v1", "qwen2.5:3b")
        var ollamaSttProbed = false
        var ollamaLlmProbed = false
        val ollamaOutcome = WispViewModel.runCloudConnectionChecks(
            cfg = ollamaCfg,
            sttApiKey = "",
            llmApiKey = "",
            sttStageLabel = "Local STT",
            llmStageLabel = "Custom LLM",
            runSttProbe = { _, _, _ ->
                ollamaSttProbed = true
                Result.success("")
            },
            runLlmProbe = { _, _, _ ->
                ollamaLlmProbed = true
                Result.success("OK")
            }
        )
        assertFalse(ollamaSttProbed)
        assertTrue(ollamaLlmProbed)
        assertEquals(CloudConnectionCheckOutcome.Success(listOf("Custom LLM")), ollamaOutcome)

        // No cloud providers configured returns MissingConfig
        val localOnlyCfg = CloudConfig()
            .withSttProvider(CloudSttProvider.USE_LOCAL_STT)
            .withLlmProvider(CloudLlmProvider.USE_LOCAL_LLM)
        val missingOutcome = WispViewModel.runCloudConnectionChecks(
            cfg = localOnlyCfg,
            sttApiKey = "",
            llmApiKey = "",
            sttStageLabel = "Local STT",
            llmStageLabel = "Local LLM",
            runSttProbe = { _, _, _ -> Result.success("") },
            runLlmProbe = { _, _, _ -> Result.success("OK") }
        )
        assertEquals(CloudConnectionCheckOutcome.MissingConfig, missingOutcome)
    }

    @Test
    fun allThemePalettesMaintainSurfaceTextAndPrimaryContrast() {
        AppThemeId.entries.forEach { themeId ->
            val palette = OpenWispPalettes.forTheme(themeId, darkSystem = themeId != AppThemeId.PAPER)
            assertNotEquals("Primary and onPrimary must contrast for $themeId", palette.primary, palette.onPrimary)
            assertNotEquals("Surface and textPrimary must contrast for $themeId", palette.surface, palette.textPrimary)
            assertNotEquals("Background and border must be distinct for $themeId", palette.bg, palette.border)
        }
        val obsidian = OpenWispPalettes.Obsidian
        val paper = OpenWispPalettes.Paper
        assertNotEquals(obsidian.surface, paper.surface)
        assertNotEquals(obsidian.textPrimary, paper.textPrimary)
    }
}
