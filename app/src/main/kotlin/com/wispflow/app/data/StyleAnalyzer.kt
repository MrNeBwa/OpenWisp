package com.wispflow.app.data

import androidx.annotation.StringRes
import com.wispflow.app.R

data class StyleAnalysisItem(
    @StringRes val textRes: Int,
    val intArg: Int? = null
)

data class StyleAnalysisSummary(
    val detectedTraits: StyleTraits,
    val summaryLines: List<String>,
    val summaryItems: List<StyleAnalysisItem> = emptyList()
)

object StyleAnalyzer {
    private val emojiRegex = Regex("[\\p{So}\\p{Cn}]")
    private val bracketSmileRegex = Regex("\\)+|\\(+|:\\)|:\\(")
    private val wordRegex = Regex("[\\p{L}\\p{N}]+")

    private val casualExactWords = setOf(
        // English
        "ok", "okay", "lol", "omg", "btw", "idk", "tbh", "brb", "gonna", "wanna",
        "gotta", "kinda", "sorta", "yeah", "yep", "nah", "hey", "bro", "dude",
        "cool", "chill", "ngl", "thx", "pls", "haha",
        // German
        "klar", "krass", "egal", "jo", "moin", "servus", "tschüss", "tschau", "ey",
        "alter", "digga", "mega", "chillig", "bissl", "bisschen", "quasi", "halt",
        "oki", "na", "gerne",
        // Russian
        "ок", "окей", "го", "ща", "щас", "че", "чё", "бро", "лол", "кек",
        "даров", "лан", "ладно", "круто", "типа"
    )

    private val casualPrefixes = listOf(
        "норм", "короч", "кста", "прив", "фигн", "прикол"
    )

    private fun containsCasualMarker(msgLower: String): Boolean {
        return wordRegex.findAll(msgLower).any { match ->
            val word = match.value
            word in casualExactWords || casualPrefixes.any { word.startsWith(it) }
        }
    }

    fun analyzeSamples(samples: List<String>, base: StyleTraits): StyleAnalysisSummary {
        val cleaned = samples.map { it.trim() }.filter { it.length >= 3 }
        if (cleaned.isEmpty()) {
            return StyleAnalysisSummary(
                detectedTraits = base,
                summaryLines = listOf("Add at least 3 of your own messages to analyze your style"),
                summaryItems = listOf(StyleAnalysisItem(R.string.style_analysis_need_samples))
            )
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
            if (containsCasualMarker(msg.lowercase())) {
                hasCasual++
            }
            totalWords += msg.split(Regex("\\s+")).count { it.isNotBlank() }
        }

        val n = cleaned.size.toFloat()
        val lowercaseRatio = if (letterStarts > 0) lowercaseStarts.toFloat() / letterStarts else 0f
        val periodRatio = endsWithPeriod / n
        val avgWords = totalWords / n
        val lowercasePct = (lowercaseRatio * 100).toInt()
        val avgWordsRounded = avgWords.toInt()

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
                if (preferLowercase) {
                    "Starts messages lowercase ($lowercasePct% of messages)"
                } else {
                    "Starts messages capitalized"
                }
            )
            add(
                if (omitPeriod) "Usually omits trailing period"
                else "Uses trailing periods"
            )
            add(
                when {
                    avgWords <= 8f -> "Short, concise messages (~$avgWordsRounded words)"
                    avgWords <= 18f -> "Medium-length phrases (~$avgWordsRounded words)"
                    else -> "Detailed style (~$avgWordsRounded words)"
                }
            )
            when (emojiMode) {
                EmojiMode.BRACKETS -> add("Uses bracket emoticons ) in chat")
                EmojiMode.NATURAL -> add("Occasionally adds emoji")
                else -> add("Writes without extra emoji")
            }
        }

        val items = buildList {
            add(
                if (preferLowercase) {
                    StyleAnalysisItem(R.string.style_analysis_lowercase_pct, lowercasePct)
                } else {
                    StyleAnalysisItem(R.string.style_analysis_capitalized)
                }
            )
            add(
                if (omitPeriod) StyleAnalysisItem(R.string.style_analysis_omit_period)
                else StyleAnalysisItem(R.string.style_analysis_keep_period)
            )
            add(
                when {
                    avgWords <= 8f -> StyleAnalysisItem(R.string.style_analysis_length_short, avgWordsRounded)
                    avgWords <= 18f -> StyleAnalysisItem(R.string.style_analysis_length_medium, avgWordsRounded)
                    else -> StyleAnalysisItem(R.string.style_analysis_length_long, avgWordsRounded)
                }
            )
            when (emojiMode) {
                EmojiMode.BRACKETS -> add(StyleAnalysisItem(R.string.style_analysis_emoji_brackets))
                EmojiMode.NATURAL -> add(StyleAnalysisItem(R.string.style_analysis_emoji_natural))
                else -> add(StyleAnalysisItem(R.string.style_analysis_emoji_none))
            }
        }

        val updated = base.copy(
            lowercaseStart = preferLowercase,
            omitTrailingPeriod = omitPeriod,
            keepSlangAndCasual = keepSlang,
            emojiMode = emojiMode
        )

        return StyleAnalysisSummary(updated, lines, items)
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
