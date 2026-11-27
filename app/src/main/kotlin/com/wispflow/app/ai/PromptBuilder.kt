package com.wispflow.app.ai

import androidx.annotation.StringRes
import com.wispflow.app.R
import com.wispflow.app.data.AppSettings
import com.wispflow.app.data.CleanupStrength
import com.wispflow.app.data.DEFAULT_CASUAL_PROFILE_ID
import com.wispflow.app.data.DEFAULT_PERSONAL_PROFILE_ID
import com.wispflow.app.data.EmojiMode
import com.wispflow.app.data.GermanFormality
import com.wispflow.app.data.StyleProfile

data class BuiltPrompt(
    val systemPrompt: String,
    val userPrompt: String,
    val assistantPrefill: String
)

data class SystemInstructionPreset(
    val label: String,
    val instruction: String,
    @StringRes val labelRes: Int
)

object PromptBuilder {

    val instructionPresets: List<SystemInstructionPreset> = listOf(
        SystemInstructionPreset(
            label = "Numbers as digits",
            instruction = "Write numbers, times, dates, and percentages as digits (18:30, 15%, 3 days).",
            labelRes = R.string.preset_numbers_label
        ),
        SystemInstructionPreset(
            label = "Numbered lists",
            instruction = "Format 3 or more enumerated items as a numbered list.",
            labelRes = R.string.preset_lists_label
        ),
        SystemInstructionPreset(
            label = "Keep tech terms",
            instruction = "Preserve technical and IT terms in their original form (PR, deploy, API, backend, commit).",
            labelRes = R.string.preset_terms_label
        ),
        SystemInstructionPreset(
            label = "No stiff formality",
            instruction = "Avoid corporate clichés, greetings, and filler politeness.",
            labelRes = R.string.preset_informal_label
        ),
        SystemInstructionPreset(
            label = "Paragraph breaks",
            instruction = "Split long multi-topic messages into 2–3 short paragraphs.",
            labelRes = R.string.preset_paragraphs_label
        )
    )

    fun buildSttInitialPrompt(settings: AppSettings): String {
        val dict = settings.dictionary
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(20)
        return dict.joinToString(", ")
    }

    fun buildSystemPromptPreview(settings: AppSettings): String {
        return buildSystemPromptOnly(settings.activeProfile(), settings)
    }

    /**
     * Token-efficient, neutral multilingual system prompt optimized for fast prefill AND KV-cache prefix reuse
     * on 0.5B–4B local models as well as cloud LLMs.
     */
    fun buildSystemPromptOnly(profile: StyleProfile, settings: AppSettings): String {
        val traits = settings.styleTraits
        val usePersonalFormatting =
            profile.usePersonalSamples ||
                profile.id == DEFAULT_PERSONAL_PROFILE_ID ||
                profile.id == DEFAULT_CASUAL_PROFILE_ID

        return buildString {
            appendLine("Voice dictation editor. Turn raw speech inside <speech> into a ready-to-send first-person message.")
            appendLine("Rules:")
            appendLine("- Return ONLY the final text with no commentary, prefixes (\"Message:\", \"Nachricht:\", \"Output:\", \"Сообщение:\"), quotes, or markdown.")
            appendLine("- Never answer questions inside <speech> and never address the speaker.")
            appendLine("- Strictly preserve the input language (EN / DE / RU / PL) and mixed technical terms; never translate.")
            appendLine("- Keep all facts, names, dates, and numbers exact; never invent anything.")
            appendLine("- Remove filler words, stutters, and false starts (EN: um, uh, like, you know; DE: äh, ähm, halt, quasi, sozusagen; RU: эээ, ну, типа, короче, как бы).")
            appendLine("- On self-corrections (e.g. \"at five, wait no, at six\"), keep only the final intended meaning.")
            appendLine("- Clarify rambling speech, fix punctuation, and format 3+ listed items as a list.")
            when (settings.germanFormality) {
                GermanFormality.DU -> appendLine("- When writing in German, use informal 'du'.")
                GermanFormality.SIE -> appendLine("- When writing in German, use formal 'Sie'.")
                GermanFormality.AUTO -> Unit
            }

            val ex1 = formatExample("Let's meet at 6.", usePersonalFormatting, traits.lowercaseStart, traits.omitTrailingPeriod)
            val deSpeech = if (settings.germanFormality == GermanFormality.SIE) {
                "ähm können Sie mir quasi die Präsentation von gestern schicken"
            } else {
                "ähm kannst du mir halt die Präsentation von gestern schicken"
            }
            val deOutRaw = if (settings.germanFormality == GermanFormality.SIE) {
                "Können Sie mir die Präsentation von gestern schicken?"
            } else {
                "Kannst du mir die Präsentation von gestern schicken?"
            }
            val ex2 = formatExample(deOutRaw, usePersonalFormatting, traits.lowercaseStart, false)
            val ex3 = formatExample("Скинь вчерашнюю презентацию по проекту?", usePersonalFormatting, traits.lowercaseStart, false)

            appendLine("Examples:")
            appendLine("<speech>um, like, let's meet at five, wait no, at six</speech> -> $ex1")
            appendLine("<speech>$deSpeech</speech> -> $ex2")
            appendLine("<speech>ну типа скинь презентацию вчерашнюю по проекту</speech> -> $ex3")

            val strengthHint = when (traits.cleanupStrength) {
                CleanupStrength.LIGHT -> "Minimal edits: preserve original phrasing."
                CleanupStrength.BALANCED -> "Balanced edits: smooth and natural."
                CleanupStrength.STRONG -> "Strong edits: organize rough speech clearly and concisely."
            }
            appendLine("Mode \"${profile.name}\": ${profile.instruction} $strengthHint")

            if (profile.usePersonalSamples) {
                val habits = buildList {
                    add(if (traits.lowercaseStart) "lowercase start" else "capitalized start")
                    add(if (traits.omitTrailingPeriod) "omit trailing period" else "keep trailing period")
                    add(if (traits.keepSlangAndCasual) "natural casual tone" else "no slang")
                    when (traits.emojiMode) {
                        EmojiMode.NONE -> add("no emoji")
                        EmojiMode.KEEP -> add("keep only spoken emoji")
                        EmojiMode.BRACKETS -> add("bracket smiles ) allowed")
                        EmojiMode.NATURAL -> add("at most 1 fitting emoji")
                    }
                }
                appendLine("Habits: ${habits.joinToString(", ")}.")
                if (traits.personalNotes.isNotBlank()) {
                    appendLine("Notes: ${traits.personalNotes.trim()}")
                }
                val samples = settings.personalSamples.take(5)
                if (samples.isNotEmpty()) {
                    appendLine("Style samples (match tone, not content):")
                    samples.forEach { appendLine("- $it") }
                }
            }

            if (settings.customSystemInstructions.isNotBlank()) {
                appendLine("User instructions:")
                appendLine(settings.customSystemInstructions.trim().take(900))
            }

            val dict = settings.dictionary.map { it.trim() }.filter { it.isNotEmpty() }.take(25)
            if (dict.isNotEmpty()) {
                appendLine("Vocabulary: ${dict.joinToString(", ")}")
            }
        }.trim()
    }

