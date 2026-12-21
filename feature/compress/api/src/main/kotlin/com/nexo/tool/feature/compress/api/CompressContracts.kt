package com.nexo.tool.feature.compress.api

import com.nexo.tool.core.model.CompressPreset
import com.nexo.tool.core.model.CoverRef

data class CompressUiState(
    val sourceUriString: String? = null,
    val sourceFileName: String = "",
    val durationMs: Long = 0L,
    val originalSizeBytes: Long = 0L,
    val srcWidth: Int = 0,
    val srcHeight: Int = 0,
    val cover: CoverRef = CoverRef(),
    val selectedPreset: CompressPreset = CompressPreset.BALANCED_720P,
    val customBitrateKbps: Int = 2_000,
    val targetFps: Int = 0,
    val isHevcSupported: Boolean = false,
    val useHevc: Boolean = false,
    val keepAudio: Boolean = true,
    val outputBaseName: String = "compressed_video",
    val isInspecting: Boolean = false,
    val isExporting: Boolean = false,
    val errorMessage: String? = null
) {
    val hasSource: Boolean get() = !sourceUriString.isNullOrBlank()
    val effectiveBitrateBps: Int
        get() = if (selectedPreset == CompressPreset.CUSTOM) {
            customBitrateKbps * 1_000
        } else {
            selectedPreset.defaultBitrateBps
        }
    val estimatedSizeBytes: Long
        get() {
            if (durationMs <= 0L) return 0L
            val audioBps = if (keepAudio) 128_000L else 0L
            return ((effectiveBitrateBps.toLong() + audioBps) * durationMs) / 8_000L
        }
    val estimatedSavingsPercent: Int
        get() {
            if (originalSizeBytes <= 0L || estimatedSizeBytes <= 0L) return 0
            val diff = originalSizeBytes - estimatedSizeBytes
            return ((diff * 100L) / originalSizeBytes).toInt().coerceIn(0, 99)
        }
    val canExport: Boolean get() = hasSource && !isInspecting && !isExporting
}

sealed interface CompressUiEvent {
    data class PickSourceVideo(val uriString: String) : CompressUiEvent
    data class SelectPreset(val preset: CompressPreset) : CompressUiEvent
    data class ChangeCustomBitrate(val bitrateKbps: Int) : CompressUiEvent
    data class SelectTargetFps(val fps: Int) : CompressUiEvent
    data class ToggleHevc(val enabled: Boolean) : CompressUiEvent
    data class ToggleKeepAudio(val keepAudio: Boolean) : CompressUiEvent
    data class UpdateOutputName(val name: String) : CompressUiEvent
    data object DismissError : CompressUiEvent
    data object QueueCompress : CompressUiEvent
}

sealed interface CompressEffect {
    data class ExportQueued(val outputFileName: String) : CompressEffect
    data class ShowMessage(val text: String) : CompressEffect
}
