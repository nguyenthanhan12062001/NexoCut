package com.nexo.tool.feature.presets.impl

import androidx.lifecycle.ViewModel
import com.nexo.tool.core.model.PresetCategory
import com.nexo.tool.core.model.PresetIconKind
import com.nexo.tool.core.model.ToolPreset
import com.nexo.tool.feature.presets.api.PresetsRepository
import com.nexo.tool.feature.presets.api.PresetsUiEvent
import com.nexo.tool.feature.presets.api.PresetsUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class PresetsViewModel(
    private val repository: PresetsRepository? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PresetsUiState(presets = repository?.readPresets().orEmpty())
    )
    val uiState: StateFlow<PresetsUiState> = _uiState.asStateFlow()

    fun onEvent(event: PresetsUiEvent) {
        when (event) {
            is PresetsUiEvent.SelectCategory -> {
                _uiState.update { it.copy(selectedCategory = event.category) }
            }
            is PresetsUiEvent.SetCreateDialogVisible -> {
                _uiState.update { it.copy(showCreateDialog = event.visible) }
            }
            is PresetsUiEvent.CreatePreset -> {
                val safeTitle = event.title.trim()
                if (safeTitle.isEmpty()) return
                val preset = ToolPreset(
                    id = "custom_${System.nanoTime()}",
                    title = safeTitle,
                    subtitle = event.subtitle.trim().ifEmpty {
                        if (event.category == PresetCategory.VIDEO) {
                            "${event.segmentDurationSeconds.coerceIn(5, 3600)}s • ${event.overlapSeconds.coerceIn(0, 30)}s overlap"
                        } else {
                            event.audioFormat.label
                        }
                    },
                    category = event.category,
                    iconKind = if (event.category == PresetCategory.VIDEO) {
                        PresetIconKind.VERTICAL_CLIP
                    } else {
                        PresetIconKind.AUDIO_STUDIO
                    },
                    segmentDurationMs = if (event.category == PresetCategory.VIDEO) {
                        event.segmentDurationSeconds.coerceIn(5, 3600) * 1000L
                    } else {
                        null
                    },
                    overlapMs = if (event.category == PresetCategory.VIDEO) {
                        event.overlapSeconds.coerceIn(0, 30) * 1000L
                    } else {
                        null
                    },
                    audioFormat = if (event.category == PresetCategory.AUDIO) event.audioFormat else null
                )
                val nextPresets = listOf(preset) + _uiState.value.presets
                repository?.savePresets(nextPresets)
                _uiState.update { state ->
                    state.copy(
                        selectedCategory = event.category,
                        presets = nextPresets,
                        showCreateDialog = false
                    )
                }
            }
            is PresetsUiEvent.DeletePreset -> {
                val nextPresets = _uiState.value.presets.filterNot { it.id == event.presetId }
                repository?.savePresets(nextPresets)
                _uiState.update { it.copy(presets = nextPresets) }
            }
        }
    }
}
