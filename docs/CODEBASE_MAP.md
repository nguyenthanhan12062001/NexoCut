# NexoCut — Codebase Map

## Tech Stack & Build
- **App Name:** `NexoCut` (`app/src/main/res/values/strings.xml`, `settings.gradle.kts`, `metadata.json`)
- **Application ID:** `com.nexo.tool` (`namespace = "com.example"` retained in `:app` for `BuildConfig`, adaptive launcher icon, and template manifest compatibility)
- **Toolchain:** Gradle `9.3.1`, AGP `9.1.1` (built-in Kotlin for `android.application` / `android.library`), Kotlin `2.4.21` (`kotlin.jvm` for pure-Kotlin modules), Java `11` (`compileOptions`), `compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`, Configuration Cache enabled (`org.gradle.configuration-cache=true`), `android.nonTransitiveRClass=true`.
- **UI:** Jetpack Compose + Material 3 Studio theme supporting **System / Light / Dark** modes (`NexoLightColorScheme` + `NexoDarkColorScheme`), bundled static fonts (`Plus Jakarta Sans`, `JetBrains Mono` in `core/ui/src/main/res/font/`), bilingual resources (`values/strings.xml` Vietnamese + `values-en/strings.xml` English), and reusable Studio Bento empty-state cards (`NexoEmptyStateCard`).
- **Native Core:** C++17 static library (`nexotool_core`) + JNI shared library (`nexotool_engine`) defined in `app/src/main/cpp/CMakeLists.txt` and wired via `externalNativeBuild.cmake` in `app/build.gradle.kts` (`version = "3.22.1"`, `-std=c++17`). All 6 `NexoCoreEngine` methods are exported in `nexotool_jni.cpp`.
- **Verification Policy:** No APK build in this environment; verified via `./gradlew :core:native-engine:test :app:testDebugUnitTest :app:verifyAppVersion :app:verifyWorkflowLifecycle -Pnexotool.requireGitHistory=false`.

## Module & Folder Map (22 Gradle Modules)
True **Gradle Multi-Module** architecture enforcing **Feature-first + API/Impl** boundaries at compile time:
- `:app` — Composition root (`MainActivity.kt`, `NexoToolApp.kt`, `NexoAppEffectCollectors.kt`, `NexoAppShellHelpers.kt`, `RecentProjectsStore.kt`), `app_name`, adaptive launcher icon, `signingConfigs`, version reader, and lifecycle Gradle tasks.
- **Core Modules**
  - `:core:model` *(pure Kotlin JVM)* — `DomainModels.kt`: immutable domain models including `MergeMediaKind`, `MergeMediaItem`, `MergePlan`, `CompressPreset`, `VideoCompressPlan` (zero `android.*` imports).
  - `:core:common` *(pure Kotlin JVM)* — `CommonUtils.kt`: `DispatcherProvider`, `TimeFormatter` (zero `android.*` imports).
  - `:core:native-engine` *(pure Kotlin JVM)* — `NexoCoreEngine` contract + `JniNativeBridge` (loads `libnexotool_engine.so`, falls back cleanly to 1:1 `ReferenceCoreEngine` on JVM/Robolectric) + `src/test/.../NexoCoreEngineTest.kt`.
  - `:core:media-android` *(Android Library)* — `MediaPipelineRepository.kt`, `RealMediaInspector.kt` (`ContentResolver`, `MediaMetadataRetriever`, `MediaExtractor`+`MediaCodec` PCM waveform peaks), `RealMediaExporter.kt` (lossless `MediaExtractor`/`MediaMuxer` video & `.m4a` audio export, MP3 byte-trim + ID3v2.3 prepend), `Id3CoverEmbedder.kt` (loads cover bytes only; delegates ID3v2.3 `APIC` serialization to `NexoCoreEngine`/C++17 `container_metadata.cpp`), `RealMediaMerger.kt` (lossless video/audio `MediaMuxer` concatenation & MP3 frame merge), `EglVideoSurfaceBlitter.kt` + `RealVideoCompressor.kt` (hardware H.264/AVC `MediaCodec` video transcoder with lossless audio passthrough). Writes to user-selected SAF `OpenDocumentTree` folder via `DocumentsContract` or app-specific `getExternalFilesDir`/`filesDir/NexoCut`.
  - `:core:ui` *(Android Library, `com.nexo.tool.core.ui.R`)* — Studio Light/Dark theme (`NexoColors.kt`, `NexoTheme.kt`), `CoverThumbnail.kt`, `NexoEmptyStateCard.kt`, bilingual UI strings (`values/strings.xml`, `values-en/strings.xml`), fonts, and brand drawables.
