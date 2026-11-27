package com.wispflow.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class SettingsRepository(context: Context) {
    companion object {
        private const val SECRETS_PREFS_NAME = "openwisp_secrets"
        private const val KEY_CLOUD_STT_API = "cloud_stt_api_key"
        private const val KEY_CLOUD_LLM_API = "cloud_llm_api_key"
    }

    private val appContext = context.applicationContext
    private val storageFile = File(appContext.filesDir, "wispflow_state.json")
    private val secretPrefs = appContext.getSharedPreferences(SECRETS_PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val lock = Any()
    private val _settings = MutableStateFlow(loadFromDisk())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val current: AppSettings
        get() = _settings.value

    private fun loadFromDisk(): AppSettings {
        return try {
            if (storageFile.exists()) {
                val parsed = json.decodeFromString<AppSettings>(storageFile.readText(Charsets.UTF_8))
                syncBuiltInProfiles(parsed)
            } else {
                AppSettings()
            }
        } catch (_: Exception) {
            AppSettings()
        }
    }

    /**
     * Refreshes built-in profile definitions on app upgrades while preserving
     * all user-created custom profiles and the active selection.
     */
    private fun syncBuiltInProfiles(parsed: AppSettings): AppSettings {
        val defaults = defaultProfiles()
        val customProfiles = parsed.profiles.filter { !it.isBuiltIn }
        val merged = defaults + customProfiles
        val activeId = if (merged.any { it.id == parsed.activeProfileId }) {
            parsed.activeProfileId
        } else {
            DEFAULT_PERSONAL_PROFILE_ID
        }
        // Cap saved thread counts to <= 6 to prevent big.LITTLE spin-barrier oversubscription
        val safeThreads = parsed.cpuThreads.coerceIn(2, 6)
        return parsed.copy(
            profiles = merged,
            activeProfileId = activeId,
            cpuThreads = safeThreads
        )
    }

    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        synchronized(lock) {
            val next = transform(_settings.value)
            _settings.value = next
            saveToDisk(next)
            return next
        }
    }

    private fun saveToDisk(value: AppSettings) {
        try {
            val tmp = File(appContext.filesDir, "wispflow_state.json.tmp")
            tmp.writeText(json.encodeToString(value), Charsets.UTF_8)
            tmp.renameTo(storageFile)
        } catch (_: Exception) {
            // Ignore write errors safely
        }
    }

    fun addHistoryEntry(entry: DictationEntry) {
        update { s ->
            val updated = (listOf(entry) + s.history).take(80)
            s.copy(history = updated)
        }
    }

    fun deleteHistoryEntry(id: String) {
        update { s ->
            s.copy(history = s.history.filterNot { it.id == id })
        }
    }

    fun addPersonalSample(sample: String) {
        val clean = sample.trim()
        if (clean.length < 3) return
        update { s ->
            if (s.personalSamples.any { it.equals(clean, ignoreCase = true) }) s
            else s.copy(personalSamples = (listOf(clean) + s.personalSamples).take(30))
        }
    }

    fun removePersonalSample(sample: String) {
        update { s ->
            s.copy(personalSamples = s.personalSamples.filterNot { it == sample })
        }
    }

    fun getCloudSttApiKey(): String = secretPrefs.getString(KEY_CLOUD_STT_API, "").orEmpty()

    fun setCloudSttApiKey(key: String) {
        val trimmed = key.trim()
        secretPrefs.edit().apply {
            if (trimmed.isEmpty()) remove(KEY_CLOUD_STT_API) else putString(KEY_CLOUD_STT_API, trimmed)
        }.apply()
    }

    fun getCloudLlmApiKey(): String = secretPrefs.getString(KEY_CLOUD_LLM_API, "").orEmpty()

    fun setCloudLlmApiKey(key: String) {
        val trimmed = key.trim()
        secretPrefs.edit().apply {
            if (trimmed.isEmpty()) remove(KEY_CLOUD_LLM_API) else putString(KEY_CLOUD_LLM_API, trimmed)
        }.apply()
    }
}
