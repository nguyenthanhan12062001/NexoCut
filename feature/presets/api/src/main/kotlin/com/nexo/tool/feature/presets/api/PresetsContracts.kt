package com.nexo.tool.feature.presets.api

import com.nexo.tool.core.model.AudioOutputFormat
import com.nexo.tool.core.model.PresetCategory
import com.nexo.tool.core.model.ToolPreset

data class PresetsUiState(
    val selectedCategory: PresetCategory = PresetCategory.VIDEO,
    val presets: List<ToolPreset> = emptyList(),
    val showCreateDialog: Boolean = false
) {
    val filteredPresets: List<ToolPreset>
        get() = presets.filter { it.category == selectedCategory }
}

sealed interface PresetsUiEvent {
    data class SelectCategory(val category: PresetCategory) : PresetsUiEvent
    data class SetCreateDialogVisible(val visible: Boolean) : PresetsUiEvent
    data class CreatePreset(
        val title: String,
        val subtitle: String,
        val category: PresetCategory,
        val segmentDurationSeconds: Int,
        val overlapSeconds: Int,
        val audioFormat: AudioOutputFormat
    ) : PresetsUiEvent
    data class DeletePreset(val presetId: String) : PresetsUiEvent
}

interface PresetsRepository {
    fun readPresets(): List<ToolPreset>
    fun savePresets(presets: List<ToolPreset>)
}