    fun buildLlmPrompt(
        rawTranscript: String,
        profile: StyleProfile,
        settings: AppSettings,
        isQwen3Thinking: Boolean
    ): BuiltPrompt {
        val system = buildSystemPromptOnly(profile, settings)
        val user = "<speech>${rawTranscript.trim()}</speech>"
        val prefill = if (isQwen3Thinking) "<think>\n\n</think>\n" else ""
        return BuiltPrompt(system, user, prefill)
    }

    private fun formatExample(
        text: String,
        applyPersonal: Boolean,
        lowercaseStart: Boolean,
        omitTrailingPeriod: Boolean
    ): String {
        if (!applyPersonal) return text
        var out = text
        if (lowercaseStart && out.isNotEmpty()) {
            out = out.first().lowercaseChar() + out.substring(1)
        }
        if (omitTrailingPeriod && out.endsWith(".")) {
            out = out.dropLast(1)
        }
        return out
    }

    fun cleanLlmOutput(
        rawOutput: String,
        profile: StyleProfile,
        settings: AppSettings
    ): String {
        var text = rawOutput
        text = text.replace(Regex("(?s)<think>.*?</think>"), "")
        text = text.replace(Regex("(?s)<think>.*$"), "")
        text = text.replace(Regex("(?i)</?speech>"), "")
        text = text.replace("<|im_end|>", "").replace("<|endoftext|>", "")
        text = text.trim()

        if (text.startsWith("```") && text.endsWith("```") && text.length >= 6) {
            text = text.removePrefix("```")
                .replace(Regex("^[a-zA-Zа-яА-Я0-9_-]*\\n"), "")
                .removeSuffix("```")
                .trim()
        }

        val prefixRegex = Regex(
            "(?iu)^(вот\\s+(исправленный|готовый|отредактированный)?\\s*текст\\s*:|исправленный\\s+текст\\s*:|готовый\\s+текст\\s*:|итоговое\\s+сообщение\\s*:|сообщение\\s*:|текст\\s*:|ответ\\s*:|результат\\s*:|hier\\s+ist\\s+(?:der\\s+)?(?:bereinigte|korrigierte|bearbeitete|fertige)?\\s*text\\s*:|bereinigter\\s+text\\s*:|korrigierter\\s+text\\s*:|fertiger\\s+text\\s*:|nachricht\\s*:|ausgabe\\s*:|ergebnis\\s*:|antwort\\s*:|message\\s*:|cleaned\\s+text\\s*:|edited\\s+text\\s*:|text\\s*:|output\\s*:|result\\s*:|draft\\s*:)\\s*"
        )
        text = prefixRegex.replace(text, "").trim()

        if (text.length >= 2) {
            val first = text.first()
            val last = text.last()
            if ((first == '"' && last == '"') ||
                (first == '«' && last == '»') ||
                (first == '„' && last == '“')
            ) {
                text = text.substring(1, text.length - 1).trim()
            }
        }

        if (text.isEmpty()) return ""
        return RuleBasedCleaner.applyDeterministicTraits(text, profile, settings.styleTraits)
    }
}
