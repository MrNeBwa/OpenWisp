package com.wispflow.app.ai

import com.wispflow.app.data.AppSettings
import kotlinx.serialization.Serializable

@Serializable
enum class DictationMode {
    LOCAL_OFFLINE,
    LIVE_SYSTEM,
    CLOUD_BYOK
}

@Serializable
enum class CloudSttProvider(
    val label: String,
    val shortLabel: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val requiresApiKey: Boolean,
    val requiresHttps: Boolean
) {
    GROQ_WHISPER(
        label = "Groq Whisper",
        shortLabel = "Groq STT",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "whisper-large-v3-turbo",
        requiresApiKey = true,
        requiresHttps = true
    ),
    OPENAI_WHISPER(
        label = "OpenAI Whisper",
        shortLabel = "OpenAI STT",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "whisper-1",
        requiresApiKey = true,
        requiresHttps = true
    ),
    CUSTOM_WHISPER(
        label = "Custom Whisper URL",
        shortLabel = "Cloud STT",
        defaultBaseUrl = "",
        defaultModel = "whisper-1",
        requiresApiKey = false,
        requiresHttps = false
    ),
    USE_LOCAL_STT(
        label = "Use Local STT",
        shortLabel = "Local STT",
        defaultBaseUrl = "",
        defaultModel = "",
        requiresApiKey = false,
        requiresHttps = false
    )
}

@Serializable
enum class CloudLlmProvider(
    val label: String,
    val shortLabel: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val requiresApiKey: Boolean,
    val requiresHttps: Boolean
) {
    GROQ_LLM(
        label = "Groq LLM",
        shortLabel = "Groq LLM",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "llama-3.1-8b-instant",
        requiresApiKey = true,
        requiresHttps = true
    ),
    OPENAI_LLM(
        label = "OpenAI LLM",
        shortLabel = "OpenAI LLM",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        requiresApiKey = true,
        requiresHttps = true
    ),
    CUSTOM_OPENAI_COMPAT(
        label = "Custom / Ollama / LM Studio",
        shortLabel = "Cloud LLM",
        defaultBaseUrl = "http://192.168.1.100:11434/v1",
        defaultModel = "qwen2.5:3b",
        requiresApiKey = false,
        requiresHttps = false
    ),
    USE_LOCAL_LLM(
        label = "Use Local LLM",
        shortLabel = "Local LLM",
        defaultBaseUrl = "",
        defaultModel = "",
        requiresApiKey = false,
        requiresHttps = false
    ),
    OFF(
        label = "Rule-based only",
        shortLabel = "Rule-based",
        defaultBaseUrl = "",
        defaultModel = "",
        requiresApiKey = false,
        requiresHttps = false
    )
}

