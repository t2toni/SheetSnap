package com.sheetsnap.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sheetsnap.app.model.EnhancementMode
import com.sheetsnap.app.model.ScanLanguage
import com.sheetsnap.app.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "sheetsnap_settings")

data class AppSettings(
    val ocrLanguage: ScanLanguage = ScanLanguage.ENGLISH,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val outputFolderUri: String? = null,
    val outputFolderName: String = "App Documents (Internal)",
    val autoEnhance: Boolean = true,
    val defaultEnhancementMode: EnhancementMode = EnhancementMode.AUTO,
    val confidenceThreshold: Float = 0.78f
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val OCR_LANGUAGE = stringPreferencesKey("ocr_language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val OUTPUT_FOLDER_URI = stringPreferencesKey("output_folder_uri")
        val OUTPUT_FOLDER_NAME = stringPreferencesKey("output_folder_name")
        val AUTO_ENHANCE = booleanPreferencesKey("auto_enhance")
        val ENHANCEMENT_MODE = stringPreferencesKey("enhancement_mode")
        val CONFIDENCE_THRESHOLD = floatPreferencesKey("confidence_threshold")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val lang = prefs[Keys.OCR_LANGUAGE]?.let {
            runCatching { ScanLanguage.valueOf(it) }.getOrNull()
        } ?: ScanLanguage.ENGLISH

        val theme = prefs[Keys.THEME_MODE]?.let {
            runCatching { ThemeMode.valueOf(it) }.getOrNull()
        } ?: ThemeMode.SYSTEM

        val enhanceMode = prefs[Keys.ENHANCEMENT_MODE]?.let {
            runCatching { EnhancementMode.valueOf(it) }.getOrNull()
        } ?: EnhancementMode.AUTO

        AppSettings(
            ocrLanguage = lang,
            themeMode = theme,
            outputFolderUri = prefs[Keys.OUTPUT_FOLDER_URI],
            outputFolderName = prefs[Keys.OUTPUT_FOLDER_NAME] ?: "App Documents (Internal)",
            autoEnhance = prefs[Keys.AUTO_ENHANCE] ?: true,
            defaultEnhancementMode = enhanceMode,
            confidenceThreshold = prefs[Keys.CONFIDENCE_THRESHOLD] ?: 0.78f
        )
    }

    suspend fun setOcrLanguage(language: ScanLanguage) {
        context.dataStore.edit { it[Keys.OCR_LANGUAGE] = language.name }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setOutputFolder(uriString: String?, displayName: String) {
        context.dataStore.edit {
            if (uriString == null) {
                it.remove(Keys.OUTPUT_FOLDER_URI)
                it[Keys.OUTPUT_FOLDER_NAME] = "App Documents (Internal)"
            } else {
                it[Keys.OUTPUT_FOLDER_URI] = uriString
                it[Keys.OUTPUT_FOLDER_NAME] = displayName
            }
        }
    }

    suspend fun setAutoEnhance(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_ENHANCE] = enabled }
    }

    suspend fun setEnhancementMode(mode: EnhancementMode) {
        context.dataStore.edit { it[Keys.ENHANCEMENT_MODE] = mode.name }
    }

    suspend fun setConfidenceThreshold(threshold: Float) {
        context.dataStore.edit { it[Keys.CONFIDENCE_THRESHOLD] = threshold.coerceIn(0.5f, 0.95f) }
    }
}
