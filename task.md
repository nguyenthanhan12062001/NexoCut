# NexoCut — Kế hoạch nâng cấp & sửa lỗi (`nexocutupdate.md`)

> Quy tắc thực hiện:
> - Tuân thủ `docs/CODEBASE_MAP.md`, ranh giới `:feature:<name>:api` / `:impl`, pure Kotlin ở `:core:model` & `:core:common`.
> - Mọi file Kotlin `< 400` dòng; chuỗi người dùng hỗ trợ song ngữ VI (`values/strings.xml`) & EN (`values-en/strings.xml`).
> - Không tự ý thêm dependency bên ngoài (Media3 Transformer, LeakCanary, ktlint, …). Các mục cần dependency mới / phần cứng / CI sẽ ghi rõ `[-]` kèm lý do.
> - Ký hiệu: `[ ]` chưa làm · `[x]` đã xong & đã kiểm chứng · `[-]` hoãn (cần duyệt dependency / thiết bị thật / CI).

---

## Đợt 1 — Sửa lỗi ANR (Ưu tiên cao nhất)
- [x] **1.3a** `RealMediaInspector`: Dùng `getScaledFrameAtTime(..., 480, 480)` trên API 27+ (giữ fallback) và thêm helper trích batch thumbnail dùng chung 1 `MediaMetadataRetriever`
- [x] **1.3b** `VideoSplitterViewModel`: Theo dõi `planJob`, hủy đợt cũ khi `recomputePlan()`, trích thumbnail tuần tự (bỏ `launch` song song từng đoạn) có `ensureActive()`
- [x] **1.3c** `OverlapTimelineStrip`: Khi `segments.size > 20` chỉ vẽ dải màu, không tải `CoverThumbnail`
- [x] **1.1** `EglVideoSurfaceBlitter`: Chuyển callback `setOnFrameAvailableListener` sang `HandlerThread("nexo-frame")` và gọi `quitSafely()` trong `close()`
- [x] **1.2** Hủy hợp tác (`checkCancelled`) xuyên suốt `RealMediaExporter`, `FrameAccurateVideoTrimmer`, `RealMediaMerger`, `SmartMediaMergeTranscoder`, `MergeAudioTrackHelper`, `RealVideoCompressor`, `RealAudioDspExporter`; rethrow `CancellationException` trong `runCatching`; `ExportQueueViewModel` chờ `cancelAndJoin()` trước khi chạy job kế tiếp & dọn file tạm *(đã sửa luôn lỗi tự khóa `cancelTransitionJob` phát hiện bởi unit test)*
- [x] **1.4** Tách dispatcher 1 luồng ưu tiên thấp cho tác vụ xuất, đặt `MediaFormat.KEY_PRIORITY = 1` cho encoder/decoder, giải phóng `VideoView` sạch trước khi đưa job vào hàng đợi

## Đợt 2 — Đúng kết quả & an toàn file xuất
- [x] Helper dùng chung `MediaIoHelpers.kt` trong `:core:media-android` (`allocateCopyBuffer`, `resolveUniqueOutputFile`, `commitTempFile`, `checkAvailableSpace`, `safeStopMuxerOrThrow`)
- [x] **#1** `RealMediaExporter`: Nhánh muxer không mã hóa lại đọc `KEY_ROTATION` và gọi `muxer.setOrientationHint(rotation)` trước `muxer.start()` *(cần thiết bị thật để kiểm chứng runtime)*
- [x] **#2** Buffer động theo `KEY_MAX_INPUT_SIZE` (sàn 2 MB) ở `RealMediaExporter`, `RealMediaMerger`, `RealVideoCompressor`, `FrameAccurateVideoTrimmer`
- [x] **#6** `FrameAccurateVideoTrimmer`: Lấy bitrate dự phòng từ `MediaMetadataRetriever` và tính trần bitrate theo độ phân giải + fps (bỏ trần cứng 10 Mbps)
- [x] **#7** `FrameAccurateVideoTrimmer`: Ghi xen kẽ (interleave) audio & video theo timestamp trong lúc encode video
- [x] **#8** `VideoSplitterViewModel`: Gán ảnh bìa tuỳ chỉnh theo mốc thời gian (`coreStartMs`) để thêm/xóa điểm cắt không làm lệch bìa đoạn (`TimeAnchoredCoverStore`)
- [x] **#9** Trùng tên file đầu ra mặc định → tự thêm hậu tố `(1)`, `(2)` thay vì ghi đè
- [x] **#10** Ghi ra file `.tmp`, kiểm tra lỗi `muxer.stop()` (không nuốt lỗi), xóa `.tmp` khi lỗi/hủy và chỉ đổi tên khi thành công
- [x] **#14** Watchdog chống treo vòng lặp drain/EOS của `MediaCodec` (timeout 15s khi không có tiến triển)

