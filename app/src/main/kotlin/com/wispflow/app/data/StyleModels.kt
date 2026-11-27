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
    LIGHT("Минимальная", "Убрать паразиты, повторы и оговорки"),
    BALANCED("Средняя", "Сделать речь гладкой и естественной"),
    STRONG("Сильная", "Собрать сумбур в чёткое сообщение")
}

@Serializable
enum class EmojiMode(val label: String) {
    NONE("Нет"),
    KEEP("Как в речи"),
    BRACKETS("Скобки )"),
    NATURAL("Уместно")
}

@Serializable
enum class BubbleTheme(val label: String) {
    WISPR_LAVENDER("Светлая"),
    FLOWBAR_DARK("Тёмная")
}

@Serializable
enum class VoiceBoostLevel(val label: String) {
    OFF("Выкл"),
    AUTO("Авто"),
    HIGH("Сильное")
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
        name = "Мой стиль",
        shortName = "Мой",
        description = "По твоим образцам и привычкам переписки",
        instruction = "Перепиши в естественной манере автора по его образцам и привычкам, без официоза и шаблонов.",
        isBuiltIn = true,
        usePersonalSamples = true
    ),
    StyleProfile(
        id = DEFAULT_CASUAL_PROFILE_ID,
        name = "Личный чат",
        shortName = "Чат",
        description = "Живое сообщение для мессенджеров",
        instruction = "Оформи как живое разговорное сообщение для мессенджера, коротко и без канцеляризмов.",
        isBuiltIn = true,
        usePersonalSamples = false
    ),
    StyleProfile(
        id = DEFAULT_WORK_PROFILE_ID,
        name = "Рабочий",
        shortName = "Работа",
        description = "Ясно и по делу для рабочих чатов",
        instruction = "Оформи как аккуратное рабочее сообщение: убери сленг и воду, сохрани факты, сроки и числа, без выдуманных приветствий.",
        isBuiltIn = true,
        usePersonalSamples = false
    ),
    StyleProfile(
        id = DEFAULT_CONCISE_PROFILE_ID,
        name = "Кратко",
        shortName = "Кратко",
        description = "Только суть в 1–2 фразах",
        instruction = "Сожми до самой сути в 1–2 коротких предложениях без потери важных деталей и цифр.",
        isBuiltIn = true,
        usePersonalSamples = false
    ),
    StyleProfile(
        id = DEFAULT_CLEAN_ONLY_PROFILE_ID,
        name = "Только очистка",
        shortName = "Чистка",
        description = "Убрать паразиты и оговорки без переписывания",
        instruction = "Удали только паразиты, повторы, явные оговорки и поправь пунктуацию, не меняя формулировки.",
        isBuiltIn = true,
        usePersonalSamples = false
    )
)