@Serializable
data class CloudConfig(
    val sttProvider: CloudSttProvider = CloudSttProvider.GROQ_WHISPER,
    val sttBaseUrl: String = "https://api.groq.com/openai/v1",
    val sttModel: String = "whisper-large-v3-turbo",
    val llmProvider: CloudLlmProvider = CloudLlmProvider.USE_LOCAL_LLM,
    val llmBaseUrl: String = "https://api.groq.com/openai/v1",
    val llmModel: String = "llama-3.1-8b-instant",
    val autoFallbackOffline: Boolean = true,
    val customSttBaseUrl: String = "",
    val customSttModel: String = "",
    val customLlmBaseUrl: String = "",
    val customLlmModel: String = ""
) {
    fun effectiveSttBaseUrl(): String = when (sttProvider) {
        CloudSttProvider.GROQ_WHISPER -> CloudSttProvider.GROQ_WHISPER.defaultBaseUrl
        CloudSttProvider.OPENAI_WHISPER -> CloudSttProvider.OPENAI_WHISPER.defaultBaseUrl
        CloudSttProvider.CUSTOM_WHISPER -> resolvedCustomSttBaseUrl()
        CloudSttProvider.USE_LOCAL_STT -> ""
    }

    fun effectiveSttModel(): String = when (sttProvider) {
        CloudSttProvider.GROQ_WHISPER -> {
            val direct = sttModel.trim()
            if (isStaleHostedSttModel(direct, CloudSttProvider.OPENAI_WHISPER.defaultModel, customSttModel)) {
                CloudSttProvider.GROQ_WHISPER.defaultModel
            } else {
                direct
            }
        }

        CloudSttProvider.OPENAI_WHISPER -> {
            val direct = sttModel.trim()
            if (isStaleHostedSttModel(direct, CloudSttProvider.GROQ_WHISPER.defaultModel, customSttModel)) {
                CloudSttProvider.OPENAI_WHISPER.defaultModel
            } else {
                direct
            }
        }

        CloudSttProvider.CUSTOM_WHISPER -> resolvedCustomSttModel()
        CloudSttProvider.USE_LOCAL_STT -> ""
    }

    fun effectiveLlmBaseUrl(): String = when (llmProvider) {
        CloudLlmProvider.GROQ_LLM -> CloudLlmProvider.GROQ_LLM.defaultBaseUrl
        CloudLlmProvider.OPENAI_LLM -> CloudLlmProvider.OPENAI_LLM.defaultBaseUrl
        CloudLlmProvider.CUSTOM_OPENAI_COMPAT -> resolvedCustomLlmBaseUrl()
        CloudLlmProvider.USE_LOCAL_LLM,
        CloudLlmProvider.OFF -> ""
    }

    fun effectiveLlmModel(): String = when (llmProvider) {
        CloudLlmProvider.GROQ_LLM -> {
            val direct = llmModel.trim()
            if (isStaleHostedLlmModel(direct, CloudLlmProvider.OPENAI_LLM.defaultModel, customLlmModel)) {
                CloudLlmProvider.GROQ_LLM.defaultModel
            } else {
                direct
            }
        }

        CloudLlmProvider.OPENAI_LLM -> {
            val direct = llmModel.trim()
            if (isStaleHostedLlmModel(direct, CloudLlmProvider.GROQ_LLM.defaultModel, customLlmModel)) {
                CloudLlmProvider.OPENAI_LLM.defaultModel
            } else {
                direct
            }
        }

        CloudLlmProvider.CUSTOM_OPENAI_COMPAT -> resolvedCustomLlmModel()
        CloudLlmProvider.USE_LOCAL_LLM,
        CloudLlmProvider.OFF -> ""
    }

    fun withSttProvider(next: CloudSttProvider): CloudConfig {
        val savedCustomUrl = if (sttProvider == CloudSttProvider.CUSTOM_WHISPER) {
            resolvedCustomSttBaseUrl()
        } else {
            customSttBaseUrl.trim()
        }
        val savedCustomModel = if (sttProvider == CloudSttProvider.CUSTOM_WHISPER) {
            resolvedCustomSttModel()
        } else {
            customSttModel.trim()
        }
        val nextUrl = if (next == CloudSttProvider.CUSTOM_WHISPER) savedCustomUrl else next.defaultBaseUrl
        val nextModel = if (next == CloudSttProvider.CUSTOM_WHISPER) {
            savedCustomModel.ifEmpty { next.defaultModel }
        } else {
            next.defaultModel
        }
        return copy(
            sttProvider = next,
            sttBaseUrl = nextUrl,
            sttModel = nextModel,
            customSttBaseUrl = savedCustomUrl,
            customSttModel = savedCustomModel
        )
    }

    fun withLlmProvider(next: CloudLlmProvider): CloudConfig {
        val savedCustomUrl = if (llmProvider == CloudLlmProvider.CUSTOM_OPENAI_COMPAT) {
            resolvedCustomLlmBaseUrl()
        } else {
            customLlmBaseUrl.trim()
        }
        val savedCustomModel = if (llmProvider == CloudLlmProvider.CUSTOM_OPENAI_COMPAT) {
            resolvedCustomLlmModel()
        } else {
            customLlmModel.trim()
        }
        val nextUrl = if (next == CloudLlmProvider.CUSTOM_OPENAI_COMPAT) {
            savedCustomUrl.ifEmpty { next.defaultBaseUrl }
        } else {
            next.defaultBaseUrl
        }
        val nextModel = if (next == CloudLlmProvider.CUSTOM_OPENAI_COMPAT) {
            savedCustomModel.ifEmpty { next.defaultModel }
        } else {
            next.defaultModel
        }
        return copy(
            llmProvider = next,
            llmBaseUrl = nextUrl,
            llmModel = nextModel,
            customLlmBaseUrl = savedCustomUrl,
            customLlmModel = savedCustomModel
        )
    }

    fun withCustomStt(baseUrl: String, model: String = resolvedCustomSttModel()): CloudConfig {
        val cleanUrl = baseUrl.trim()
        val cleanModel = model.trim()
        return copy(
            sttProvider = CloudSttProvider.CUSTOM_WHISPER,
            sttBaseUrl = cleanUrl,
            sttModel = cleanModel,
            customSttBaseUrl = cleanUrl,
            customSttModel = cleanModel
        )
    }

    fun withCustomLlm(baseUrl: String, model: String = resolvedCustomLlmModel()): CloudConfig {
        val cleanUrl = baseUrl.trim()
        val cleanModel = model.trim()
        return copy(
            llmProvider = CloudLlmProvider.CUSTOM_OPENAI_COMPAT,
            llmBaseUrl = cleanUrl,
            llmModel = cleanModel,
            customLlmBaseUrl = cleanUrl,
            customLlmModel = cleanModel
        )
    }

    private fun resolvedCustomSttBaseUrl(): String {
        val direct = sttBaseUrl.trim()
        if (direct.isEmpty()) return ""
        return if (isHostedDefaultBaseUrl(direct)) {
            customSttBaseUrl.trim()
        } else {
            direct
        }
    }

    private fun resolvedCustomSttModel(): String {
        val direct = sttModel.trim()
        if (direct.isEmpty()) return customSttModel.trim().ifEmpty { CloudSttProvider.CUSTOM_WHISPER.defaultModel }
        return if (direct == CloudSttProvider.GROQ_WHISPER.defaultModel) {
            customSttModel.trim().ifEmpty { CloudSttProvider.CUSTOM_WHISPER.defaultModel }
        } else {
            direct
        }
    }

    private fun resolvedCustomLlmBaseUrl(): String {
        val direct = llmBaseUrl.trim()
        if (direct.isEmpty()) return ""
        return if (isHostedDefaultBaseUrl(direct)) {
            customLlmBaseUrl.trim().ifEmpty { CloudLlmProvider.CUSTOM_OPENAI_COMPAT.defaultBaseUrl }
        } else {
            direct
        }
    }

    private fun resolvedCustomLlmModel(): String {
        val direct = llmModel.trim()
        if (direct.isEmpty()) return ""
        return if (direct == CloudLlmProvider.GROQ_LLM.defaultModel ||
            direct == CloudLlmProvider.OPENAI_LLM.defaultModel
        ) {
            customLlmModel.trim().ifEmpty { CloudLlmProvider.CUSTOM_OPENAI_COMPAT.defaultModel }
        } else {
            direct
        }
    }

    private fun isHostedDefaultBaseUrl(url: String): Boolean {
        val clean = url.trim().trimEnd('/')
        return clean.equals(CloudSttProvider.GROQ_WHISPER.defaultBaseUrl, ignoreCase = true) ||
            clean.equals(CloudSttProvider.OPENAI_WHISPER.defaultBaseUrl, ignoreCase = true) ||
            clean.equals(CloudLlmProvider.GROQ_LLM.defaultBaseUrl, ignoreCase = true) ||
            clean.equals(CloudLlmProvider.OPENAI_LLM.defaultBaseUrl, ignoreCase = true)
    }

    private fun isStaleHostedSttModel(model: String, otherHostedDefault: String, savedCustom: String): Boolean {
        if (model.isEmpty()) return true
        if (!isHostedDefaultBaseUrl(sttBaseUrl)) return true
        if (model.contains(':')) return true
        if (model == otherHostedDefault) return true
        val saved = savedCustom.trim()
        return saved.isNotEmpty() && model == saved
    }

    private fun isStaleHostedLlmModel(model: String, otherHostedDefault: String, savedCustom: String): Boolean {
        if (model.isEmpty()) return true
        if (!isHostedDefaultBaseUrl(llmBaseUrl)) return true
        if (model.contains(':')) return true
        if (model == otherHostedDefault || model == CloudLlmProvider.CUSTOM_OPENAI_COMPAT.defaultModel) return true
        val saved = savedCustom.trim()
        return saved.isNotEmpty() && model == saved
    }
}

