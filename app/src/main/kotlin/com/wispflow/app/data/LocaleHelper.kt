package com.wispflow.app.data

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.io.File
import java.util.Locale

/**
 * Live app locale helper supporting:
 * - API 33+: platform [LocaleManager.setApplicationLocales]
 * - API 28-32: persisted locale preference + [Configuration.setLocale] context wrapping & recreate
 */
object LocaleHelper {
    private const val PREFS_NAME = "openwisp_locale"
    private const val KEY_APP_LOCALE = "app_locale"

    fun normalizeLocaleCode(code: String?): String = when (code?.trim()?.lowercase(Locale.ROOT)) {
        "en" -> "en"
        "de" -> "de"
        else -> "system"
    }

    fun getSavedLocale(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cached = prefs.getString(KEY_APP_LOCALE, null)
        if (cached != null) return normalizeLocaleCode(cached)

        val stateFile = File(context.filesDir, "wispflow_state.json")
        if (stateFile.exists()) {
            val raw = runCatching { stateFile.readText(Charsets.UTF_8) }.getOrDefault("")
            val match = Regex(""""appLocale"\s*:\s*"([^"]+)"""").find(raw)
            if (match != null) {
                val parsed = normalizeLocaleCode(match.groupValues[1])
                prefs.edit().putString(KEY_APP_LOCALE, parsed).apply()
                return parsed
            }
        }
        return "system"
    }

    fun saveLocale(context: Context, localeCode: String) {
        val normalized = normalizeLocaleCode(localeCode)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_APP_LOCALE, normalized)
            .apply()
    }

    /**
     * Applies [localeCode] live and returns true if an Activity on API < 33 should call recreate().
     */
    fun applyAppLocale(context: Context, localeCode: String): Boolean {
        val normalized = normalizeLocaleCode(localeCode)
        saveLocale(context, normalized)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val lm = context.getSystemService(LocaleManager::class.java)
            val target = if (normalized == "system") {
                LocaleList.getEmptyLocaleList()
            } else {
                LocaleList.forLanguageTags(normalized)
            }
            if (lm != null && lm.applicationLocales != target) {
                lm.applicationLocales = target
            }
            return false
        }
        return true
    }

    /**
     * Reads the active platform per-app locale on API 33+, or null on API < 33.
     */
    fun readSystemPerAppLocale(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val lm = context.getSystemService(LocaleManager::class.java) ?: return null
        val locales = lm.applicationLocales
        if (locales.isEmpty) return "system"
        val firstTag = locales[0]?.language?.lowercase(Locale.ROOT)
        return when (firstTag) {
            "en" -> "en"
            "de" -> "de"
            else -> "system"
        }
    }

    fun wrapBaseContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return base
        }
        val localeCode = getSavedLocale(base)
        if (localeCode == "system") {
            val sysLocale = systemDefaultLocale()
            Locale.setDefault(sysLocale)
            return base
        }
        val targetLocale = Locale.forLanguageTag(localeCode)
        Locale.setDefault(targetLocale)
        val config = Configuration(base.resources.configuration).apply {
            setLocale(targetLocale)
            setLayoutDirection(targetLocale)
        }
        return base.createConfigurationContext(config)
    }

    fun localizedContext(context: Context, localeCode: String): Context {
        val normalized = normalizeLocaleCode(localeCode)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return context
        }
        val targetLocale = if (normalized == "system") {
            systemDefaultLocale()
        } else {
            Locale.forLanguageTag(normalized)
        }
        val config = Configuration(context.resources.configuration).apply {
            setLocale(targetLocale)
        }
        return context.createConfigurationContext(config)
    }

    private fun systemDefaultLocale(): Locale {
        val sysLocales = Resources.getSystem().configuration.locales
        return if (sysLocales.isEmpty) Locale.getDefault() else sysLocales[0]
    }
}
