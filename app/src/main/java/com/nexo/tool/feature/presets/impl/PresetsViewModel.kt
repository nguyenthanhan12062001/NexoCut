package com.nexo.tool.feature.presets.impl

import androidx.lifecycle.ViewModel
import com.nexo.tool.core.model.AudioOutputFormat
import com.nexo.tool.core.model.PresetCategory
import com.nexo.tool.core.model.PresetIconKind
import com.nexo.tool.core.model.ToolPreset
import com.nexo.tool.feature.presets.api.PresetsUiEvent
import com.nexo.tool.feature.presets.api.PresetsUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class PresetsViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(
        PresetsUiState(
            presets = listOf(
                ToolPreset(
                    id = "p_short_60",
                    title = "Video ngắn 60s • Gối đầu 3s",
                    subtitle = "Cắt 1 phút, thêm 3s đoạn trước",
                    category = PresetCategory.VIDEO,
                    iconKind = PresetIconKind.VERTICAL_CLIP,
                    segmentDurationMs = 60_000L,
                    overlapMs = 3_000L
                ),
                ToolPreset(
                    id = "p_hd_1080",
                    title = "Full HD 1080p",
                    subtitle = "Chất lượng cao, 60fps • Gối đầu 2s",
                    category = PresetCategory.VIDEO,
                    iconKind = PresetIconKind.LANDSCAPE_HD,
                    segmentDurationMs = 120_000L,
                    overlapMs = 2_000L
                ),
                ToolPreset(
                    id = "p_reel_30",
                    title = "Clip dọc 30s",
                    subtitle = "9:16, 30s • Gối đầu 1s",
                    category = PresetCategory.VIDEO,
                    iconKind = PresetIconKind.SHORT_REEL,
                    segmentDurationMs = 30_000L,
                    overlapMs = 1_000L
                ),
                ToolPreset(
                    id = "p_bal_720",
                    title = "MP4 720p",
                    subtitle = "Cân bằng chất lượng • Không gối đầu",
                    category = PresetCategory.VIDEO,
                    iconKind = PresetIconKind.BALANCED_VIDEO,
                    segmentDurationMs = 90_000L,
                    overlapMs = 0L
                ),
                ToolPreset(
                    id = "p_mp3_320",
                    title = "MP3 320kbps Studio",
                    subtitle = "Âm thanh chất lượng tối đa, thẻ ID3",
                    category = PresetCategory.AUDIO,
                    iconKind = PresetIconKind.AUDIO_STUDIO,
                    audioFormat = AudioOutputFormat.MP3_320
                ),
                ToolPreset(
                    id = "p_mp3_192",
                    title = "Podcast 192kbps",
                    subtitle = "Gọn nhẹ, rõ giọng nói",
                    category = PresetCategory.AUDIO,
                    iconKind = PresetIconKind.AUDIO_STUDIO,
                    audioFormat = AudioOutputFormat.MP3_192
                )
            )
        )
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
                            "Cắt ${event.segmentDurationSeconds}s • Gối đầu ${event.overlapSeconds}s"
                        } else {
                            "Định dạng ${event.audioFormat.label}"
                        }
                    },
                    category = event.category,
                    iconKind = if (event.category == PresetCategory.VIDEO) {
                        PresetIconKind.VERTICAL_CLIP
                    } else {
                        PresetIconKind.AUDIO_STUDIO
                    },
                    segmentDurationMs = if (event.category == PresetCategory.VIDEO) {
                        event.segmentDurationSeconds.coerceIn(10, 3600) * 1000L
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
                _uiState.update { state ->
                    state.copy(
                        selectedCategory = event.category,
                        presets = listOf(preset) + state.presets,
                        showCreateDialog = false
                    )
                }
            }
            is PresetsUiEvent.DeletePreset -> {
                _uiState.update { state ->
                    state.copy(presets = state.presets.filterNot { it.id == event.presetId })
                }
            }
        }
    }
}