- **Feature Modules** (`:api` = pure Kotlin JVM, `:impl` = Android Library; no `:feature:<A>:impl` → `:feature:<B>:impl` imports)
  - `:feature:studio:api` & `:feature:studio:impl` — Bento Studio hub & `NexoDestination` routes (Split Video, MP4 to MP3, Trim & Edit MP3, Merge, Compress, real `RecentProjectsStore` history with empty state & clear history, bilingual search) (`StudioScreen.kt`, `components/StudioCards.kt`).
  - `:feature:videosplitter:api` & `:feature:videosplitter:impl` — Zero-permission video picker (`PickVisualMedia(VideoOnly)`), real `VideoView` preview with seek/playhead polling, Type-B overlap timeline, `CustomCutDialog.kt` cut-point editor, real per-segment frame thumbnails, polished empty state, and real export queuing (`VideoSplitterScreen.kt`, `VideoSplitterViewModel.kt`, `components/{VideoPreviewAndTimeline,SplitControlsSection,SegmentCard,CustomCutDialog}.kt`).
  - `:feature:audiostudio:api` & `:feature:audiostudio:impl` — Zero-permission media picker (`OpenDocument("audio/*", "video/mp4")`), real `MediaPlayer` playback with live Fade In/Out volume preview (`components/AudioPlaybackController.kt`, depends on `:core:native-engine`), real decoded waveform peaks (empty when unavailable), trim sliders, honest lossless format indicator, ID3v2 + cover editor, and polished empty state (`AudioStudioScreen.kt`, `AudioStudioViewModel.kt`, `components/{AudioWaveformCanvas,AudioControlsComponents,AudioInfoAndId3Cards,AudioPlaybackController}.kt`).
  - `:feature:merge:api` & `:feature:merge:impl` — Zero-permission multi-file picker (`PickMultipleVisualMedia(VideoOnly)` / `OpenMultipleDocuments("audio/*")`), Video/Audio mode toggle, reorder up/down & delete, output file name, lossless compatibility notice, polished empty states, and merge job queuing (`MergeContracts.kt`, `MergeViewModel.kt`, `MergeScreen.kt`, `components/MergeComponents.kt`).
  - `:feature:compress:api` & `:feature:compress:impl` — Zero-permission video picker (`PickVisualMedia(VideoOnly)`), `1080p 4Mbps` / `720p 2.5Mbps` / `480p 1.2Mbps` / `Custom` bitrate slider (0.5–8 Mbps), keep-audio toggle, live estimated size & savings %, polished empty state, and compression job queuing (`CompressContracts.kt`, `CompressViewModel.kt`, `CompressScreen.kt`, `components/CompressComponents.kt`).
  - `:feature:exportqueue:api` & `:feature:exportqueue:impl` — Real FIFO sequential auto-advance export queue (starts empty, no sample jobs), real `CancelJob` & `RetryJob`, honest `FAILED` error reporting, polished empty state with Video/Audio CTAs, and in-app `OutputPreviewDialog` (`VideoView` for video splits, compressed MP4s, and merged MP4s; `MediaPlayer` for audio) (`ExportQueueScreen.kt`, `ExportQueueViewModel.kt`, `components/OutputPreviewDialog.kt`).
  - `:feature:presets:api` & `:feature:presets:impl` — Persistent Video/Audio presets (`AndroidPresetsRepository` via `SharedPreferences` + JSON, starts empty), Audio format chips (`MP3 320kbps` / `192kbps` / `AAC`), and polished per-tab empty states (`PresetsContracts.kt`, `AndroidPresetsRepository.kt`, `PresetsScreen.kt`, `PresetsViewModel.kt`).
  - `:feature:settings:api` & `:feature:settings:impl` — Appearance (`SYSTEM`/`LIGHT`/`DARK`), Language Picker (`SYSTEM`/`VI`/`EN`), **Output Folder picker** (zero-permission SAF `OpenDocumentTree` + persistable URI permission + reset to default), About card featuring **Nguyen Thanh An** + app description + live **C++17 Core status dot** (green when `coreBackendName == "cpp17-jni"`, gray otherwise), persisted via `SharedPreferences` (`SettingsContracts.kt`, `AndroidSettingsRepository.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt`, `LanguagePickerScreen.kt`, `components/{SettingsSharedComponents,SettingsOutputFolderCard,SettingsAboutCard}.kt`).
