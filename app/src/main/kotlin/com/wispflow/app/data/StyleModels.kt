package com.wispflow.app.data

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
enum class CleanupStrength(val label: String, val description: String) {
    LIGHT("Light", "Remove filler words, stutters, and false starts"),
    BALANCED("Balanced", "Smooth phrasing while keeping your voice"),
    STRONG("Strong", "Turn rough speech into clear, structured text")
}

@Serializable
enum class EmojiMode(val label: String) {
    NONE("None"),
    KEEP("As spoken"),
    BRACKETS("Brackets )"),
    NATURAL("Natural")
}

@Serializable
enum class BubbleTheme(val label: String) {
    WISPR_LAVENDER("Light"),
    FLOWBAR_DARK("Dark")
}

@Serializable
enum class VoiceBoostLevel(val label: String) {
    OFF("Off"),
    AUTO("Auto"),
    HIGH("High")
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
)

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
