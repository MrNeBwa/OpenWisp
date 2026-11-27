package com.wispflow.app

import com.wispflow.app.data.AppThemeId
import com.wispflow.app.data.LocaleHelper
import com.wispflow.app.ui.components.localizedModeTagRes
import com.wispflow.app.ui.components.localizedPipelineStatusRes
import com.wispflow.app.ui.components.shortLanguageLabelRes
import com.wispflow.app.ui.theme.OpenWispPalettes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LocaleAndUiHelpersTest {

    @Test
    fun localeHelperNormalizesSupportedCodes() {
        assertEquals("en", LocaleHelper.normalizeLocaleCode("en"))
        assertEquals("en", LocaleHelper.normalizeLocaleCode("  EN "))
        assertEquals("de", LocaleHelper.normalizeLocaleCode("de"))
        assertEquals("de", LocaleHelper.normalizeLocaleCode("DE"))
        assertEquals("system", LocaleHelper.normalizeLocaleCode("system"))
        assertEquals("system", LocaleHelper.normalizeLocaleCode(""))
        assertEquals("system", LocaleHelper.normalizeLocaleCode(null))
        assertEquals("system", LocaleHelper.normalizeLocaleCode("fr"))
    }

    @Test
    fun localizedResourceMappingsCoverAllKnownStatusesAndModes() {
        assertEquals(R.string.history_mode_local, localizedModeTagRes("Local"))
        assertEquals(R.string.history_mode_live, localizedModeTagRes("Live"))
        assertEquals(R.string.history_mode_cloud, localizedModeTagRes("Cloud"))
        assertEquals(R.string.history_mode_fallback, localizedModeTagRes("Offline fallback"))
        assertNull(localizedModeTagRes("unknown"))

        val statuses = listOf(
            "Cleaning audio...",
            "Transcribing...",
            "Polishing...",
            "Cloud STT...",
            "Cloud polishing...",
            "Loading model...",
            "Loading editor...",
            "Finishing..."
        )
        statuses.forEach { status ->
            assertNotNull("Expected @StringRes mapping for '$status'", localizedPipelineStatusRes(status))
        }
        assertNull(localizedPipelineStatusRes("Custom status"))

        assertEquals(R.string.home_lang_short_en, shortLanguageLabelRes("en"))
        assertEquals(R.string.home_lang_short_de, shortLanguageLabelRes("de"))
        assertEquals(R.string.home_lang_short_ru, shortLanguageLabelRes("ru"))
        assertEquals(R.string.home_lang_short_pl, shortLanguageLabelRes("pl"))
        assertEquals(R.string.home_lang_short_auto, shortLanguageLabelRes("auto"))
        assertEquals(R.string.home_lang_short_auto, shortLanguageLabelRes(""))
    }

    @Test
    fun allThemePalettesMaintainSurfaceTextAndPrimaryContrast() {
        AppThemeId.entries.forEach { themeId ->
            val palette = OpenWispPalettes.forTheme(themeId, darkSystem = themeId != AppThemeId.PAPER)
            assertNotEquals("Primary and onPrimary must contrast for $themeId", palette.primary, palette.onPrimary)
            assertNotEquals("Surface and textPrimary must contrast for $themeId", palette.surface, palette.textPrimary)
            assertNotEquals("Background and border must be distinct for $themeId", palette.bg, palette.border)
        }
        val obsidian = OpenWispPalettes.Obsidian
        val paper = OpenWispPalettes.Paper
        assertNotEquals(obsidian.surface, paper.surface)
        assertNotEquals(obsidian.textPrimary, paper.textPrimary)
    }
}
