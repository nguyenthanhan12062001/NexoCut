# NexoCut — Codebase Map

## Tech Stack & Build
- **App Name:** `NexoCut` (`app/src/main/res/values/strings.xml`, `settings.gradle.kts`, `metadata.json`)
- **Application ID:** `com.nexo.tool` (`namespace = "com.example"` retained in `:app` for `BuildConfig`, adaptive launcher icon, and template manifest compatibility)
- **Toolchain:** Gradle `9.3.1`, AGP `9.1.1` (built-in Kotlin for `android.application` / `android.library`), Kotlin `2.4.21` (`kotlin.jvm` for pure-Kotlin modules), Java `11` (`compileOptions`), `compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`, Configuration Cache enabled (`org.gradle.configuration-cache=true`), `android.nonTransitiveRClass=true`.
- **UI:** Jetpack Compose + Material 3 Studio theme supporting **System / Light / Dark** modes (`NexoLightColorScheme` + `NexoDarkColorScheme`), bundled static fonts (`Plus Jakarta Sans`, `JetBrains Mono` in `core/ui/src/main/res/font/`), and bilingual resources (`values/strings.xml` Vietnamese + `values-en/strings.xml` English).
- **Native Core:** C++17 static library (`nexotool_core`) + JNI shared library (`nexotool_engine`) defined in `app/src/main/cpp/CMakeLists.txt`.
- **Verification Policy:** No APK build in this environment; verified via `./gradlew :core:native-engine:test :app:testDebugUnitTest :app:verifyWorkflowLifecycle -Pnexotool.requireGitHistory=false` and isolated Python/Git lifecycle tests.

## Module & Folder Map (18 Gradle Modules)
True **Gradle Multi-Module** architecture enforcing **Feature-first + API/Impl** boundaries at compile time:
- `:app` — Composition root (`MainActivity.kt`, `NexoToolApp.kt`, `NexoAppShellHelpers.kt`), `app_name`, adaptive launcher icon, `signingConfigs`, version reader, and lifecycle Gradle tasks.
- **Core Modules**
  - `:core:model` *(pure Kotlin JVM)* — `DomainModels.kt`: immutable domain models (zero `android.*` imports).
  - `:core:common` *(pure Kotlin JVM)* — `CommonUtils.kt`: `DispatcherProvider`, `TimeFormatter` (zero `android.*` imports).
  - `:core:native-engine` *(pure Kotlin JVM)* — `NexoCoreEngine` contract + `JniNativeBridge` (loads `libnexotool_engine.so`, falls back cleanly to 1:1 `ReferenceCoreEngine` on JVM/Robolectric) + `src/test/.../NexoCoreEngineTest.kt`.
  - `:core:media-android` *(Android Library)* — `MediaPipelineRepository.kt`, `RealMediaInspector.kt` (`ContentResolver`, `MediaMetadataRetriever`, `MediaExtractor`+`MediaCodec` PCM waveform peaks), `RealMediaExporter.kt` (lossless `MediaExtractor`/`MediaMuxer` video & `.m4a` audio export, MP3 byte-trim + ID3v2.3 prepend via `NexoCoreEngine`; writes to user-selected SAF `OpenDocumentTree` folder via `DocumentsContract` or app-specific `getExternalFilesDir`/`filesDir/NexoCut`).
  - `:core:ui` *(Android Library, `com.nexo.tool.core.ui.R`)* — Studio Light/Dark theme (`NexoColors.kt`, `NexoTheme.kt`), `CoverThumbnail.kt`, bilingual UI strings (`values/strings.xml`, `values-en/strings.xml`), fonts, and sample/brand drawables.
