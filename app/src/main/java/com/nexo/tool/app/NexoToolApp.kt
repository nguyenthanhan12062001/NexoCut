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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nexo.tool.core.model.PresetCategory
import com.nexo.tool.core.model.RecentProject
import com.nexo.tool.core.ui.R
import com.nexo.tool.core.ui.theme.NexoToolTheme
import com.nexo.tool.feature.audiostudio.api.AudioStudioUiEvent
import com.nexo.tool.feature.audiostudio.impl.AudioStudioScreen
import com.nexo.tool.feature.compress.impl.CompressScreen
import com.nexo.tool.feature.exportqueue.impl.ExportQueueScreen
import com.nexo.tool.feature.merge.impl.MergeScreen
import com.nexo.tool.feature.presets.impl.PresetsScreen
import com.nexo.tool.feature.settings.api.SettingsUiEvent
import com.nexo.tool.feature.settings.api.ThemeMode
import com.nexo.tool.feature.settings.impl.LanguagePickerScreen
import com.nexo.tool.feature.settings.impl.SettingsScreen
import com.nexo.tool.feature.studio.api.NexoDestination
import com.nexo.tool.feature.studio.api.StudioUiEvent
import com.nexo.tool.feature.studio.api.StudioUiState
import com.nexo.tool.feature.studio.impl.StudioScreen
import com.nexo.tool.feature.videosplitter.api.VideoSplitterUiEvent
import com.nexo.tool.feature.videosplitter.impl.VideoSplitterScreen
import java.util.Locale

@Composable
fun NexoToolApp(
    incomingVideoUri: String? = null,
    onIncomingVideoHandled: () -> Unit = {}
) {
    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current
    val systemDark = isSystemInDarkTheme()

    val hostVm: NexoAppHostViewModel = viewModel(
        factory = NexoAppHostViewModel.Factory(baseContext.applicationContext)
    )
    val settingsState by hostVm.settingsVm.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(hostVm) {
        hostVm.mediaRepo.cleanupCaches()
    }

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
                hostVm = hostVm,
                systemLanguageCode = systemLanguageCode,
                incomingVideoUri = incomingVideoUri,
                onIncomingVideoHandled = onIncomingVideoHandled
            )
        }
    }
}

