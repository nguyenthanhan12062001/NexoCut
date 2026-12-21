package com.nexo.tool.app

import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.nexo.tool.core.common.DefaultDispatcherProvider
import com.nexo.tool.core.mediaandroid.DefaultMediaPipelineRepository
import com.nexo.tool.core.model.PresetCategory
import com.nexo.tool.core.model.RecentProject
import com.nexo.tool.core.nativeengine.JniNativeBridge
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.theme.NexoToolTheme
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiEvent
import com.nexo.tool.feature.audiostudio.impl.AudioStudioScreen
import com.nexo.tool.feature.audiostudio.impl.AudioStudioViewModel
import com.nexo.tool.feature.compress.impl.CompressScreen
import com.nexo.tool.feature.compress.impl.CompressViewModel
import com.nexo.tool.feature.exportqueue.api.ExportQueueUiEvent
import com.nexo.tool.feature.exportqueue.impl.ExportQueueScreen
import com.nexo.tool.feature.exportqueue.impl.ExportQueueViewModel
import com.nexo.tool.feature.merge.impl.MergeScreen
import com.nexo.tool.feature.merge.impl.MergeViewModel
import com.nexo.tool.feature.presets.impl.AndroidPresetsRepository
import com.nexo.tool.feature.presets.impl.PresetsScreen
import com.nexo.tool.feature.presets.impl.PresetsViewModel
import com.nexo.tool.feature.settings.api.SettingsUiEvent
import com.nexo.tool.feature.settings.api.ThemeMode
import com.nexo.tool.feature.settings.impl.AndroidSettingsRepository
import com.nexo.tool.feature.settings.impl.LanguagePickerScreen
import com.nexo.tool.feature.settings.impl.SettingsScreen
import com.nexo.tool.feature.settings.impl.SettingsViewModel
import com.nexo.tool.feature.studio.api.NexoDestination
import com.nexo.tool.feature.studio.api.StudioUiEvent
import com.nexo.tool.feature.studio.api.StudioUiState
import com.nexo.tool.feature.studio.impl.StudioScreen
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiEvent
import com.nexo.tool.feature.videosplitter.impl.VideoSplitterScreen
import com.nexo.tool.feature.videosplitter.impl.VideoSplitterViewModel
import java.util.Locale