- **Feature Modules** (`:api` = pure Kotlin JVM, `:impl` = Android Library; no `:feature:<A>:impl` → `:feature:<B>:impl` imports)
  - `:feature:studio:api` & `:feature:studio:impl` — Bento Studio hub & `NexoDestination` routes (`StudioScreen.kt`, `components/StudioCards.kt`).
  - `:feature:videosplitter:api` & `:feature:videosplitter:impl` — Zero-permission video picker (`PickVisualMedia(VideoOnly)`), real `VideoView` preview with seek/playhead polling, Type-B overlap timeline, real per-segment frame thumbnails, and real export queuing (`VideoSplitterScreen.kt`, `VideoSplitterViewModel.kt`, `components/{VideoPreviewAndTimeline,SplitControlsSection,SegmentCard}.kt`).
  - `:feature:audiostudio:api` & `:feature:audiostudio:impl` — Zero-permission media picker (`OpenDocument("audio/*", "video/mp4")`), real `MediaPlayer` playback with live Fade In/Out volume preview (`components/AudioPlaybackController.kt`, depends on `:core:native-engine`), real decoded waveform peaks + playhead cursor, trim sliders, format chips, and ID3v2 editor (`AudioStudioScreen.kt`, `AudioStudioViewModel.kt`, `components/{AudioWaveformCanvas,AudioControlsComponents,AudioPlaybackController}.kt`).
  - `:feature:exportqueue:api` & `:feature:exportqueue:impl` — Real sequential export queue (starts empty, no fake seed jobs), honest `FAILED` error reporting, and in-app `OutputPreviewDialog` (`VideoView` / `MediaPlayer` playback for both SAF `content://` URIs and local file paths) (`ExportQueueScreen.kt`, `ExportQueueViewModel.kt`, `components/OutputPreviewDialog.kt`).
  - `:feature:presets:api` & `:feature:presets:impl` — Video/Audio presets with Play-compliant internal icons (`PresetsScreen.kt`, `PresetsViewModel.kt`).
  - `:feature:settings:api` & `:feature:settings:impl` — Appearance (`SYSTEM`/`LIGHT`/`DARK`), Language Picker (`SYSTEM`/`VI`/`EN`), **Output Folder picker** (zero-permission SAF `OpenDocumentTree` + persistable URI permission + reset to default), About card featuring **Nguyen Thanh An** + app description, persisted via `SharedPreferences` (`SettingsContracts.kt`, `AndroidSettingsRepository.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt`, `LanguagePickerScreen.kt`, `components/{SettingsSharedComponents,SettingsOutputFolderCard,SettingsAboutCard}.kt`).
- **Native C++17 Source**
  - `app/src/main/cpp/` — `timeline_planner.{hpp,cpp}`, `batch_queue_planner.{hpp,cpp}`, `audio_dsp.{hpp,cpp}`, `container_metadata.{hpp,cpp}`, `nexotool_jni.cpp`, `CMakeLists.txt`.

### File Size Discipline
- Every Kotlin file is strictly `< 400` lines.

### Versioning & GitHub Workflow Lifecycle
- `version.json` — Single source of truth for app `stable` (`vMAJOR.MINOR.PATCH`) and `beta` (`vMAJOR.MINOR.PATCH-beta.N`) channels, `maxIssuedVersionCode`, and immutable history. Read by `app/build.gradle.kts`.
- `.github/workflow-version.json` — Independent CI/CD workflow metadata (`wf/vMAJOR.MINOR.PATCH` prefix), allowed secrets, registered workflows, and milestones.
- `scripts/versioning/version_manager.py` — Validates `version.json` against full Git history/tags, resolves Gradle metadata, and generates separate `docs/releases/CHANGELOG_STABLE.md` and `docs/releases/CHANGELOG_BETA.md`.
- `scripts/versioning/workflow_manager.py` — Validates YAML syntax, job DAG, permissions, secrets allowlist, concurrency guards, action SHA pinning audit, `PATCH`/`MINOR`/`MAJOR` diff classification, independent workflow rollback, and provenance JSON generation.
- `.github/actions/` — Composite actions `setup-android-toolchain` (default JDK 21 for Robolectric SDK 36), `decode-release-keystore` (maps `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD`, `RELEASE_KEY_ALIAS == "upload"`).
- `.github/workflows/` — `ci.yml` & `reusable-build.yml` (run `:core:native-engine:test :app:testDebugUnitTest`), `workflow-lint.yml`, `reusable-validate.yml`, `release-beta.yml`, `release-stable.yml`, `workflow-rollback.yml`.
- `docs/WORKFLOW_LIFECYCLE.md` — Lifecycle rules, secrets mapping, and rollback instructions.