@Composable
private fun NexoToolContent(
    hostVm: NexoAppHostViewModel,
    systemLanguageCode: String,
    incomingVideoUri: String?,
    onIncomingVideoHandled: () -> Unit
) {
    val appContext = LocalContext.current
    val resources = appContext.resources
    val settingsState by hostVm.settingsVm.uiState.collectAsStateWithLifecycle()
    val recentProjects by hostVm.recentProjects.collectAsStateWithLifecycle()

    var destination by remember { mutableStateOf<NexoDestination>(NexoDestination.Studio) }
    var searchQuery by remember { mutableStateOf("") }
    var showInfoDialog by remember { mutableStateOf(false) }
    var infoTitle by remember { mutableStateOf("") }
    var infoBody by remember { mutableStateOf("") }
    var recentActionTarget by remember { mutableStateOf<RecentProject?>(null) }
    var recentPreviewTarget by remember { mutableStateOf<RecentProject?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(incomingVideoUri) {
        if (!incomingVideoUri.isNullOrBlank()) {
            hostVm.splitterVm.onEvent(VideoSplitterUiEvent.PickSourceVideo(incomingVideoUri))
            destination = NexoDestination.VideoSplitter
            onIncomingVideoHandled()
        }
    }

    NexoAppEffectCollectors(
        resources = resources,
        systemLanguageCode = systemLanguageCode,
        snackbarHostState = snackbarHostState,
        splitterVm = hostVm.splitterVm,
        audioVm = hostVm.audioVm,
        mergeVm = hostVm.mergeVm,
        compressVm = hostVm.compressVm,
        settingsVm = hostVm.settingsVm,
        onNavigate = { destination = it }
    )
    ExportQueueBackgroundObserver(context = appContext, queueVm = hostVm.queueVm)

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
                                        if (!srcUri.isNullOrBlank()) hostVm.audioVm.onEvent(AudioStudioUiEvent.PickSourceMedia(srcUri))
                                        destination = NexoDestination.AudioStudio
                                    } else {
                                        if (!srcUri.isNullOrBlank()) hostVm.splitterVm.onEvent(VideoSplitterUiEvent.PickSourceVideo(srcUri))
                                        destination = NexoDestination.VideoSplitter
                                    }
                                }
                            }
                            is StudioUiEvent.DeleteRecentProject -> hostVm.deleteRecentProject(event.projectId)
                            StudioUiEvent.ClearRecentProjects -> hostVm.clearRecentProjects()
                        }
                    },
                    onOpenSettings = { destination = NexoDestination.Settings }
                )
                NexoDestination.Settings -> SettingsScreen(
                    state = settingsState,
                    systemLanguageCode = systemLanguageCode,
                    onEvent = hostVm.settingsVm::onEvent,
                    onOpenLanguagePicker = { destination = NexoDestination.LanguagePicker },
                    onBack = { destination = NexoDestination.Studio }
                )
                NexoDestination.LanguagePicker -> LanguagePickerScreen(
                    selectedLanguage = settingsState.selectedLanguage,
                    systemLanguageCode = systemLanguageCode,
                    onSelectLanguage = { lang -> hostVm.settingsVm.onEvent(SettingsUiEvent.SelectLanguage(lang)) },
                    onBack = { destination = NexoDestination.Settings }
                )
                NexoDestination.VideoSplitter -> {
                    val s by hostVm.splitterVm.uiState.collectAsStateWithLifecycle()
                    VideoSplitterScreen(
                        state = s,
                        onEvent = hostVm.splitterVm::onEvent,
                        onBack = { destination = NexoDestination.Studio },
                        onShowHelp = {
                            infoTitle = resources.getString(R.string.help_splitter_title)
                            infoBody = resources.getString(R.string.help_splitter_body)
                            showInfoDialog = true
                        },
                        videoCoverEmbedMode = settingsState.videoCoverEmbedMode,
                        onSelectVideoCoverEmbedMode = { mode ->
                            hostVm.settingsVm.onEvent(SettingsUiEvent.SelectVideoCoverEmbedMode(mode))
                        }
                    )
                }
                NexoDestination.AudioStudio -> {
                    val s by hostVm.audioVm.uiState.collectAsStateWithLifecycle()
                    AudioStudioScreen(
                        state = s,
                        onEvent = hostVm.audioVm::onEvent,
                        onBack = { destination = NexoDestination.Studio },
                        onShowHelp = {
                            infoTitle = resources.getString(R.string.help_audio_title)
                            infoBody = resources.getString(R.string.help_audio_body)
                            showInfoDialog = true
                        },
                        computeFadeGain = hostVm.audioVm::computeLiveFadeGain
                    )
                }
                NexoDestination.Merge -> {
                    val s by hostVm.mergeVm.uiState.collectAsStateWithLifecycle()
                    MergeScreen(
                        state = s,
                        onEvent = hostVm.mergeVm::onEvent,
                        onBack = { destination = NexoDestination.Studio },
                        onShowHelp = {
                            infoTitle = resources.getString(R.string.help_merge_title)
                            infoBody = resources.getString(R.string.help_merge_body)
                            showInfoDialog = true
                        }
                    )
                }
                NexoDestination.Compress -> {
                    val s by hostVm.compressVm.uiState.collectAsStateWithLifecycle()
                    CompressScreen(
                        state = s,
                        onEvent = hostVm.compressVm::onEvent,
                        onBack = { destination = NexoDestination.Studio },
                        onShowHelp = {
                            infoTitle = resources.getString(R.string.help_compress_title)
                            infoBody = resources.getString(R.string.help_compress_body)
                            showInfoDialog = true
                        }
                    )
                }
                NexoDestination.ExportQueue -> {
                    val s by hostVm.queueVm.uiState.collectAsStateWithLifecycle()
                    ExportQueueScreen(
                        state = s,
                        onEvent = hostVm.queueVm::onEvent,
                        onOpenVideoSplitter = { destination = NexoDestination.VideoSplitter },
                        onOpenAudioStudio = { destination = NexoDestination.AudioStudio },
                        onShareOutput = { path, name -> shareExportedMedia(appContext, path, name) },
                        onShareAllOutputs = { paths -> shareMultipleExportedMedia(appContext, paths) }
                    )
                }
                NexoDestination.Presets -> {
                    val s by hostVm.presetsVm.uiState.collectAsStateWithLifecycle()
                    PresetsScreen(
                        state = s,
                        onEvent = hostVm.presetsVm::onEvent,
                        onApplyPreset = { preset ->
                            val segDurationMs = preset.segmentDurationMs
                            val overlapMs = preset.overlapMs
                            val audioFormat = preset.audioFormat
                            if (preset.category == PresetCategory.VIDEO && segDurationMs != null && overlapMs != null) {
                                hostVm.splitterVm.onEvent(VideoSplitterUiEvent.ApplyPreset(segDurationMs, overlapMs))
                                destination = NexoDestination.VideoSplitter
                            } else if (audioFormat != null) {
                                hostVm.audioVm.onEvent(AudioStudioUiEvent.SelectFormat(audioFormat))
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
                if (!targetUri.isNullOrBlank()) hostVm.audioVm.onEvent(AudioStudioUiEvent.PickSourceMedia(targetUri))
                destination = NexoDestination.AudioStudio
            } else {
                if (!targetUri.isNullOrBlank()) hostVm.splitterVm.onEvent(VideoSplitterUiEvent.PickSourceVideo(targetUri))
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