@Composable
fun NexoToolApp() {
    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current
    val systemDark = isSystemInDarkTheme()

    val dispatchers = remember { DefaultDispatcherProvider() }
    val coreEngine = remember { JniNativeBridge() }
    val settingsRepo = remember(baseContext) { AndroidSettingsRepository(baseContext) }
    val presetsRepo = remember(baseContext) { AndroidPresetsRepository(baseContext) }
    val recentStore = remember(baseContext) { RecentProjectsStore(baseContext) }
    val settingsVm = remember(settingsRepo) {
        SettingsViewModel(
            repository = settingsRepo,
            appVersionLabel = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            coreBackendName = coreEngine.engineBackendName
        )
    }
    val mediaRepo = remember(baseContext, settingsVm) {
        DefaultMediaPipelineRepository(
            coreEngine = coreEngine,
            dispatchers = dispatchers,
            appContext = baseContext.applicationContext,
            outputTreeUriProvider = { settingsVm.uiState.value.outputFolderUri },
            videoCoverEmbedModeProvider = { settingsVm.uiState.value.videoCoverEmbedMode }
        )
    }
    val settingsState by settingsVm.uiState.collectAsStateWithLifecycle()

    val systemLanguageCode = remember(baseConfig) {
        baseConfig.locales[0]?.language ?: Locale.getDefault().language
    }
    val effectiveTag = remember(settingsState.selectedLanguage, systemLanguageCode) {
        settingsState.selectedLanguage.resolveEffectiveLanguageTag(systemLanguageCode)
    }
    val localizedConfig = remember(baseConfig, effectiveTag) {
        Configuration(baseConfig).apply { setLocale(Locale.forLanguageTag(effectiveTag)) }
    }
    val localizedContext = remember(baseContext, localizedConfig) {
        baseContext.withLocalizedResources(localizedConfig)
    }
    val darkTheme = when (settingsState.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    SyncSystemBarsAppearance(darkTheme = darkTheme)
    NexoToolTheme(darkTheme = darkTheme) {
        CompositionLocalProvider(
            LocalConfiguration provides localizedConfig,
            LocalContext provides localizedContext
        ) {
            NexoToolContent(
                settingsVm = settingsVm,
                presetsRepo = presetsRepo,
                recentStore = recentStore,
                coreEngine = coreEngine,
                mediaRepo = mediaRepo,
                dispatchers = dispatchers,
                systemLanguageCode = systemLanguageCode
            )
        }
    }
}

@Composable
private fun NexoToolContent(
    settingsVm: SettingsViewModel,
    presetsRepo: AndroidPresetsRepository,
    recentStore: RecentProjectsStore,
    coreEngine: JniNativeBridge,
    mediaRepo: DefaultMediaPipelineRepository,
    dispatchers: DefaultDispatcherProvider,
    systemLanguageCode: String
) {
    val resources = LocalContext.current.resources
    val settingsState by settingsVm.uiState.collectAsStateWithLifecycle()
    var recentProjects by remember(recentStore) { mutableStateOf(recentStore.readAll()) }

    val queueVm = remember(recentStore) {
        ExportQueueViewModel(
            coreEngine = coreEngine,
            mediaRepository = mediaRepo,
            onJobCompleted = { job ->
                recentProjects = recentStore.record(buildRecentProjectFromJob(job))
            }
        )
    }
    val splitterVm = remember {
        VideoSplitterViewModel(
            coreEngine = coreEngine,
            mediaRepository = mediaRepo,
            dispatchers = dispatchers,
            onJobsQueued = { jobs -> queueVm.onEvent(ExportQueueUiEvent.EnqueueJobs(jobs)) }
        )
    }
    val audioVm = remember {
        AudioStudioViewModel(
            mediaRepository = mediaRepo,
            coreEngine = coreEngine,
            dispatchers = dispatchers,
            onJobQueued = { job -> queueVm.onEvent(ExportQueueUiEvent.EnqueueJobs(listOf(job))) }
        )
    }
    val mergeVm = remember {
        MergeViewModel(
            mediaRepository = mediaRepo,
            dispatchers = dispatchers,
            onJobQueued = { job -> queueVm.onEvent(ExportQueueUiEvent.EnqueueJobs(listOf(job))) }
        )
    }
    val compressVm = remember {
        CompressViewModel(
            mediaRepository = mediaRepo,
            dispatchers = dispatchers,
            onJobQueued = { job -> queueVm.onEvent(ExportQueueUiEvent.EnqueueJobs(listOf(job))) }
        )
    }
    val presetsVm = remember(presetsRepo) { PresetsViewModel(repository = presetsRepo) }

    val appContext = LocalContext.current
    var destination by remember { mutableStateOf<NexoDestination>(NexoDestination.Studio) }
    var searchQuery by remember { mutableStateOf("") }
    var showInfoDialog by remember { mutableStateOf(false) }
    var infoTitle by remember { mutableStateOf("") }
    var infoBody by remember { mutableStateOf("") }
    var recentActionTarget by remember { mutableStateOf<RecentProject?>(null) }
    var recentPreviewTarget by remember { mutableStateOf<RecentProject?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    NexoAppEffectCollectors(
        resources = resources,
        systemLanguageCode = systemLanguageCode,
        snackbarHostState = snackbarHostState,
        splitterVm = splitterVm,
        audioVm = audioVm,
        mergeVm = mergeVm,
        compressVm = compressVm,
        settingsVm = settingsVm,
        onNavigate = { destination = it }
    )
    ExportQueueBackgroundObserver(context = appContext, queueVm = queueVm)

    val showBottomBar = destination is NexoDestination.Studio ||
        destination is NexoDestination.ExportQueue ||
        destination is NexoDestination.Presets

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                NexoBottomNavigationBar(destination = destination, onSelect = { destination = it })
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (destination) {
                NexoDestination.Studio -> StudioScreen(
                    state = StudioUiState(searchQuery, recentProjects, settingsState.appVersionLabel),
                    onEvent = { event ->
                        when (event) {
                            is StudioUiEvent.SearchChanged -> searchQuery = event.query
                            StudioUiEvent.OpenVideoSplitter -> destination = NexoDestination.VideoSplitter
                            StudioUiEvent.OpenAudioExtractor -> destination = NexoDestination.AudioStudio
                            StudioUiEvent.OpenAudioEditor -> destination = NexoDestination.AudioStudio
                            StudioUiEvent.OpenMerge -> destination = NexoDestination.Merge
                            StudioUiEvent.OpenCompress -> destination = NexoDestination.Compress
                            is StudioUiEvent.OpenRecentProject -> {
                                if (!event.project.outputPath.isNullOrBlank()) {
                                    recentActionTarget = event.project
                                } else {
                                    val srcUri = event.project.sourceUriString
                                    if (event.project.isAudio) {
                                        if (!srcUri.isNullOrBlank()) audioVm.onEvent(AudioStudioUiEvent.PickSourceMedia(srcUri))
                                        destination = NexoDestination.AudioStudio
                                    } else {
                                        if (!srcUri.isNullOrBlank()) splitterVm.onEvent(VideoSplitterUiEvent.PickSourceVideo(srcUri))
                                        destination = NexoDestination.VideoSplitter
                                    }
                                }
                            }
                            StudioUiEvent.ClearRecentProjects -> {
                                recentStore.clear()
                                recentProjects = emptyList()
                            }
                        }
                    },
                    onOpenSettings = { destination = NexoDestination.Settings }
                )
                NexoDestination.Settings -> SettingsScreen(
                    state = settingsState,
                    systemLanguageCode = systemLanguageCode,
                    onEvent = settingsVm::onEvent,
                    onOpenLanguagePicker = { destination = NexoDestination.LanguagePicker },
                    onBack = { destination = NexoDestination.Studio }
                )
                NexoDestination.LanguagePicker -> LanguagePickerScreen(
                    selectedLanguage = settingsState.selectedLanguage,
                    systemLanguageCode = systemLanguageCode,
                    onSelectLanguage = { lang -> settingsVm.onEvent(SettingsUiEvent.SelectLanguage(lang)) },
                    onBack = { destination = NexoDestination.Settings }
                )
                NexoDestination.VideoSplitter -> {
                    val s by splitterVm.uiState.collectAsStateWithLifecycle()
                    VideoSplitterScreen(
                        state = s,
                        onEvent = splitterVm::onEvent,
                        onBack = { destination = NexoDestination.Studio },
                        onShowHelp = {
                            infoTitle = resources.getString(R.string.help_splitter_title)
                            infoBody = resources.getString(R.string.help_splitter_body)
                            showInfoDialog = true
                        },
                        videoCoverEmbedMode = settingsState.videoCoverEmbedMode,
                        onSelectVideoCoverEmbedMode = { mode ->
                            settingsVm.onEvent(SettingsUiEvent.SelectVideoCoverEmbedMode(mode))
                        }
                    )
                }
                NexoDestination.AudioStudio -> {
                    val s by audioVm.uiState.collectAsStateWithLifecycle()
                    AudioStudioScreen(
                        state = s,
                        onEvent = audioVm::onEvent,
                        onBack = { destination = NexoDestination.Studio },
                        onShowHelp = {
                            infoTitle = resources.getString(R.string.help_audio_title)
                            infoBody = resources.getString(R.string.help_audio_body)
                            showInfoDialog = true
                        },
                        computeFadeGain = audioVm::computeLiveFadeGain
                    )
                }
                NexoDestination.Merge -> {
                    val s by mergeVm.uiState.collectAsStateWithLifecycle()
                    MergeScreen(
                        state = s,
                        onEvent = mergeVm::onEvent,
                        onBack = { destination = NexoDestination.Studio },
                        onShowHelp = {
                            infoTitle = resources.getString(R.string.help_merge_title)
                            infoBody = resources.getString(R.string.help_merge_body)
                            showInfoDialog = true
                        }
                    )
                }
                NexoDestination.Compress -> {
                    val s by compressVm.uiState.collectAsStateWithLifecycle()
                    CompressScreen(
                        state = s,
                        onEvent = compressVm::onEvent,
                        onBack = { destination = NexoDestination.Studio },
                        onShowHelp = {
                            infoTitle = resources.getString(R.string.help_compress_title)
                            infoBody = resources.getString(R.string.help_compress_body)
                            showInfoDialog = true
                        }
                    )
                }
                NexoDestination.ExportQueue -> {
                    val s by queueVm.uiState.collectAsStateWithLifecycle()
                    ExportQueueScreen(
                        state = s,
                        onEvent = queueVm::onEvent,
                        onOpenVideoSplitter = { destination = NexoDestination.VideoSplitter },
                        onOpenAudioStudio = { destination = NexoDestination.AudioStudio },
                        onShareOutput = { path, name -> shareExportedMedia(appContext, path, name) }
                    )
                }
                NexoDestination.Presets -> {
                    val s by presetsVm.uiState.collectAsStateWithLifecycle()
                    PresetsScreen(
                        state = s,
                        onEvent = presetsVm::onEvent,
                        onApplyPreset = { preset ->
                            val segDurationMs = preset.segmentDurationMs
                            val overlapMs = preset.overlapMs
                            val audioFormat = preset.audioFormat
                            if (preset.category == PresetCategory.VIDEO && segDurationMs != null && overlapMs != null) {
                                splitterVm.onEvent(VideoSplitterUiEvent.ApplyPreset(segDurationMs, overlapMs))
                                destination = NexoDestination.VideoSplitter
                            } else if (audioFormat != null) {
                                audioVm.onEvent(AudioStudioUiEvent.SelectFormat(audioFormat))
                                destination = NexoDestination.AudioStudio
                            }
                        }
                    )
                }
            }
        }
    }

    RecentProjectModals(
        actionProject = recentActionTarget,
        previewProject = recentPreviewTarget,
        onDismissAction = { recentActionTarget = null },
        onDismissPreview = { recentPreviewTarget = null },
        onPlayOutput = { proj ->
            recentActionTarget = null
            recentPreviewTarget = proj
        },
        onShareOutput = { path, name -> shareExportedMedia(appContext, path, name) },
        onOpenInEditor = { proj ->
            recentActionTarget = null
            val targetUri = proj.sourceUriString ?: proj.outputPath
            if (proj.isAudio) {
                if (!targetUri.isNullOrBlank()) audioVm.onEvent(AudioStudioUiEvent.PickSourceMedia(targetUri))
                destination = NexoDestination.AudioStudio
            } else {
                if (!targetUri.isNullOrBlank()) splitterVm.onEvent(VideoSplitterUiEvent.PickSourceVideo(targetUri))
                destination = NexoDestination.VideoSplitter
            }
        }
    )

    if (showInfoDialog) {
        NexoHelpInfoDialog(
            title = infoTitle,
            body = infoBody,
            onDismiss = { showInfoDialog = false }
        )
    }
}
