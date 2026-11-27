package com.wispflow.app.data

import androidx.annotation.StringRes
import com.wispflow.app.R
import com.wispflow.app.ai.CloudConfig
import com.wispflow.app.ai.DictationMode
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class GermanFormality {
    AUTO,
    DU,
    SIE
}

@Serializable
enum class AppThemeId {
    OBSIDIAN,
    PAPER,
    COBALT,
    SAGE,
    AMBER,
    DYNAMIC
}

@Serializable
enum class NoiseShieldMode {
    OFF,
    BALANCED_GTCRN,
    SUBWAY_DPDFNET,
    CROWD_VOXLOCK
}

@Serializable
enum class CleanupStrength(
    val label: String,
    val description: String,
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int
) {
    LIGHT(
        label = "Light",
        description = "Remove filler words, stutters, and false starts",
        labelRes = R.string.cleanup_light_label,
        descriptionRes = R.string.cleanup_light_desc
    ),
    BALANCED(
        label = "Balanced",
        description = "Smooth phrasing while keeping your voice",
        labelRes = R.string.cleanup_balanced_label,
        descriptionRes = R.string.cleanup_balanced_desc
    ),
    STRONG(
        label = "Strong",
        description = "Turn rough speech into clear, structured text",
        labelRes = R.string.cleanup_strong_label,
        descriptionRes = R.string.cleanup_strong_desc
    )
}

@Serializable
enum class EmojiMode(
    val label: String,
    @StringRes val labelRes: Int
) {
    NONE("None", R.string.emoji_none_label),
    KEEP("As spoken", R.string.emoji_keep_label),
    BRACKETS("Brackets )", R.string.emoji_brackets_label),
    NATURAL("Natural", R.string.emoji_natural_label)
}

@Serializable
enum class BubbleTheme(val label: String) {
    WISPR_LAVENDER("Light"),
    FLOWBAR_DARK("Dark")
}

@Serializable
enum class VoiceBoostLevel(
    val label: String,
    @StringRes val labelRes: Int
) {
    OFF("Off", R.string.voice_boost_off),
    AUTO("Auto", R.string.voice_boost_auto),
    HIGH("High", R.string.voice_boost_high)
}

@Serializable
data class StyleTraits(
    val lowercaseStart: Boolean = false,
    val omitTrailingPeriod: Boolean = true,
    val keepSlangAndCasual: Boolean = true,
    val cleanupStrength: CleanupStrength = CleanupStrength.BALANCED,
    val emojiMode: EmojiMode = EmojiMode.NONE,
    val personalNotes: String = ""
)

@Serializable
data class StyleProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val shortName: String,
    val description: String,
    val instruction: String,
    val isBuiltIn: Boolean = false,
    val usePersonalSamples: Boolean = false
) {
    @StringRes
    fun localizedNameRes(): Int? = when (id) {
        DEFAULT_PERSONAL_PROFILE_ID -> R.string.style_profile_personal_name
        DEFAULT_CASUAL_PROFILE_ID -> R.string.style_profile_casual_name
        DEFAULT_WORK_PROFILE_ID -> R.string.style_profile_work_name
        DEFAULT_CONCISE_PROFILE_ID -> R.string.style_profile_concise_name
        DEFAULT_CLEAN_ONLY_PROFILE_ID -> R.string.style_profile_clean_name
        else -> null
    }

    @StringRes
    fun localizedShortNameRes(): Int? = when (id) {
        DEFAULT_PERSONAL_PROFILE_ID -> R.string.style_profile_personal_short
        DEFAULT_CASUAL_PROFILE_ID -> R.string.style_profile_casual_short
        DEFAULT_WORK_PROFILE_ID -> R.string.style_profile_work_short
        DEFAULT_CONCISE_PROFILE_ID -> R.string.style_profile_concise_short
        DEFAULT_CLEAN_ONLY_PROFILE_ID -> R.string.style_profile_clean_short
        else -> null
    }

    @StringRes
    fun localizedDescriptionRes(): Int? = when (id) {
        DEFAULT_PERSONAL_PROFILE_ID -> R.string.style_profile_personal_desc
        DEFAULT_CASUAL_PROFILE_ID -> R.string.style_profile_casual_desc
        DEFAULT_WORK_PROFILE_ID -> R.string.style_profile_work_desc
        DEFAULT_CONCISE_PROFILE_ID -> R.string.style_profile_concise_desc
        DEFAULT_CLEAN_ONLY_PROFILE_ID -> R.string.style_profile_clean_desc
        else -> null
    }
}

@Serializable
data class DictationEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val rawText: String,
    val polishedText: String,
    val profileId: String,
    val profileName: String,
    val durationMs: Long = 0L,
    val processingMs: Long = 0L,
    val usedLlm: Boolean = true,
    val modeTag: String = "Local"
)