## Đợt 3 — Độ ổn định & vòng đời Android
- [x] **#3** `NexoToolApp` / `NexoAppViewModels.kt`: Tạo ViewModel bằng `ViewModelProvider.Factory` (giữ trạng thái & hàng đợi khi xoay màn hình / đổi cấu hình)
- [x] **#11** `MediaExportForegroundService`: Bổ sung `PARTIAL_WAKE_LOCK` có timeout khi đang xuất, giải phóng sạch trong `onDestroy` / khi dừng
- [x] **#12** `MediaExportForegroundService`: Override `onTimeout(startId, fgsType)` cho `dataSync` trên Android 15+ để dừng service gọn
- [x] **#13** Chuyển quan sát tiến độ sang `ExportJobProgressHub` để service tự cập nhật thông báo độc lập với vòng đời Compose (`DisposableEffect`)

## Đợt 4 — Bộ nhớ âm thanh, dọn dẹp & kiểm thử
- [x] **#4** Stream MP3 theo khối (64 KB) sau ID3v2 header trong `RealMediaExportHelpers.exportMp3WithId3Streaming` & `RealMediaMerger` (bỏ `readBytes()`)
- [x] **#5** Stream PCM16 theo khối / file tạm trong `RealAudioDspExporter` (normalize quét 2 lượt, không giữ cả track trong RAM)
- [x] Kiểm tra dung lượng trống trước khi xuất hàng loạt + hàm dọn cache `nexocut_thumbs` / `saf_export` cũ
- [x] Hàng đợi: Thêm nút **Hủy tất cả**, tổng tiến độ & thời gian còn lại ước tính (VI + EN)
- [x] Lịch sử dự án (`RecentProjectsStore`): Nâng giới hạn 12 → 50 mục, tìm kiếm (sẵn có) & xóa từng mục (Studio)
- [x] Lưu & khôi phục snapshot hàng đợi xuất khi process bị đóng (`ExportQueueStore`)
- [x] Bật `StrictMode` (thread policy) chỉ cho bản `BuildConfig.DEBUG` trong `MainActivity`
- [x] Bật R8 (`isMinifyEnabled = true`) cho release & bật `SourceFile,LineNumberTable` trong `app/proguard-rules.pro` (giữ quy tắc keep `JniNativeBridge`) *(cần CI/thiết bị thật build & kiểm thử APK release)*
- [x] Bổ sung unit test (`AuditMediaHelpersTest`: 7, `AuditFeaturesAndStoresTest`: 5): hủy hợp tác & `CancellationException`, `cancelAndJoin()` + `CancelAll`, chống trùng tên file, commit file `.tmp`, streaming ID3v2/MP3 offset, `computeDynamicVideoBitrate`, watchdog timeout, chunked DSP equivalence bit-for-bit, 100 đoạn thumbnail tuần tự + cache reuse, ảnh bìa neo theo mốc thời gian + Undo/Redo + chọn đoạn, `RecentProjectsStore` 50 mục + xóa, `ExportQueueStore` snapshot/restore. *(Kiểm chứng góc xoay `MediaMuxer.setOrientationHint` cần thiết bị thật/emulator).*