sealed interface SttRoute {
    data object LocalEngine : SttRoute
    data object LiveSystem : SttRoute
    data class CloudApi(
        val provider: CloudSttProvider,
        val baseUrl: String,
        val model: String
    ) : SttRoute
}

sealed interface LlmRoute {
    data object LocalEngine : LlmRoute
    data object RuleBasedOnly : LlmRoute
    data class CloudApi(
        val provider: CloudLlmProvider,
        val baseUrl: String,
        val model: String
    ) : LlmRoute
}

enum class CloudFailureStage {
    STT,
    LLM
}

sealed interface ExecutionPlan {
    data class RequireLocalModelSetup(
        val recommendedModelId: String,
        val reason: String
    ) : ExecutionPlan

    data class Error(val message: String) : ExecutionPlan

    data class Execute(
        val sttRoute: SttRoute,
        val llmRoute: LlmRoute,
        val allowNetwork: Boolean,
        val runAudioShield: Boolean,
        val autoFallbackOffline: Boolean,
        val modeTag: String,
        val usedOfflineFallback: Boolean = false
    ) : ExecutionPlan
}

object DictationRouter {

    fun planExecution(
        settings: AppSettings,
        hasLocalStt: Boolean,
        hasLocalLlm: Boolean,
        recommendedSttModelId: String = settings.selectedSttModelId,
        hasSttApiKey: Boolean = true,
        hasLlmApiKey: Boolean = true
    ): ExecutionPlan {
        return when (settings.dictationMode) {
            DictationMode.LOCAL_OFFLINE -> {
                if (!hasLocalStt) {
                    ExecutionPlan.RequireLocalModelSetup(
                        recommendedModelId = recommendedSttModelId,
                        reason = "Download an offline speech model to dictate privately."
                    )
                } else {
                    val llmRoute = if (settings.useLlmCleanup && hasLocalLlm) {
                        LlmRoute.LocalEngine
                    } else {
                        LlmRoute.RuleBasedOnly
                    }
                    ExecutionPlan.Execute(
                        sttRoute = SttRoute.LocalEngine,
                        llmRoute = llmRoute,
                        allowNetwork = false,
                        runAudioShield = true,
                        autoFallbackOffline = false,
                        modeTag = "Local",
                        usedOfflineFallback = false
                    )
                }
            }

            DictationMode.LIVE_SYSTEM -> {
                val llmRoute = if (settings.livePolishWithLocalLlm && hasLocalLlm) {
                    LlmRoute.LocalEngine
                } else {
                    LlmRoute.RuleBasedOnly
                }
                ExecutionPlan.Execute(
                    sttRoute = SttRoute.LiveSystem,
                    llmRoute = llmRoute,
                    allowNetwork = true,
                    runAudioShield = false,
                    autoFallbackOffline = false,
                    modeTag = "Live",
                    usedOfflineFallback = false
                )
            }

            DictationMode.CLOUD_BYOK -> planCloudByok(
                settings = settings,
                hasLocalStt = hasLocalStt,
                hasLocalLlm = hasLocalLlm,
                recommendedSttModelId = recommendedSttModelId,
                hasSttApiKey = hasSttApiKey,
                hasLlmApiKey = hasLlmApiKey
            )
        }
    }

