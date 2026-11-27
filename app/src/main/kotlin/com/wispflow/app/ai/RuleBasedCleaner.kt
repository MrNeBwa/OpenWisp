package com.wispflow.app.ai

import com.wispflow.app.data.DEFAULT_CASUAL_PROFILE_ID
import com.wispflow.app.data.DEFAULT_PERSONAL_PROFILE_ID
import com.wispflow.app.data.StyleProfile
import com.wispflow.app.data.StyleTraits

object RuleBasedCleaner {
    // Explicit Unicode word boundaries compatible with both JVM java.util.regex and Android ART ICU
    // (Android ICU rejects the inline `(?U)` UNICODE_CHARACTER_CLASS flag).
    private const val WB_START = "(?<![\\p{L}\\p{N}_])"
    private const val WB_END = "(?![\\p{L}\\p{N}_])"

    private val fillerPatterns = listOf(
        // Russian spoken fillers
        Regex("(?iu)$WB_START(э+|эм+|мм+|ааа+|ну типа|типа того|как бы|короче говоря|это самое|ну вот|в общем-то|значит так)$WB_END[,\\s]*"),
        // English spoken fillers (avoid colliding with German prepositions/pronouns like "um" / "er")
        Regex("(?iu)$WB_START(uh+|uhm+|erm+|umm+|err+)$WB_END[,\\s]*"),
        Regex("(?iu)${WB_START}um,\\s*"),
        Regex("(?iu)${WB_START}um\\s+(?=(?:(?:uh+|uhm+|erm+)$WB_END|like,|you know,))"),
        Regex("(?iu)$WB_START(you know|i mean),\\s*"),
        Regex("(?iu)(?:^\\s*|,\\s*)like,\\s*"),
        // German spoken fillers
        Regex("(?iu)$WB_START(äh+|ähm+|öhm+|öh+|hm+|hmm+|halt|quasi|sozusagen|na ja|naja)$WB_END[,\\s]*"),
        Regex("(?iu)${WB_START}also,\\s*")
    )

    private val leadingDiscourseFillerRegex = Regex("(?iu)^[,.;:\\-\\s]*(also)$WB_END[,\\s]*")
    private val repeatedWordRegex = Regex("(?iu)$WB_START([\\p{L}]+)(\\s+\\1$WB_END)+")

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
