package com.wispflow.app.ai

import com.wispflow.app.data.DEFAULT_CASUAL_PROFILE_ID
import com.wispflow.app.data.DEFAULT_PERSONAL_PROFILE_ID
import com.wispflow.app.data.StyleProfile
import com.wispflow.app.data.StyleTraits

object RuleBasedCleaner {
    private val fillerPatterns = listOf(
        // Russian spoken fillers
        Regex("(?iuU)\\b(э+|эм+|мм+|ааа+|ну типа|типа того|как бы|короче говоря|это самое|ну вот|в общем-то|значит так)\\b[,\\s]*"),
        // English spoken fillers (avoid colliding with German prepositions/pronouns like "um" / "er")
        Regex("(?iuU)\\b(uh+|uhm+|erm+|umm+|err+)\\b[,\\s]*"),
        Regex("(?iuU)\\bum,\\s*"),
        Regex("(?iuU)\\bum\\s+(?=(?:(?:uh+|uhm+|erm+)\\b|like,|you know,))"),
        Regex("(?iuU)\\b(you know|i mean),\\s*"),
        Regex("(?iuU)(?:^\\s*|,\\s*)like,\\s*"),
        // German spoken fillers
        Regex("(?iuU)\\b(äh+|ähm+|öhm+|öh+|hm+|hmm+|halt|quasi|sozusagen|na ja|naja)\\b[,\\s]*"),
        Regex("(?iuU)\\balso,\\s*")
    )

    private val leadingDiscourseFillerRegex = Regex("(?iuU)^[,.;:\\-\\s]*(also)\\b[,\\s]*")
    private val repeatedWordRegex = Regex("(?iuU)\\b([\\p{L}]+)(\\s+\\1\\b)+")

    fun clean(rawText: String, profile: StyleProfile, traits: StyleTraits): String {
        var text = rawText.trim()
        if (text.isEmpty()) return ""

        var pass = 0
        do {
            val before = text
            for (p in fillerPatterns) {
                text = p.replace(text, " ").trim()
            }
            pass++
        } while (text != before && pass < 5)
        text = leadingDiscourseFillerRegex.replace(text, "")
        text = repeatedWordRegex.replace(text, "$1")
        text = text
            .replace(Regex("\\s+([,.!?;:])"), "$1")
            .replace(Regex("([,.!?;:])([\\p{L}])"), "$1 $2")
            .replace(Regex(",\\s*,+"), ",")
            .replace(Regex("\\s{2,}"), " ")
            .replace(Regex("^[,.;:\\-\\s]+"), "")
            .trim()

        if (text.isEmpty()) return rawText.trim()

        return applyDeterministicTraits(text, profile, traits)
    }

    fun applyDeterministicTraits(
        input: String,
        profile: StyleProfile,
        traits: StyleTraits
    ): String {
        var text = input.trim()
        if (text.isEmpty()) return ""

        val applyPersonalFormatting =
            profile.usePersonalSamples ||
                profile.id == DEFAULT_PERSONAL_PROFILE_ID ||
                profile.id == DEFAULT_CASUAL_PROFILE_ID

        if (applyPersonalFormatting) {
            if (traits.lowercaseStart) {
                val first = text.first()
                // Only lowercase first letter if second char is not uppercase (preserve acronyms like "API", "VPN")
                val secondIsUpper = text.length > 1 && text[1].isUpperCase()
                if (first.isUpperCase() && !secondIsUpper) {
                    text = first.lowercaseChar() + text.substring(1)
                }
            } else {
                val first = text.first()
                if (first.isLowerCase()) {
                    text = first.uppercaseChar() + text.substring(1)
                }
            }

            if (traits.omitTrailingPeriod && text.endsWith(".") && !text.endsWith("...")) {
                text = text.dropLast(1).trimEnd()
            }
        }
        return text
    }
}
