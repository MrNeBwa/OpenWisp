package com.wispflow.app

import com.wispflow.app.ai.PromptBuilder
import com.wispflow.app.ai.RuleBasedCleaner
import com.wispflow.app.audio.AudioEnhanceConfig
import com.wispflow.app.audio.AudioEnhancer
import com.wispflow.app.data.AppSettings
import com.wispflow.app.data.AppThemeId
import com.wispflow.app.data.CleanupStrength
import com.wispflow.app.data.EmojiMode
import com.wispflow.app.data.GermanFormality
import com.wispflow.app.data.StyleAnalyzer
import com.wispflow.app.data.StyleProfile
import com.wispflow.app.data.StyleTraits
import com.wispflow.app.data.VoiceBoostLevel
import com.wispflow.app.data.defaultProfiles
import com.wispflow.app.overlay.PlaceholderDetector
import com.wispflow.app.ui.theme.OpenWispPalettes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

        val cleanedDe = RuleBasedCleaner.clean(
            "Ähm, also quasi wir treffen uns um sechs.",
            settings.activeProfile(),
            traits
        )
        assertEquals("wir treffen uns um sechs", cleanedDe)

        val cleanedEn = RuleBasedCleaner.clean(
            "Um, uh, let's meet at six.",
            settings.activeProfile(),
            traits
        )
        assertEquals("let's meet at six", cleanedEn)

        val chainedEnComma = RuleBasedCleaner.clean(
            "Um, like, let's meet at six.",
            settings.activeProfile(),
            traits
        )
        assertEquals("let's meet at six", chainedEnComma)

        val chainedEnNoComma = RuleBasedCleaner.clean(
            "Um like, let's meet at six.",
            settings.activeProfile(),
            traits
        )
        assertEquals("let's meet at six", chainedEnNoComma)

        val chainedEnTriple = RuleBasedCleaner.clean(
            "Um, you know, like, let's meet at six.",
            settings.activeProfile(),
            traits
        )
        assertEquals("let's meet at six", chainedEnTriple)

        val preservedDe = RuleBasedCleaner.clean(
            "Ich komme, um dir zu helfen, wenn er um sechs da ist.",
            settings.activeProfile(),
            StyleTraits(lowercaseStart = false, omitTrailingPeriod = false)
        )
        assertEquals("Ich komme, um dir zu helfen, wenn er um sechs da ist.", preservedDe)
    }

    @Test
    fun promptBuilderIsNeutralMultilingualAndSupportsGermanFormality() {
        val traits = StyleTraits(lowercaseStart = true, omitTrailingPeriod = true)
        val baseSettings = AppSettings(
            styleTraits = traits,
            personalSamples = listOf("ок ща скину, погоди 5 мин"),
            customSystemInstructions = "Write numbers as digits."
        )
        val rawLlm = "<think>internal reasoning</think>\nВот текст: «Давай пересечёмся в 6.»"
        assertEquals("давай пересечёмся в 6", PromptBuilder.cleanLlmOutput(rawLlm, baseSettings.activeProfile(), baseSettings))

        val messagePrefix = "Message: Привет, скоро буду."
        assertEquals("привет, скоро буду", PromptBuilder.cleanLlmOutput(messagePrefix, baseSettings.activeProfile(), baseSettings))

        val germanPrefix = "Nachricht: Wir treffen uns um 18 Uhr."
        assertEquals("wir treffen uns um 18 Uhr", PromptBuilder.cleanLlmOutput(germanPrefix, baseSettings.activeProfile(), baseSettings))

        val russianPrefix = "Сообщение: Скоро скину файл."
        assertEquals("скоро скину файл", PromptBuilder.cleanLlmOutput(russianPrefix, baseSettings.activeProfile(), baseSettings))

        val fenced = "```text\nГотово, проверил.\n```"
        assertEquals("готово, проверил", PromptBuilder.cleanLlmOutput(fenced, baseSettings.activeProfile(), baseSettings))

        val built = PromptBuilder.buildLlmPrompt(
            "ну типа привет",
            baseSettings.activeProfile(),
            baseSettings,
            isQwen3Thinking = true
        )
        assertTrue(built.assistantPrefill.contains("</think>"))
        assertTrue(built.systemPrompt.contains("ок ща скину"))
        assertTrue(built.systemPrompt.contains("Write numbers as digits."))
        assertFalse(built.systemPrompt.contains("мужской род"))
        assertFalse(built.systemPrompt.contains("парень"))
        assertTrue(built.systemPrompt.contains("preserve", ignoreCase = true))

        val duPrompt = PromptBuilder.buildSystemPromptOnly(
            baseSettings.activeProfile(),
            baseSettings.copy(germanFormality = GermanFormality.DU)
        )
        assertTrue(duPrompt.contains("When writing in German, use informal 'du'."))
        assertFalse(duPrompt.contains("мужской род"))

        val siePrompt = PromptBuilder.buildSystemPromptOnly(
            baseSettings.activeProfile(),
            baseSettings.copy(germanFormality = GermanFormality.SIE)
        )
        assertTrue(siePrompt.contains("When writing in German, use formal 'Sie'."))
        assertFalse(siePrompt.contains("мужской род"))

        val autoPrompt = PromptBuilder.buildSystemPromptOnly(
            baseSettings.activeProfile(),
            baseSettings.copy(germanFormality = GermanFormality.AUTO)
        )
        assertFalse(autoPrompt.contains("use informal 'du'"))
        assertFalse(autoPrompt.contains("use formal 'Sie'"))
    }

    @Test
    fun defaultProfilesAndStyleAnalyzerUseCleanEnglishMetadata() {
        val profiles = defaultProfiles()
        assertEquals(5, profiles.size)
        assertTrue(profiles.none { Regex("[а-яА-ЯёЁ]").containsMatchIn(it.name + it.description + it.instruction) })

        val deSamples = listOf(
            "moin, alles klar bei dir?",
            "jo geht klar, bis später)",
            "kein problem, schicke ich gleich)"
        )
        val analysis = StyleAnalyzer.analyzeSamples(deSamples, StyleTraits())
        assertTrue(analysis.detectedTraits.lowercaseStart)
        assertTrue(analysis.detectedTraits.omitTrailingPeriod)
        assertTrue(analysis.detectedTraits.keepSlangAndCasual)
        assertEquals(EmojiMode.BRACKETS, analysis.detectedTraits.emojiMode)
        assertTrue(analysis.summaryLines.none { Regex("[а-яА-ЯёЁ]").containsMatchIn(it) })
        assertEquals(analysis.summaryLines.size, analysis.summaryItems.size)
    }

    @Test
    fun localizedStringResourcesAreMappedForAllEnumsProfilesPresetsAndAnalysis() {
        val cleanupLabelIds = CleanupStrength.entries.map { it.labelRes }
        val cleanupDescIds = CleanupStrength.entries.map { it.descriptionRes }
        assertTrue(cleanupLabelIds.all { it != 0 })
        assertTrue(cleanupDescIds.all { it != 0 })
        assertEquals(CleanupStrength.entries.size, cleanupLabelIds.toSet().size)
        assertEquals(CleanupStrength.entries.size, cleanupDescIds.toSet().size)

        val emojiLabelIds = EmojiMode.entries.map { it.labelRes }
        assertTrue(emojiLabelIds.all { it != 0 })
        assertEquals(EmojiMode.entries.size, emojiLabelIds.toSet().size)

        val boostLabelIds = VoiceBoostLevel.entries.map { it.labelRes }
        assertTrue(boostLabelIds.all { it != 0 })
        assertEquals(VoiceBoostLevel.entries.size, boostLabelIds.toSet().size)

        val profiles = defaultProfiles()
        profiles.forEach { profile ->
            assertNotNull(profile.localizedNameRes())
            assertNotNull(profile.localizedShortNameRes())
            assertNotNull(profile.localizedDescriptionRes())
            assertNotEquals(0, profile.localizedNameRes())
            assertNotEquals(0, profile.localizedShortNameRes())
            assertNotEquals(0, profile.localizedDescriptionRes())
        }
        assertEquals(profiles.size, profiles.mapNotNull { it.localizedNameRes() }.toSet().size)

        val customProfile = StyleProfile(
            id = "custom-123",
            name = "My Custom",
            shortName = "Custom",
            description = "User defined",
            instruction = "Keep concise"
        )
        assertNull(customProfile.localizedNameRes())
        assertNull(customProfile.localizedShortNameRes())
        assertNull(customProfile.localizedDescriptionRes())

        val presetLabelIds = PromptBuilder.instructionPresets.map { it.labelRes }
        assertEquals(5, presetLabelIds.size)
        assertTrue(presetLabelIds.all { it != 0 })
        assertEquals(5, presetLabelIds.toSet().size)

        val emptyAnalysis = StyleAnalyzer.analyzeSamples(emptyList(), StyleTraits())
        assertEquals(1, emptyAnalysis.summaryItems.size)
        assertEquals(R.string.style_analysis_need_samples, emptyAnalysis.summaryItems.first().textRes)

        val filledAnalysis = StyleAnalyzer.analyzeSamples(
            listOf("hey, sounds good", "let's meet at 6", "see you soon"),
            StyleTraits()
        )
        assertEquals(4, filledAnalysis.summaryItems.size)
        assertEquals(R.string.style_analysis_lowercase_pct, filledAnalysis.summaryItems[0].textRes)
        assertEquals(100, filledAnalysis.summaryItems[0].intArg)
        assertEquals(R.string.style_analysis_omit_period, filledAnalysis.summaryItems[1].textRes)
        assertEquals(R.string.style_analysis_length_short, filledAnalysis.summaryItems[2].textRes)
        assertNotNull(filledAnalysis.summaryItems[2].intArg)
        assertEquals(R.string.style_analysis_emoji_none, filledAnalysis.summaryItems[3].textRes)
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

        // German placeholders
        assertEquals(
            "",
            PlaceholderDetector.extractRealText(
                rawText = "Nachricht",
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
                rawText = "Nachricht schreiben...",
                hintText = null,
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = 22,
                selectionEnd = 22
            )
        )
        assertEquals(
            "",
            PlaceholderDetector.extractRealText(
                rawText = "Nachricht an Max",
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
                rawText = "Kommentar hinzufügen",
                hintText = null,
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = 20,
                selectionEnd = 20
            )
        )
        assertEquals(
            "",
            PlaceholderDetector.extractRealText(
                rawText = "Antworten",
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
                rawText = "Suchen",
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
                rawText = "Nachricht #allgemein",
                hintText = null,
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = 0,
                selectionEnd = 0
            )
        )
        assertEquals(
            "Nachricht von Max erhalten",
            PlaceholderDetector.extractRealText(
                rawText = "Nachricht von Max erhalten",
                hintText = "Nachricht",
                contentDescription = null,
                isShowingHintText = false,
                selectionStart = 26,
                selectionEnd = 26
            )
        )
    }

    @Test
    fun allSixThemesResolveDistinctPalettesCleanly() {
        val palettes = AppThemeId.entries.map { OpenWispPalettes.forTheme(it, darkSystem = true) }
        assertEquals(6, palettes.size)

        val obsidian = OpenWispPalettes.forTheme(AppThemeId.OBSIDIAN)
        val paper = OpenWispPalettes.forTheme(AppThemeId.PAPER)
        val cobalt = OpenWispPalettes.forTheme(AppThemeId.COBALT)
        val sage = OpenWispPalettes.forTheme(AppThemeId.SAGE)
        val amber = OpenWispPalettes.forTheme(AppThemeId.AMBER)
        val dynamicDark = OpenWispPalettes.forTheme(AppThemeId.DYNAMIC, darkSystem = true)
        val dynamicLight = OpenWispPalettes.forTheme(AppThemeId.DYNAMIC, darkSystem = false)

        assertTrue(obsidian.isDark)
        assertFalse(paper.isDark)
        assertTrue(cobalt.isDark)
        assertTrue(sage.isDark)
        assertTrue(amber.isDark)
        assertTrue(dynamicDark.isDark)
        assertFalse(dynamicLight.isDark)

        val fixedThemes = listOf(obsidian, paper, cobalt, sage, amber)
        assertEquals(fixedThemes.size, fixedThemes.map { it.surface }.toSet().size)
        assertEquals(fixedThemes.size, fixedThemes.map { it.accent }.toSet().size)

        AppThemeId.entries.forEach { id ->
            val p = OpenWispPalettes.forTheme(id)
            assertEquals(id, p.id)
        }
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