## Entry Points & Core Flows
1. `MainActivity.onCreate()` → `enableEdgeToEdge()` → `NexoToolApp()`.
2. `NexoToolApp()` loads `SettingsViewModel` (`AndroidSettingsRepository` via `SharedPreferences`), resolves Light/Dark mode (`SYSTEM` follows device), syncs system bar icon contrast via `WindowCompat.getInsetsController`, and wraps content in localized `Configuration` + `ContextWrapper` (`values` VI / `values-en` EN) for instant runtime switching without Activity restart.
3. `StudioScreen` → opens `VideoSplitterScreen`, `AudioStudioScreen`, `SettingsScreen` (→ `LanguagePickerScreen`), or switches bottom nav tabs (`ExportQueueScreen`, `PresetsScreen`).
4. `VideoSplitterViewModel` inspects a real picked video (`PickVisualMedia`), extracts per-segment frame thumbnails, computes **Type-B overlap** segments (`seg[0] = [b0, b1]`, `seg[i] = [max(0, b_i - overlapMs), b_{i+1}]`) off the Main thread via `NexoCoreEngine`, and queues real `sourceUriString` export jobs into `ExportQueueViewModel`.
5. `AudioStudioViewModel` inspects a real picked audio/video file (`OpenDocument`), extracts embedded cover art & real PCM waveform peaks (up to 90s), plays back with live `NexoCoreEngine.computeFadeGain` volume preview via `MediaPlayer`, edits trim/fade/ID3 metadata, and queues real exports (lossless `.m4a` via `MediaMuxer` or trimmed MP3 + ID3v2.3 header prepend).
6. `ExportQueueViewModel` runs `MediaPipelineRepository.processJobProgress` backed by `RealMediaExporter`, emits real `COMPLETED` (`outputPath`) or honest `FAILED` (`errorMessage`), and opens `OutputPreviewDialog` to watch/listen to exported files in-app.

## Key Contracts & Interfaces
- `NexoCoreEngine`: `planUniformSplitTypeB`, `planCustomSplitTypeB`, `buildSegmentArtifactNames`, `canTransitionJobState`, `computeFadeGain`, `buildId3v23Tag`.
- `MediaPipelineRepository`: `inspectMedia`, `extractEmbeddedCover`, `extractVideoFrame`, `loadWaveformPeaks`, `buildVideoBatchJobs`, `buildAudioExportJob`, `processJobProgress`.
- `SettingsRepository`: `readThemeMode`, `saveThemeMode`, `readLanguage`, `saveLanguage`, `readOutputFolderUri`, `readOutputFolderLabel`, `saveOutputFolder`; `AppLanguage` (`SYSTEM`, `VI`, `EN`), `ThemeMode` (`SYSTEM`, `LIGHT`, `DARK`), `APP_AUTHOR_NAME = "Nguyen Thanh An"`.
- Resource ownership: `:core:ui` owns `com.nexo.tool.core.ui.R` (shared bilingual UI strings, fonts, drawables); `:app` owns `com.example.R` (`app_name`, launcher icon) and `com.example.BuildConfig`.
- Gradle tasks: `:core:native-engine:test`, `:app:testDebugUnitTest`, `:app:verifyAppVersion`, `:app:generateChangelogs`, `:app:verifyWorkflowLifecycle`.

## Current State & Verification Notes
- **Current App Version (`version.json`):** `stable` `1.1.0` (`versionCode = 2`, tag `v1.1.0`, draft) / `beta` `1.1.0-beta.1` (`versionCode = 2`, tag `v1.1.0-beta.1`, draft).
- **18-module architecture, Settings/i18n/Theme/SAF Output Folder & Real Media Pipeline verified:** `./gradlew :core:native-engine:test :app:testDebugUnitTest :app:verifyAppVersion :app:verifyWorkflowLifecycle -Pnexotool.requireGitHistory=false` → **BUILD SUCCESSFUL** (14/14 tests passed: `NexoCoreEngineTest` 8/8, `ExampleRobolectricTest` 1/1, `ExampleUnitTest` 1/1, `NexoToolRobolectricTest` 4/4; `version.json` & workflow lifecycle `[OK]`).
- **Known honest trade-off:** Fade In/Out curves are previewed live during playback via `MediaPlayer.setVolume`, while exported files use lossless stream copy (`.mp4`/`.m4a`) or byte-range MP3 trimming + real ID3v2.3 prepend so no external FFmpeg/LAME dependency is added.
- **Pure Kotlin & isolation checks:** Zero `android.*` imports in `:core:model`, `:core:common`, `:core:native-engine`, `:feature:*:api`; zero stale `com.example.R` imports; zero cross-`:feature:*:impl` imports.
- Versioning & workflow lifecycle scripts verified across 13 isolated Git test scenarios (all passed).
- `(unconfirmed)` C++17 native binary compilation (`libnexotool_engine.so`) could not run here because no Android NDK / `cmake` / `g++` is installed in this container.
- `(unconfirmed)` Hardware on-device `MediaExtractor`/`MediaMuxer`/`MediaCodec` media export & playback (and real `google-services.json` signing) are not exercised on a real device/emulator in this container.
- `(unconfirmed)` External GitHub Action references currently use official major tags (`@v4`/`@v2`) — pin exact 40-char commit SHAs before running `--strict-sha` in production CI.
- `(unconfirmed)` Workspace root is not initialized as a `.git` repo in this sandbox; `version_manager.py validate --require-git` enforces full history automatically once pushed to GitHub.
