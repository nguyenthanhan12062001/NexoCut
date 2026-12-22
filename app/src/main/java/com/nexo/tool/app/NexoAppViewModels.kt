package com.nexo.tool.app

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.BuildConfig
import com.nexo.tool.core.common.DefaultDispatcherProvider
import com.nexo.tool.core.mediaandroid.AppStorageManager
import com.nexo.tool.core.mediaandroid.DefaultMediaPipelineRepository
import com.nexo.tool.core.nativeengine.JniNativeBridge
import com.nexo.tool.feature.audiostudio.impl.AudioStudioViewModel
import com.nexo.tool.feature.compress.impl.CompressViewModel
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiEvent
import com.nexo.tool.feature.exportqueue.impl.ExportQueueViewModel
import com.nexo.tool.feature.merge.impl.MergeViewModel
import com.nexo.tool.feature.presets.impl.AndroidPresetsRepository
import com.nexo.tool.feature.presets.impl.PresetsViewModel
import com.nexo.tool.feature.settings.api.AppStorageSummary
import com.nexo.tool.feature.settings.api.StorageCleanupGateway
import com.nexo.tool.feature.settings.impl.AndroidSettingsRepository
import com.nexo.tool.feature.settings.impl.SettingsViewModel
import com.nexo.tool.feature.videosplitter.impl.VideoSplitterViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Activity-scoped ViewModel container created via ViewModelProvider.Factory so export queue,
 * active jobs, editor plans, and settings survive screen rotations and configuration changes.
 */
internal class NexoAppHostViewModel(appContext: Context) : ViewModel() {

    val dispatchers = DefaultDispatcherProvider()
    val coreEngine = JniNativeBridge(allowFallback = BuildConfig.DEBUG)
    val settingsRepo = AndroidSettingsRepository(appContext)
    val presetsRepo = AndroidPresetsRepository(appContext)
    val recentStore = RecentProjectsStore(appContext)
    val queueStore = ExportQueueStore(appContext)

    private val _recentProjects = MutableStateFlow(recentStore.readAll())
    val recentProjects: StateFlow<List<com.nexo.tool.core.model.RecentProject>> = _recentProjects.asStateFlow()

    val storageGateway = object : StorageCleanupGateway {
        override suspend fun inspectStorage(): AppStorageSummary = withContext(dispatchers.io) {
            val s = AppStorageManager.inspectStorage(appContext)
            AppStorageSummary(s.legacyExportBytes, s.legacyExportCount, s.cacheBytes, s.cacheFileCount)
        }

        override suspend fun moveLegacyExportsOut(): Int = withContext(dispatchers.io) {
            AppStorageManager.migrateLegacyExportsToPublicMedia(appContext)
        }

        override suspend fun deleteLegacyExports(): Int = withContext(dispatchers.io) {
            AppStorageManager.clearLegacyExports(appContext)
        }

        override suspend fun clearAppCache(): Int = withContext(dispatchers.io) {
            AppStorageManager.clearAllAppCaches(appContext.cacheDir)
        }
    }

    val settingsVm = SettingsViewModel(
        repository = settingsRepo,
        appVersionLabel = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        coreBackendName = coreEngine.engineBackendName,
        storageGateway = storageGateway
    )

    val mediaRepo = DefaultMediaPipelineRepository(
        coreEngine = coreEngine,
        dispatchers = dispatchers,
        appContext = appContext,
        outputTreeUriProvider = { settingsVm.uiState.value.outputFolderUri },
        videoCoverEmbedModeProvider = { settingsVm.uiState.value.videoCoverEmbedMode }
    )

    val queueVm: ExportQueueViewModel = ExportQueueViewModel(
        coreEngine = coreEngine,
        mediaRepository = mediaRepo,
        onJobCompleted = { job ->
            _recentProjects.value = recentStore.record(buildRecentProjectFromJob(job))
        },
        onQueueChanged = { jobs -> queueStore.save(jobs) }
    ).also { vm ->
        val restored = queueStore.restore()
        if (restored.isNotEmpty()) {
            vm.onEvent(ExportQueueUiEvent.RestoreJobs(restored))
        }
    }

    val splitterVm = VideoSplitterViewModel(
        coreEngine = coreEngine,
        mediaRepository = mediaRepo,
        dispatchers = dispatchers,
        onJobsQueued = { jobs -> queueVm.onEvent(ExportQueueUiEvent.EnqueueJobs(jobs)) }
    )

    val audioVm = AudioStudioViewModel(
        mediaRepository = mediaRepo,
        coreEngine = coreEngine,
        dispatchers = dispatchers,
        onJobQueued = { job -> queueVm.onEvent(ExportQueueUiEvent.EnqueueJobs(listOf(job))) }
    )

    val mergeVm = MergeViewModel(
        mediaRepository = mediaRepo,
        dispatchers = dispatchers,
        onJobQueued = { job -> queueVm.onEvent(ExportQueueUiEvent.EnqueueJobs(listOf(job))) }
    )

    val compressVm = CompressViewModel(
        mediaRepository = mediaRepo,
        dispatchers = dispatchers,
        onJobQueued = { job -> queueVm.onEvent(ExportQueueUiEvent.EnqueueJobs(listOf(job))) }
    )

    val presetsVm = PresetsViewModel(repository = presetsRepo)

    fun deleteRecentProject(projectId: String) {
        _recentProjects.value = recentStore.deleteById(projectId)
    }

    fun clearRecentProjects() {
        recentStore.clear()
        _recentProjects.value = emptyList()
    }

    class Factory(private val appContext: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(NexoAppHostViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return NexoAppHostViewModel(appContext.applicationContext) as T
        }
    }
}
