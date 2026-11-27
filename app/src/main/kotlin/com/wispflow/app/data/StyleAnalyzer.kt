package com.wispflow.app.data

data class StyleAnalysisSummary(
    val detectedTraits: StyleTraits,
    val summaryLines: List<String>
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
                base,
                listOf("Add at least 3 of your own messages to analyze your style")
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
                    "Starts messages lowercase (${(lowercaseRatio * 100).toInt()}% of messages)"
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
                    avgWords <= 8f -> "Short, concise messages (~${avgWords.toInt()} words)"
                    avgWords <= 18f -> "Medium-length phrases (~${avgWords.toInt()} words)"
                    else -> "Detailed style (~${avgWords.toInt()} words)"
                }
            )
            when (emojiMode) {
                EmojiMode.BRACKETS -> add("Uses bracket emoticons ) in chat")
                EmojiMode.NATURAL -> add("Occasionally adds emoji")
                else -> add("Writes without extra emoji")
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