@Serializable
data class AppSettings(
    val activeProfileId: String = DEFAULT_PERSONAL_PROFILE_ID,
    val profiles: List<StyleProfile> = defaultProfiles(),
    val styleTraits: StyleTraits = StyleTraits(),
    val personalSamples: List<String> = emptyList(),
    val dictionary: List<String> = listOf("Telegram", "GitHub"),
    val customSystemInstructions: String = "",
    @SerialName("selectedWhisperModelId")
    val selectedSttModelId: String = "canary-180m-flash-int8",
    val selectedLlmModelId: String = "qwen3.5-0.8b-q4_k_m",
    val selectedDenoiserModelId: String = "dpdfnet-2",
    @SerialName("customWhisperPath")
    val customSttPath: String? = null,
    val customLlmPath: String? = null,
    val language: String = "en",
    val germanFormality: GermanFormality = GermanFormality.AUTO,
    val appLocale: String = "system",
    val appTheme: AppThemeId = AppThemeId.OBSIDIAN,
    val dictationMode: DictationMode = DictationMode.LOCAL_OFFLINE,
    val livePolishWithLocalLlm: Boolean = false,
    val cloudConfig: CloudConfig = CloudConfig(),
    val noiseShieldMode: NoiseShieldMode = NoiseShieldMode.BALANCED_GTCRN,
    val cpuThreads: Int = 5,
    val dynamicAudioCtx: Boolean = true,
    val useLlmCleanup: Boolean = true,
    val keepModelsInRam: Boolean = true,
    val autoCopyResult: Boolean = true,
    val autoInsertResult: Boolean = true,
    val noiseSuppression: Boolean = true,
    val voiceBoostLevel: VoiceBoostLevel = VoiceBoostLevel.AUTO,
    val bubbleTheme: BubbleTheme = BubbleTheme.WISPR_LAVENDER,
    val bubbleScale: Float = 0.85f,
    val bubbleOpacity: Float = 0.90f,
    val autoShrinkBubble: Boolean = true,
    val showOnlyInTextFields: Boolean = false,
    val overlayX: Int = 920,
    val overlayY: Int = 1380,
    val history: List<DictationEntry> = emptyList()
) {
    fun activeProfile(): StyleProfile {
        return profiles.firstOrNull { it.id == activeProfileId } ?: profiles.first()
    }
}

const val DEFAULT_PERSONAL_PROFILE_ID = "personal"
const val DEFAULT_CASUAL_PROFILE_ID = "casual"
const val DEFAULT_WORK_PROFILE_ID = "work"
const val DEFAULT_CONCISE_PROFILE_ID = "concise"
const val DEFAULT_CLEAN_ONLY_PROFILE_ID = "clean_only"

fun defaultProfiles(): List<StyleProfile> = listOf(
    StyleProfile(
        id = DEFAULT_PERSONAL_PROFILE_ID,
        name = "My Style",
        shortName = "Mine",
        description = "Matches your writing samples and chat habits",
        instruction = "Rewrite in the author's natural tone based on their writing samples and habits, without stiff formality or clichés.",
        isBuiltIn = true,
        usePersonalSamples = true
    ),
    StyleProfile(
        id = DEFAULT_CASUAL_PROFILE_ID,
        name = "Personal Chat",
        shortName = "Chat",
        description = "Natural, conversational message for chats",
        instruction = "Format as a natural, conversational chat message—brief, direct, and free of stiff corporate phrasing.",
        isBuiltIn = true,
        usePersonalSamples = false
    ),
    StyleProfile(
        id = DEFAULT_WORK_PROFILE_ID,
        name = "Work",
        shortName = "Work",
        description = "Clear and focused for team chats and email",
        instruction = "Format as a clear, concise work message: remove slang and fluff, preserve facts, deadlines, and numbers, and do not invent greetings.",
        isBuiltIn = true,
        usePersonalSamples = false
    ),
    StyleProfile(
        id = DEFAULT_CONCISE_PROFILE_ID,
        name = "Concise",
        shortName = "Brief",
        description = "Core point in 1–2 crisp sentences",
        instruction = "Compress to the core point in 1–2 short sentences without losing key details or numbers.",
        isBuiltIn = true,
        usePersonalSamples = false
    ),
    StyleProfile(
        id = DEFAULT_CLEAN_ONLY_PROFILE_ID,
        name = "Clean Only",
        shortName = "Clean",
        description = "Remove fillers and stutters without rewriting",
        instruction = "Remove only filler words, repetitions, and obvious false starts, and fix punctuation without rephrasing.",
        isBuiltIn = true,
        usePersonalSamples = false
    )
)
