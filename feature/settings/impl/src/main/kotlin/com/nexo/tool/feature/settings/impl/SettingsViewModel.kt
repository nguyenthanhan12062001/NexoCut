package com.nexo.tool.feature.settings.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexo.tool.feature.settings.api.SettingsEffect
import com.nexo.tool.feature.settings.api.SettingsRepository
import com.nexo.tool.feature.settings.api.SettingsUiEvent
import com.nexo.tool.feature.settings.api.SettingsUiState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repository: SettingsRepository,
    appVersionLabel: String,
    coreBackendName: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            themeMode = repository.readThemeMode(),
            selectedLanguage = repository.readLanguage(),
            outputFolderUri = repository.readOutputFolderUri(),
            outputFolderLabel = repository.readOutputFolderLabel(),
            videoCoverEmbedMode = repository.readVideoCoverEmbedMode(),
            appVersionLabel = appVersionLabel,
            coreBackendName = coreBackendName
        )
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<SettingsEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<SettingsEffect> = _effects.asSharedFlow()

    fun onEvent(event: SettingsUiEvent) {
        when (event) {
            is SettingsUiEvent.SelectThemeMode -> {
                if (_uiState.value.themeMode == event.mode) return
                repository.saveThemeMode(event.mode)
                _uiState.update { it.copy(themeMode = event.mode) }
                viewModelScope.launch { _effects.emit(SettingsEffect.ThemeUpdated(event.mode)) }
            }
            is SettingsUiEvent.SelectLanguage -> {
                if (_uiState.value.selectedLanguage == event.language) return
                repository.saveLanguage(event.language)
                _uiState.update { it.copy(selectedLanguage = event.language) }
                viewModelScope.launch { _effects.emit(SettingsEffect.LanguageUpdated(event.language)) }
            }
            is SettingsUiEvent.SelectOutputFolder -> {
                repository.saveOutputFolder(event.uriString, event.displayLabel)
                _uiState.update {
                    it.copy(
                        outputFolderUri = event.uriString,
                        outputFolderLabel = event.displayLabel
                    )
                }
                viewModelScope.launch {
                    _effects.emit(SettingsEffect.OutputFolderUpdated(isCustom = true, displayLabel = event.displayLabel))
                }
            }
            SettingsUiEvent.ResetOutputFolder -> {
                if (_uiState.value.outputFolderUri == null) return
                repository.saveOutputFolder(null, null)
                _uiState.update { it.copy(outputFolderUri = null, outputFolderLabel = null) }
                viewModelScope.launch {
                    _effects.emit(SettingsEffect.OutputFolderUpdated(isCustom = false, displayLabel = null))
                }
            }
            is SettingsUiEvent.SelectVideoCoverEmbedMode -> {
                if (_uiState.value.videoCoverEmbedMode == event.mode) return
                repository.saveVideoCoverEmbedMode(event.mode)
                _uiState.update { it.copy(videoCoverEmbedMode = event.mode) }
                viewModelScope.launch {
                    _effects.emit(SettingsEffect.VideoCoverEmbedModeUpdated(event.mode))
                }
            }
        }
    }
}
