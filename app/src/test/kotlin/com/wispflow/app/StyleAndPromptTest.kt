package com.wispflow.app

import com.wispflow.app.ai.PromptBuilder
import com.wispflow.app.ai.RuleBasedCleaner
import com.wispflow.app.audio.AudioEnhanceConfig
import com.wispflow.app.audio.AudioEnhancer
import com.wispflow.app.data.AppSettings
import com.wispflow.app.data.EmojiMode
import com.wispflow.app.data.StyleAnalyzer
import com.wispflow.app.data.StyleTraits
import com.wispflow.app.data.VoiceBoostLevel
import com.wispflow.app.overlay.PlaceholderDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class StyleAndPromptTest {

    @Test
    fun styleAnalyzerDetectsChatHabits() {
        val samples = listOf(
            "ок ща скину, погоди 5 мин",
            "го сегодня вечером в 8 пересечёмся)",
            "норм тема, давай так и сделаем)",
            "кста проверь PR в репе"
        )
        val analysis = StyleAnalyzer.analyzeSamples(samples, StyleTraits())
        assertTrue(analysis.detectedTraits.lowercaseStart)
        assertTrue(analysis.detectedTraits.omitTrailingPeriod)
        assertEquals(EmojiMode.BRACKETS, analysis.detectedTraits.emojiMode)
        assertTrue(analysis.summaryLines.isNotEmpty())
    }

    @Test
    fun splitPastedMessagesStripsTimestampsAndNames() {
        val raw = """
            [14:22] Alex: привет, ща гляну
            14:23 го вечером в доту
            ок норм
        """.trimIndent()
        val parsed = StyleAnalyzer.splitPastedMessages(raw)
        assertEquals(listOf("привет, ща гляну", "го вечером в доту", "ок норм"), parsed)
    }

    @Test
    fun ruleBasedCleanerRemovesFillersAndAppliesTraits() {
        val traits = StyleTraits(lowercaseStart = true, omitTrailingPeriod = true)
        val settings = AppSettings(styleTraits = traits)
        val cleaned = RuleBasedCleaner.clean(
            "Эээ, ну типа, я я хотел сказать, короче говоря, давай в шесть.",
            settings.activeProfile(),
            traits
        )
        assertFalse(cleaned.contains("эээ", ignoreCase = true))
        assertFalse(cleaned.contains("я я", ignoreCase = true))
        assertTrue(cleaned.first().isLowerCase())
        assertFalse(cleaned.endsWith("."))
    }

    @Test
    fun promptBuilderSanitizesThinkBlocksPrefixesCodeFencesAndQuotes() {
        val traits = StyleTraits(lowercaseStart = true, omitTrailingPeriod = true)
        val settings = AppSettings(
            styleTraits = traits,
            personalSamples = listOf("ок ща скину, погоди 5 мин"),
            customSystemInstructions = "Записывай числа цифрами."
        )
        val rawLlm = "<think>internal reasoning</think>\nВот текст: «Давай пересечёмся в 6.»"
        assertEquals("давай пересечёмся в 6", PromptBuilder.cleanLlmOutput(rawLlm, settings.activeProfile(), settings))

        val messagePrefix = "Message: Привет, скоро буду."
        assertEquals("привет, скоро буду", PromptBuilder.cleanLlmOutput(messagePrefix, settings.activeProfile(), settings))

        val russianPrefix = "Сообщение: Скоро скину файл."
        assertEquals("скоро скину файл", PromptBuilder.cleanLlmOutput(russianPrefix, settings.activeProfile(), settings))

        val fenced = "```text\nГотово, проверил.\n```"
        assertEquals("готово, проверил", PromptBuilder.cleanLlmOutput(fenced, settings.activeProfile(), settings))

        val built = PromptBuilder.buildLlmPrompt(
            "ну типа привет",
            settings.activeProfile(),
            settings,
            isQwen3Thinking = true
        )
        assertTrue(built.assistantPrefill.contains("</think>"))
        assertTrue(built.systemPrompt.contains("ок ща скину"))
        assertTrue(built.systemPrompt.contains("Записывай числа цифрами."))
        assertTrue(built.systemPrompt.contains("самоисправлении"))
        assertTrue(built.systemPrompt.contains("мужской род"))
    }

    @Test
    fun placeholderDetectorFiltersMessengerPlaceholdersAndPreservesRealText() {
        assertEquals(
            "",
            PlaceholderDetector.extractRealText(
                rawText = "Message",
                hintText = null,
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = -1,
                selectionEnd = -1
            )
        )
        assertEquals(
            "",
            PlaceholderDetector.extractRealText(
                rawText = "Message",
                hintText = null,
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = 7,
                selectionEnd = 7
            )
        )
        assertEquals(
            "",
            PlaceholderDetector.extractRealText(
                rawText = "Сообщение",
                hintText = null,
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = 0,
                selectionEnd = 0
            )
        )
        assertEquals(
            "",
            PlaceholderDetector.extractRealText(
                rawText = "Message #general",
                hintText = null,
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = 0,
                selectionEnd = 0
            )
        )
        assertEquals(
            "",
            PlaceholderDetector.extractRealText(
                rawText = "Write a message...",
                hintText = "Write a message...",
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = 18,
                selectionEnd = 18
            )
        )
        assertEquals(
            "",
            PlaceholderDetector.extractRealText(
                rawText = "Broadcast",
                hintText = null,
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = 9,
                selectionEnd = 9
            )
        )
        assertEquals(
            "",
            PlaceholderDetector.extractRealText(
                rawText = "Написать в канал",
                hintText = null,
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = 0,
                selectionEnd = 0
            )
        )
        assertEquals(
            "Привет, ",
            PlaceholderDetector.extractRealText(
                rawText = "Привет, ",
                hintText = "Message",
                contentDescription = "Message",
                isShowingHintText = false,
                selectionStart = 8,
                selectionEnd = 8
            )
        )
        assertEquals(
            "Message from Alex",
            PlaceholderDetector.extractRealText(
                rawText = "Message from Alex",
                hintText = "Message",
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = 17,
                selectionEnd = 17
            )
        )
    }

    @Test
    fun audioEnhancerBoostsQuietSpeechAndSuppressesLowNoiseWithoutClipping() {
        val sr = 16000
        val total = sr * 2 // 2 seconds: 0.5s low hum/noise, 1.0s very quiet 300Hz speech, 0.5s low hum/noise
        val raw = FloatArray(total) { i ->
            val lowHum = 0.008f * sin(2.0 * PI * 35.0 * i / sr).toFloat() // 35 Hz rumble
            val hiss = 0.0015f * sin(2.0 * PI * 3700.0 * i / sr).toFloat()
            val quietSpeech = if (i in (sr / 2) until (sr * 3 / 2)) {
                0.012f * sin(2.0 * PI * 320.0 * i / sr).toFloat()
            } else {
                0f
            }
            lowHum + hiss + quietSpeech
        }

        val enhanced = AudioEnhancer.enhance(
            rawSamples = raw,
            sampleRate = sr,
            config = AudioEnhanceConfig(noiseSuppression = true, boostLevel = VoiceBoostLevel.HIGH)
        )

        assertTrue("Quiet speech must not be trimmed away", enhanced.size >= sr * 4 / 5)

        // Compute RMS of enhanced signal in the middle (speech) and verify strong clean boost
        val midStart = enhanced.size / 3
        val midEnd = enhanced.size * 2 / 3
        var sumSq = 0.0
        var peak = 0f
        for (i in midStart until midEnd) {
            val v = enhanced[i]
            sumSq += v * v
            if (abs(v) > peak) peak = abs(v)
        }
        val speechRms = sqrt(sumSq / (midEnd - midStart)).toFloat()
        assertTrue("Quiet speech RMS ($speechRms) should be boosted well above raw (~0.0085)", speechRms > 0.08f)
        assertTrue("Soft limiter must keep peak strictly below 1.0 (was $peak)", peak < 0.99f)

        // Verify soft-knee limiter clamps extreme spikes cleanly
        assertTrue(AudioEnhancer.softLimit(5.0f) < 0.99f)
        assertTrue(AudioEnhancer.softLimit(-5.0f) > -0.99f)
    }
}
