package com.nexo.tool.feature.settings.api

import com.nexo.tool.core.model.VideoCoverEmbedMode

const val APP_AUTHOR_NAME: String = "Nguyen Thanh An"

enum class ThemeMode(val storageKey: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromStorageKey(key: String?): ThemeMode =
            entries.firstOrNull { it.storageKey == key } ?: SYSTEM
    }
}

enum class AppLanguage(
    val languageTag: String,
    val badgeCode: String,
    val nativeName: String
) {
    SYSTEM("", "AUTO", "System"),
    VI("vi", "VI", "Tiếng Việt"),
    EN("en", "EN", "English");

    fun resolveEffectiveLanguageTag(systemLanguageCode: String): String = when (this) {
        SYSTEM -> if (systemLanguageCode.lowercase().startsWith("vi")) "vi" else "en"
        VI -> "vi"
        EN -> "en"
    }

    companion object {
        fun fromLanguageTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.languageTag == tag } ?: SYSTEM
    }
}

interface SettingsRepository {
    fun readThemeMode(): ThemeMode
    fun saveThemeMode(mode: ThemeMode)
    fun readLanguage(): AppLanguage
    fun saveLanguage(language: AppLanguage)
    fun readOutputFolderUri(): String?
    fun readOutputFolderLabel(): String?
    fun saveOutputFolder(uriString: String?, displayLabel: String?)
    fun readVideoCoverEmbedMode(): VideoCoverEmbedMode = VideoCoverEmbedMode.MP4_METADATA_ATOM
    fun saveVideoCoverEmbedMode(mode: VideoCoverEmbedMode) {}
}

data class SettingsUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val selectedLanguage: AppLanguage = AppLanguage.SYSTEM,
    val outputFolderUri: String? = null,
    val outputFolderLabel: String? = null,
    val videoCoverEmbedMode: VideoCoverEmbedMode = VideoCoverEmbedMode.MP4_METADATA_ATOM,
    val appVersionLabel: String = "v1.6.0",
    val coreBackendName: String = "Reference",
    val authorName: String = APP_AUTHOR_NAME
) {
    val isNativeCppActive: Boolean get() = coreBackendName == "cpp17-jni"
}

sealed interface SettingsUiEvent {
    data class SelectThemeMode(val mode: ThemeMode) : SettingsUiEvent
    data class SelectLanguage(val language: AppLanguage) : SettingsUiEvent
    data class SelectOutputFolder(val uriString: String, val displayLabel: String) : SettingsUiEvent
    data object ResetOutputFolder : SettingsUiEvent
    data class SelectVideoCoverEmbedMode(val mode: VideoCoverEmbedMode) : SettingsUiEvent
}

sealed interface SettingsEffect {
    data class LanguageUpdated(val language: AppLanguage) : SettingsEffect
    data class ThemeUpdated(val mode: ThemeMode) : SettingsEffect
    data class OutputFolderUpdated(val isCustom: Boolean, val displayLabel: String?) : SettingsEffect
    data class VideoCoverEmbedModeUpdated(val mode: VideoCoverEmbedMode) : SettingsEffect
}
