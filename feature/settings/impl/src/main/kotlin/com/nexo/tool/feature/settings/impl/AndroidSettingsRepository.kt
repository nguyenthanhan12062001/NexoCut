package com.nexo.tool.feature.settings.impl

import android.content.Context
import com.nexo.tool.core.model.VideoCoverEmbedMode
import com.nexo.tool.feature.settings.api.AppLanguage
import com.nexo.tool.feature.settings.api.SettingsRepository
import com.nexo.tool.feature.settings.api.ThemeMode

class AndroidSettingsRepository(context: Context) : SettingsRepository {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readThemeMode(): ThemeMode =
        ThemeMode.fromStorageKey(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.storageKey))

    override fun saveThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.storageKey).apply()
    }

    override fun readLanguage(): AppLanguage =
        AppLanguage.fromLanguageTag(prefs.getString(KEY_LANGUAGE_TAG, AppLanguage.SYSTEM.languageTag))

    override fun saveLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE_TAG, language.languageTag).apply()
    }

    override fun readOutputFolderUri(): String? =
        prefs.getString(KEY_OUTPUT_FOLDER_URI, null)?.takeIf { it.isNotBlank() }

    override fun readOutputFolderLabel(): String? =
        prefs.getString(KEY_OUTPUT_FOLDER_LABEL, null)?.takeIf { it.isNotBlank() }

    override fun saveOutputFolder(uriString: String?, displayLabel: String?) {
        val editor = prefs.edit()
        if (uriString.isNullOrBlank()) {
            editor.remove(KEY_OUTPUT_FOLDER_URI)
            editor.remove(KEY_OUTPUT_FOLDER_LABEL)
        } else {
            editor.putString(KEY_OUTPUT_FOLDER_URI, uriString)
            editor.putString(KEY_OUTPUT_FOLDER_LABEL, displayLabel)
        }
        editor.apply()
    }

    override fun readVideoCoverEmbedMode(): VideoCoverEmbedMode =
        VideoCoverEmbedMode.fromStorageKey(
            prefs.getString(KEY_VIDEO_COVER_EMBED_MODE, VideoCoverEmbedMode.MP4_METADATA_ATOM.storageKey)
        )

    override fun saveVideoCoverEmbedMode(mode: VideoCoverEmbedMode) {
        prefs.edit().putString(KEY_VIDEO_COVER_EMBED_MODE, mode.storageKey).apply()
    }

    private companion object {
        const val PREFS_NAME = "nexocut_settings"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_LANGUAGE_TAG = "language_tag"
        const val KEY_OUTPUT_FOLDER_URI = "output_folder_uri"
        const val KEY_OUTPUT_FOLDER_LABEL = "output_folder_label"
        const val KEY_VIDEO_COVER_EMBED_MODE = "video_cover_embed_mode"
    }
}
