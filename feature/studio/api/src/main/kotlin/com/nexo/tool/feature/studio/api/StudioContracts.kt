package com.nexo.tool.feature.studio.api

import com.nexo.tool.core.model.RecentProject

sealed interface NexoDestination {
    data object Studio : NexoDestination
    data object VideoSplitter : NexoDestination
    data object AudioStudio : NexoDestination
    data object ExportQueue : NexoDestination
    data object Presets : NexoDestination
    data object Settings : NexoDestination
    data object LanguagePicker : NexoDestination
    data object Merge : NexoDestination
    data object Compress : NexoDestination
}

data class StudioUiState(
    val searchQuery: String = "",
    val recentProjects: List<RecentProject> = emptyList(),
    val appVersionLabel: String = "v1.10.0"
)

sealed interface StudioUiEvent {
    data class SearchChanged(val query: String) : StudioUiEvent
    data object OpenVideoSplitter : StudioUiEvent
    data object OpenAudioExtractor : StudioUiEvent
    data object OpenAudioEditor : StudioUiEvent
    data object OpenMerge : StudioUiEvent
    data object OpenCompress : StudioUiEvent
    data class OpenRecentProject(val project: RecentProject) : StudioUiEvent
    data class DeleteRecentProject(val projectId: String) : StudioUiEvent
    data object ClearRecentProjects : StudioUiEvent
}