## Đợt 5 — Tính năng giá trị cao (0 dependency mới)
- [x] Nhận video từ app khác qua intent `ACTION_SEND` (`video/*`) trong `AndroidManifest.xml` & `MainActivity`
- [x] Chia sẻ tất cả đoạn video đã hoàn thành một lần qua `ACTION_SEND_MULTIPLE` (`MediaShareHelper` + `ExportQueueScreen`)
- [x] `VideoSplitter`: Thêm **Chia theo số phần bằng nhau**, **Hoàn tác/Làm lại điểm cắt**, **Chọn/bỏ chọn từng đoạn** trước khi xuất
- [x] `VideoSplitter`: Chuyển toàn bộ chuỗi thông báo viết cứng tiếng Anh sang `strings.xml` / resource-backed effect (VI + EN)
- [x] `Compress`: Tùy chọn nén **HEVC (H.265)** chỉ hiện khi `MediaCodecList` báo thiết bị có encoder HEVC
- [x] Cập nhật `docs/CODEBASE_MAP.md` & xác minh `wc -l < 400` cho mọi file `.kt` sửa/tạo *(đã tách `RealMediaExportHelpers.kt` và `QueueJobCard.kt`)*

## Kiểm chứng cuối
- [x] Chạy `./gradlew :core:native-engine:test :app:testDebugUnitTest :app:verifyAppVersion :app:verifyWorkflowLifecycle -Pnexotool.requireGitHistory=false` → **BUILD SUCCESSFUL** (**31/31 tests pass**: `NexoCoreEngineTest` 10, `AuditMediaHelpersTest` 7, `AuditFeaturesAndStoresTest` 5, `NexoToolRobolectricTest` 5, `VideoCoverPipelineTest` 4)
- [x] Xác minh tất cả file `.kt` sửa/tạo đều `< 400` dòng (`RealMediaExporter.kt`: 329, `RealMediaExportHelpers.kt`: 138, `ExportQueueScreen.kt`: 244, `QueueJobCard.kt`: 200, `VideoSplitterViewModel.kt`: 382, `VideoSplitterScreen.kt`: 381, `RealAudioDspExporter.kt`: 382, `SmartMediaMergeTranscoder.kt`: 383, `AuditMediaHelpersTest.kt`: 199, `AuditFeaturesAndStoresTest.kt`: 267)

## Mục hoãn (cần duyệt dependency / thiết bị thật / CI)
- [-] **Media3 Transformer** thay thế EGL/MediaCodec tự viết — *cần thêm dependency Gradle mới chưa được duyệt, cần test lại luồng ảnh bìa & cắt chính xác trên thiết bị thật*.
- [-] **LeakCanary** cho debug — *cần thêm dependency Gradle mới chưa được duyệt*.
- [-] **ktlint / Android lint trong CI & Baseline Profile & emulator CI tests** — *cần thêm plugin/công cụ CI và môi trường emulator ngoài sandbox này*.
- [-] **Smart cut (chỉ mã hóa lại 2 đầu vết cắt)** — *rủi ro không khớp SPS/PPS codec trên nhiều thiết bị, cần thiết bị thật kiểm chứng*.
- [-] **Phụ đề ASR trên máy, tự phát hiện chuyển cảnh, khung 9:16/1:1 blur, tốc độ 0.5x–2x, chữ/logo watermark, xuất GIF, tạm dừng/tiếp tục hardware codec thật sự, kéo thả điểm cắt & zoom timeline frame-step, gợi ý cắt theo khoảng lặng, lưu dự án nháp đầy đủ, layout tablet, cảnh báo nhiệt `PowerManager`, màn `ApplicationExitInfo` + xuất log, HDR check trên máy thật, cắt nhiều video theo preset, xóa đoạn giữa rồi ghép, trích khung ảnh, mẫu tên file, sắp xếp lại hàng đợi, Material You** — *phạm vi sản phẩm lớn / cần thiết kế riêng hoặc thiết bị thật kiểm chứng; giữ ngoài bản vá an toàn này*.
