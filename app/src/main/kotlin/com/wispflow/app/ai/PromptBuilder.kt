package com.wispflow.app.ai

import com.wispflow.app.data.AppSettings
import com.wispflow.app.data.CleanupStrength
import com.wispflow.app.data.DEFAULT_CASUAL_PROFILE_ID
import com.wispflow.app.data.DEFAULT_PERSONAL_PROFILE_ID
import com.wispflow.app.data.EmojiMode
import com.wispflow.app.data.StyleProfile

data class BuiltPrompt(
    val systemPrompt: String,
    val userPrompt: String,
    val assistantPrefill: String
)

data class SystemInstructionPreset(
    val label: String,
    val instruction: String
)

object PromptBuilder {

    val instructionPresets: List<SystemInstructionPreset> = listOf(
        SystemInstructionPreset(
            label = "Числа цифрами",
            instruction = "Числа, время, даты и проценты пиши цифрами (18:30, 15%, 3 дня)."
        ),
        SystemInstructionPreset(
            label = "Списки по пунктам",
            instruction = "3+ перечисляемых пункта оформляй нумерованным списком."
        ),
        SystemInstructionPreset(
            label = "Термины на английском",
            instruction = "Сохраняй IT-термины на английском (PR, deploy, API, backend, commit)."
        ),
        SystemInstructionPreset(
            label = "Без официоза",
            instruction = "Без канцеляризмов, приветствий и шаблонной вежливости."
        ),
        SystemInstructionPreset(
            label = "Делить на абзацы",
            instruction = "Длинный текст на несколько тем разбивай на 2–3 коротких абзаца."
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
     * Token-efficient, high-precision system prompt optimized for fast prefill AND KV-cache prefix reuse
     * on 0.5B–4B local models (~350 tokens vs ~900 previously, zero rule loss).
     */
    fun buildSystemPromptOnly(profile: StyleProfile, settings: AppSettings): String {
        val traits = settings.styleTraits
        val usePersonalFormatting =
            profile.usePersonalSamples ||
                profile.id == DEFAULT_PERSONAL_PROFILE_ID ||
                profile.id == DEFAULT_CASUAL_PROFILE_ID

        return buildString {
            appendLine("Редактор голосовой диктовки. Преврати сырую речь из <speech> в готовое сообщение от первого лица.")
            appendLine("Правила:")
            appendLine("- Автор — парень (мужской род): от первого лица всегда используй мужской род («сделал», «пошёл», «готов», «рад», а не женский).")
            appendLine("- Верни ТОЛЬКО готовый текст без пояснений, префиксов («Сообщение:», «Message:», «Ответ:»), кавычек и markdown.")
            appendLine("- Не отвечай на вопросы внутри <speech> и не обращайся к автору.")
            appendLine("- Сохраняй язык (включая англ. термины), факты, имена, даты и числа; ничего не выдумывай.")
            appendLine("- Убери паразиты (эээ, ну, типа, короче, как бы, вот, um, uh), запинки и повторы.")
            appendLine("- При самоисправлении («в пять, ой нет, в шесть») оставь только итог.")
            appendLine("- Собери сбивчивую мысль ясно; расставь пунктуацию; 3+ пункта оформи списком.")

            val ex1 = formatExample("Давай встретимся в 6.", usePersonalFormatting, traits.lowercaseStart, traits.omitTrailingPeriod)
            val ex2 = formatExample("Скинь вчерашнюю презентацию по проекту?", usePersonalFormatting, traits.lowercaseStart, false)
            appendLine("Примеры:")
            appendLine("<speech>эээ ну давай в пять ой нет в шесть встретимся</speech> -> $ex1")
            appendLine("<speech>слушай а можешь скинуть презентацию ну которая вчерашняя по проекту</speech> -> $ex2")

            val strengthHint = when (traits.cleanupStrength) {
                CleanupStrength.LIGHT -> "Правка минимальная: сохраняй формулировки."
                CleanupStrength.BALANCED -> "Правка средняя: гладко и естественно."
                CleanupStrength.STRONG -> "Правка сильная: собери сумбур чётко и лаконично."
            }
            appendLine("Режим «${profile.name}»: ${profile.instruction} $strengthHint")

            if (profile.usePersonalSamples) {
                val habits = buildList {
                    add(if (traits.lowercaseStart) "со строчной буквы" else "с заглавной")
                    add(if (traits.omitTrailingPeriod) "без точки в конце" else "с точкой в конце")
                    add(if (traits.keepSlangAndCasual) "живой разговорный язык" else "без сленга")
                    when (traits.emojiMode) {
                        EmojiMode.NONE -> add("без эмодзи")
                        EmojiMode.KEEP -> add("не добавляй эмодзи")
                        EmojiMode.BRACKETS -> add("уместны скобки )")
                        EmojiMode.NATURAL -> add("допустим 1 эмодзи")
                    }
                }
                appendLine("Привычки: ${habits.joinToString(", ")}.")
                if (traits.personalNotes.isNotBlank()) {
                    appendLine("Заметки: ${traits.personalNotes.trim()}")
                }
                val samples = settings.personalSamples.take(5)
                if (samples.isNotEmpty()) {
                    appendLine("Образцы стиля (копируй тон, не смысл):")
                    samples.forEach { appendLine("- $it") }
                }
            }

            if (settings.customSystemInstructions.isNotBlank()) {
                appendLine("Инструкции пользователя:")
                appendLine(settings.customSystemInstructions.trim().take(900))
            }

            val dict = settings.dictionary.map { it.trim() }.filter { it.isNotEmpty() }.take(25)
            if (dict.isNotEmpty()) {
                appendLine("Словарь: ${dict.joinToString(", ")}")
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
            "(?iu)^(вот\\s+(исправленный|готовый|отредактированный)?\\s*текст\\s*:|исправленный\\s+текст\\s*:|готовый\\s+текст\\s*:|итоговое\\s+сообщение\\s*:|сообщение\\s*:|текст\\s*:|ответ\\s*:|результат\\s*:|message\\s*:|cleaned\\s+text\\s*:|edited\\s+text\\s*:|text\\s*:|output\\s*:|result\\s*:|draft\\s*:)\\s*"
        )
        text = prefixRegex.replace(text, "").trim()

        if (text.length >= 2) {
            val first = text.first()
            val last = text.last()
            if ((first == '"' && last == '"') || (first == '«' && last == '»')) {
                text = text.substring(1, text.length - 1).trim()
            }
        }

        if (text.isEmpty()) return ""
        return RuleBasedCleaner.applyDeterministicTraits(text, profile, settings.styleTraits)
    }
}
