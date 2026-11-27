package com.wispflow.app.data

data class StyleAnalysisSummary(
    val detectedTraits: StyleTraits,
    val summaryLines: List<String>
)

object StyleAnalyzer {
    private val emojiRegex = Regex("[\\p{So}\\p{Cn}]")
    private val bracketSmileRegex = Regex("\\)+|\\(+|:\\)|:\\(")
    private val casualMarkers = listOf(
        "ок", "норм", "го", "ща", "щас", "че", "чё", "короч", "кста", "бро",
        "лол", "кек", "прив", "даров", "лан", "ладно", "круто", "фигн", "типа", "прикол"
    )

    fun analyzeSamples(samples: List<String>, base: StyleTraits): StyleAnalysisSummary {
        val cleaned = samples.map { it.trim() }.filter { it.length >= 3 }
        if (cleaned.isEmpty()) {
            return StyleAnalysisSummary(base, listOf("Добавь хотя бы 3 своих сообщения для анализа стиля"))
        }

        var lowercaseStarts = 0
        var letterStarts = 0
        var endsWithPeriod = 0
        var hasBrackets = 0
        var hasEmoji = 0
        var hasCasual = 0
        var totalWords = 0

        for (msg in cleaned) {
            val firstLetter = msg.firstOrNull { it.isLetter() }
            if (firstLetter != null) {
                letterStarts++
                if (firstLetter.isLowerCase()) lowercaseStarts++
            }
            if (msg.endsWith(".") && !msg.endsWith("...")) {
                endsWithPeriod++
            }
            if (bracketSmileRegex.containsMatchIn(msg)) {
                hasBrackets++
            }
            if (emojiRegex.containsMatchIn(msg)) {
                hasEmoji++
            }
            val lower = msg.lowercase()
            if (casualMarkers.any { lower.contains(it) }) {
                hasCasual++
            }
            totalWords += msg.split(Regex("\\s+")).count { it.isNotBlank() }
        }

        val n = cleaned.size.toFloat()
        val lowercaseRatio = if (letterStarts > 0) lowercaseStarts.toFloat() / letterStarts else 0f
        val periodRatio = endsWithPeriod / n
        val avgWords = totalWords / n

        val preferLowercase = lowercaseRatio >= 0.5f
        val omitPeriod = periodRatio < 0.45f
        val emojiMode = when {
            hasBrackets / n >= 0.25f -> EmojiMode.BRACKETS
            hasEmoji / n >= 0.25f -> EmojiMode.NATURAL
            else -> EmojiMode.NONE
        }
        val keepSlang = (hasCasual / n >= 0.2f) || preferLowercase || omitPeriod

        val lines = buildList {
            add(
                if (preferLowercase) "Пишешь с маленькой буквы (${(lowercaseRatio * 100).toInt()}% сообщений)"
                else "Пишешь с заглавной буквы"
            )
            add(
                if (omitPeriod) "Обычно без точки в конце сообщения"
                else "Ставишь точку в конце предложений"
            )
            add(
                when {
                    avgWords <= 8f -> "Короткие, ёмкие сообщения (~${avgWords.toInt()} слов)"
                    avgWords <= 18f -> "Средняя длина фраз (~${avgWords.toInt()} слов)"
                    else -> "Развёрнутый стиль (~${avgWords.toInt()} слов)"
                }
            )
            when (emojiMode) {
                EmojiMode.BRACKETS -> add("Используешь скобочки ) в переписке")
                EmojiMode.NATURAL -> add("Иногда добавляешь эмодзи")
                else -> add("Пишешь без лишних эмодзи")
            }
        }

        val updated = base.copy(
            lowercaseStart = preferLowercase,
            omitTrailingPeriod = omitPeriod,
            keepSlangAndCasual = keepSlang,
            emojiMode = emojiMode
        )

        return StyleAnalysisSummary(updated, lines)
    }

    fun splitPastedMessages(rawBlock: String): List<String> {
        return rawBlock
            .lines()
            .map { line ->
                // Strip common exported chat prefixes like "[12:34] Name: " or "12:34 "
                line.trim()
                    .replace(Regex("^\\[?\\d{1,2}:\\d{2}(:\\d{2})?\\]?\\s*"), "")
                    .replace(Regex("^[^:]{1,28}:\\s+"), "")
                    .trim()
            }
            .filter { it.length >= 4 }
            .distinct()
            .take(20)
    }
}