    fun planManualPolish(
        settings: AppSettings,
        hasLocalLlm: Boolean,
        hasLlmApiKey: Boolean = true
    ): ExecutionPlan {
        return when (settings.dictationMode) {
            DictationMode.LOCAL_OFFLINE -> {
                val llmRoute = if (settings.useLlmCleanup && hasLocalLlm) {
                    LlmRoute.LocalEngine
                } else {
                    LlmRoute.RuleBasedOnly
                }
                ExecutionPlan.Execute(
                    sttRoute = SttRoute.LocalEngine,
                    llmRoute = llmRoute,
                    allowNetwork = false,
                    runAudioShield = false,
                    autoFallbackOffline = false,
                    modeTag = "Local"
                )
            }

            DictationMode.LIVE_SYSTEM -> {
                val llmRoute = if (settings.livePolishWithLocalLlm && hasLocalLlm) {
                    LlmRoute.LocalEngine
                } else {
                    LlmRoute.RuleBasedOnly
                }
                ExecutionPlan.Execute(
                    sttRoute = SttRoute.LiveSystem,
                    llmRoute = llmRoute,
                    allowNetwork = false,
                    runAudioShield = false,
                    autoFallbackOffline = false,
                    modeTag = "Live"
                )
            }

            DictationMode.CLOUD_BYOK -> {
                val llmResolution = resolveCloudLlmRoute(settings.cloudConfig, hasLocalLlm, hasLlmApiKey)
                if (llmResolution is LlmResolution.Error) {
                    return ExecutionPlan.Error(llmResolution.message)
                }
                val llmRoute = (llmResolution as LlmResolution.Resolved).route
                ExecutionPlan.Execute(
                    sttRoute = SttRoute.LocalEngine,
                    llmRoute = llmRoute,
                    allowNetwork = llmRoute is LlmRoute.CloudApi,
                    runAudioShield = false,
                    autoFallbackOffline = settings.cloudConfig.autoFallbackOffline,
                    modeTag = "Cloud"
                )
            }
        }
    }