- **Native C++17 Source**
  - `app/src/main/cpp/` — `timeline_planner.{hpp,cpp}`, `batch_queue_planner.{hpp,cpp}`, `audio_dsp.{hpp,cpp}`, `container_metadata.{hpp,cpp}`, `nexotool_jni.cpp`, `CMakeLists.txt`.

### File Size Discipline
- All Kotlin source files across `:app`, `:core`, and `:feature` are strictly `< 400` lines (verified via `wc -l`).
- `app/proguard-rules.pro` explicitly retains `JniNativeBridge` native methods (`-keepclasseswithmembernames`) for release builds.

### Versioning & GitHub Workflow Lifecycle
- `version.json` — Single source of truth for app `stable` (`vMAJOR.MINOR.PATCH`) and `beta` (`vMAJOR.MINOR.PATCH-beta.N`) channels, `maxIssuedVersionCode`, and immutable history. Read by `app/build.gradle.kts`.
- `.github/workflow-version.json`, `scripts/versioning/{version_manager,workflow_manager}.py`, `.github/actions/`, `.github/workflows/`, `docs/WORKFLOW_LIFECYCLE.md`.

## Entry Points & Core Flows
1. `MainActivity.onCreate()` → `enableEdgeToEdge()` → `NexoToolApp()`.
2. `NexoToolApp()` initializes `AndroidSettingsRepository`, `AndroidPresetsRepository`, `RecentProjectsStore`, `DefaultMediaPipelineRepository`, resolves Light/Dark mode (`SYSTEM` follows device), syncs system bar icon contrast via `WindowCompat.getInsetsController`, wraps content in localized `Configuration` + `ContextWrapper` (`values` VI / `values-en` EN), and attaches `NexoAppEffectCollectors`.
3. `StudioScreen` → routes to `VideoSplitterScreen`, `AudioStudioScreen`, `MergeScreen`, `CompressScreen`, `SettingsScreen` (→ `LanguagePickerScreen`), or bottom nav tabs (`ExportQueueScreen`, `PresetsScreen`), and lists real completed exports from `RecentProjectsStore`.
4. `VideoSplitterViewModel` inspects a real picked video, extracts per-segment frame thumbnails, supports uniform & custom cut points (`CustomCutDialog`), computes **Type-B overlap** segments off the Main thread via `NexoCoreEngine`, and queues real export jobs.
5. `AudioStudioViewModel` inspects a real picked audio/video file, extracts embedded cover art & real PCM waveform peaks, plays back with live `NexoCoreEngine.computeFadeGain` volume preview, edits trim/fade/ID3v2 (`TIT2`/`TPE1`/`TALB`/`APIC` cover art), and queues lossless `.m4a` or trimmed MP3 exports.
6. `MergeViewModel` inspects multiple real video or audio files, supports reordering & deletion, and queues `RealMediaMerger` jobs (lossless `MediaMuxer` concat or MP3 frame merge).
7. `CompressViewModel` inspects a real video, estimates target size & savings across `1080p`/`720p`/`480p`/`Custom` presets, and queues `RealVideoCompressor` hardware H.264/AVC transcoding jobs with lossless audio passthrough.
8. `ExportQueueViewModel` executes queued jobs sequentially (FIFO auto-advance), supports `CancelJob` & `RetryJob`, records completed jobs into `RecentProjectsStore`, and previews outputs via `OutputPreviewDialog`.

## Key Contracts & Interfaces
- `NexoCoreEngine`: `planUniformSplitTypeB`, `planCustomSplitTypeB`, `buildSegmentArtifactNames`, `canTransitionJobState`, `computeFadeGain`, `buildId3v23Tag`.
- `MediaPipelineRepository`: `inspectMedia`, `extractEmbeddedCover`, `extractVideoFrame`, `loadWaveformPeaks`, `buildVideoBatchJobs`, `buildAudioExportJob`, `buildMergeJob`, `buildCompressJob`, `processJobProgress`.
- `PresetsRepository`: `readPresets`, `savePresets`.
- `SettingsRepository`: `readThemeMode`, `saveThemeMode`, `readLanguage`, `saveLanguage`, `readOutputFolderUri`, `readOutputFolderLabel`, `saveOutputFolder`; `APP_AUTHOR_NAME = "Nguyen Thanh An"`.
- Resource ownership: `:core:ui` owns `com.nexo.tool.core.ui.R`; `:app` owns `com.example.R` and `com.example.BuildConfig`.

## Current State & Verification Notes
- **Current App Version (`version.json`):** `stable` `1.2.0` (`versionCode = 3`, tag `v1.2.0`, draft) / `beta` `1.2.0-beta.1` (`versionCode = 3`, tag `v1.2.0-beta.1`, draft).
- **Zero sample/mock items & zero "coming soon" stubs:** Studio Recents, Presets, Video Splitter, Audio Studio, Export Queue, Merge, and Compress all start cleanly empty with `NexoEmptyStateCard` and run real on-device pipelines.
- **Verified checks:** `./gradlew :core:native-engine:test :app:testDebugUnitTest :app:verifyAppVersion :app:verifyWorkflowLifecycle -Pnexotool.requireGitHistory=false` → **BUILD SUCCESSFUL** (15/15 tests passed: `NexoCoreEngineTest` 8/8, `ExampleRobolectricTest` 1/1, `ExampleUnitTest` 1/1, `NexoToolRobolectricTest` 5/5; `version.json` & workflow lifecycle `[OK]`).
- **Known honest trade-offs:**
  - `Fade In/Out` curves are previewed live during `MediaPlayer` playback; exported files preserve original lossless audio bytes (no FFmpeg/LAME re-encoder).
  - MP3 exports preserve original MP3 stream bytes with real ID3v2.3 (`TIT2`/`TPE1`/`TALB`/`APIC` cover art); non-MP3 audio exports extract lossless `.m4a` via `MediaMuxer`.
  - Lossless video/audio merging via `MediaMuxer` requires matching codec/resolution/sample rate across clips (mismatches report clear `FAILED` errors).
  - `MediaExtractor`/`MediaMuxer`/`MediaCodec`/`EGL14` media I/O pipelines currently live in Kotlin (`:core:media-android`), while all 6 `NexoCoreEngine` core rules (`timeline_planner`, `batch_queue_planner`, `audio_dsp`, `container_metadata` incl. `APIC`) are implemented in C++17 + JNI with a 1:1 JVM fallback (`ReferenceCoreEngine`) for headless unit tests.
- `(unconfirmed)` C++17 native binary compilation (`libnexotool_engine.so`) cannot run here (no Android NDK / `cmake` / `g++` installed), so `externalNativeBuild` + `nexotool_jni.cpp` must be compiled in Android Studio or CI with NDK.
- `(unconfirmed)` Hardware on-device `MediaExtractor`/`MediaMuxer`/`MediaCodec` + EGL14 video compression/merge/export and playback are not physically exercised in this headless container.
- `(unconfirmed)` External GitHub Action references use official major tags (`@v4`/`@v2`) — pin exact 40-char commit SHAs before running `--strict-sha`.
- `(unconfirmed)` Workspace root is not initialized as a `.git` repo in this sandbox.