    fun resolveCloudFallback(
        settings: AppSettings,
        failedStage: CloudFailureStage,
        cause: Throwable,
        hasLocalStt: Boolean,
        hasLocalLlm: Boolean
    ): ExecutionPlan {
        val detail = cause.message?.takeIf { it.isNotBlank() } ?: cause.javaClass.simpleName
        if (!settings.cloudConfig.autoFallbackOffline) {
            return ExecutionPlan.Error("Cloud ${failedStage.name} failed: $detail")
        }

        val fallbackLlm = when (settings.cloudConfig.llmProvider) {
            CloudLlmProvider.OFF -> LlmRoute.RuleBasedOnly
            else -> if (hasLocalLlm) LlmRoute.LocalEngine else LlmRoute.RuleBasedOnly
        }

        if (failedStage == CloudFailureStage.STT && !hasLocalStt) {
            return ExecutionPlan.Error("Cloud STT failed ($detail) and no local STT model is downloaded")
        }

        return ExecutionPlan.Execute(
            sttRoute = SttRoute.LocalEngine,
            llmRoute = fallbackLlm,
            allowNetwork = false,
            runAudioShield = true,
            autoFallbackOffline = false,
            modeTag = "Offline fallback",
            usedOfflineFallback = true
        )
    }

    private fun planCloudByok(
        settings: AppSettings,
        hasLocalStt: Boolean,
        hasLocalLlm: Boolean,
        recommendedSttModelId: String,
        hasSttApiKey: Boolean,
        hasLlmApiKey: Boolean
    ): ExecutionPlan {
        val cfg = settings.cloudConfig
        val sttRoute: SttRoute = when (cfg.sttProvider) {
            CloudSttProvider.USE_LOCAL_STT -> {
                if (!hasLocalStt) {
                    return ExecutionPlan.RequireLocalModelSetup(
                        recommendedModelId = recommendedSttModelId,
                        reason = "Download a local speech model or choose a cloud STT provider."
                    )
                }
                SttRoute.LocalEngine
            }

            CloudSttProvider.GROQ_WHISPER,
            CloudSttProvider.OPENAI_WHISPER,
            CloudSttProvider.CUSTOM_WHISPER -> {
                val baseUrl = cfg.effectiveSttBaseUrl()
                val model = cfg.effectiveSttModel()
                if (baseUrl.isBlank()) {
                    return ExecutionPlan.Error("Cloud STT base URL is required")
                }
                if (cfg.sttProvider.requiresHttps && !baseUrl.startsWith("https://", ignoreCase = true)) {
                    return ExecutionPlan.Error("HTTPS is required for ${cfg.sttProvider.label}")
                }
                if (model.isBlank()) {
                    return ExecutionPlan.Error("Cloud STT model name is required")
                }
                if (cfg.sttProvider.requiresApiKey && !hasSttApiKey) {
                    return ExecutionPlan.Error("API key required for ${cfg.sttProvider.label}")
                }
                SttRoute.CloudApi(cfg.sttProvider, baseUrl, model)
            }
        }

        val llmRoute = when (val res = resolveCloudLlmRoute(cfg, hasLocalLlm, hasLlmApiKey)) {
            is LlmResolution.Error -> return ExecutionPlan.Error(res.message)
            is LlmResolution.Resolved -> res.route
        }

        val usesNetwork = sttRoute is SttRoute.CloudApi || llmRoute is LlmRoute.CloudApi
        return ExecutionPlan.Execute(
            sttRoute = sttRoute,
            llmRoute = llmRoute,
            allowNetwork = usesNetwork,
            runAudioShield = true,
            autoFallbackOffline = cfg.autoFallbackOffline,
            modeTag = "Cloud",
            usedOfflineFallback = false
        )
    }

    private sealed interface LlmResolution {
        data class Resolved(val route: LlmRoute) : LlmResolution
        data class Error(val message: String) : LlmResolution
    }

    private fun resolveCloudLlmRoute(
        cfg: CloudConfig,
        hasLocalLlm: Boolean,
        hasLlmApiKey: Boolean
    ): LlmResolution {
        return when (cfg.llmProvider) {
            CloudLlmProvider.OFF -> LlmResolution.Resolved(LlmRoute.RuleBasedOnly)
            CloudLlmProvider.USE_LOCAL_LLM -> LlmResolution.Resolved(
                if (hasLocalLlm) LlmRoute.LocalEngine else LlmRoute.RuleBasedOnly
            )

            CloudLlmProvider.GROQ_LLM,
            CloudLlmProvider.OPENAI_LLM,
            CloudLlmProvider.CUSTOM_OPENAI_COMPAT -> {
                val baseUrl = cfg.effectiveLlmBaseUrl()
                val model = cfg.effectiveLlmModel()
                if (baseUrl.isBlank()) {
                    return LlmResolution.Error("Cloud LLM base URL is required")
                }
                if (cfg.llmProvider.requiresHttps && !baseUrl.startsWith("https://", ignoreCase = true)) {
                    return LlmResolution.Error("HTTPS is required for ${cfg.llmProvider.label}")
                }
                if (model.isBlank()) {
                    return LlmResolution.Error("Cloud LLM model name is required")
                }
                if (cfg.llmProvider.requiresApiKey && !hasLlmApiKey) {
                    return LlmResolution.Error("API key required for ${cfg.llmProvider.label}")
                }
                LlmResolution.Resolved(LlmRoute.CloudApi(cfg.llmProvider, baseUrl, model))
            }
        }
    }
}
