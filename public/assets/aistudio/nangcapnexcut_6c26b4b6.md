# Đề xuất nâng cấp NexoCut — Ưu tiên C++ & Tối ưu cho Motorola Edge 2021

Tài liệu này tổng hợp các đề xuất nâng cấp cho **NexoCut** dựa trên mã nguồn hiện tại và cấu hình phần cứng **Motorola Edge 2021** (*Snapdragon 778G 5G: 1× Cortex-A78 2.4 GHz + 3× Cortex-A78 2.2 GHz + 4× Cortex-A55 1.9 GHz, GPU Adreno 642L, màn hình 144Hz, RAM 6/8GB, UFS 2.1/2.2*), tận dụng lợi thế **app dùng cá nhân (không bị ràng buộc Play Store policy)**.

---

## 1. Tối ưu hóa Toolchain & Build C++ cho riêng `arm64-v8a` (Snapdragon 778G)

Hiện tại `app/build.gradle.kts` và `app/src/main/cpp/CMakeLists.txt` chỉ bật `-std=c++17`, chưa cấu hình flag tối ưu kiến trúc CPU hay lọc ABI.

- **Khóa ABI chỉ build `arm64-v8a`**:
  - Trong `app/build.gradle.kts` → `defaultConfig { ndk { abiFilters += "arm64-v8a" } }`.
  - Giảm dung lượng APK, rút ngắn thời gian biên dịch và loại bỏ code 32-bit không cần thiết.
- **Bật tối ưu hóa trình biên dịch C++ (`-O3`, LTO, ARMv8.2-A)**:
  - Trong `CMakeLists.txt` (bản `Release`), thêm `-O3 -flto -ffast-math` (cho DSP) và `-march=armv8.2-a+fp16+dotprod` để tận dụng tập lệnh **NEON / FP16 / DotProd** của nhân Cortex-A78 trên Snapdragon 778G.
- **Nâng `minSdk` lên `30+` (Android 11/12/13 trên Edge 2021)**:
  - Cho phép sử dụng trực tiếp các API NDK MediaCodec / HardwareBuffer / DisplayMode hiện đại mà không cần nhánh fallback cho máy cũ.

---

## 2. Chuyển các pipeline Media nặng từ Kotlin sang C++ (NDK Native)

Hiện tại `nexotool_engine` (`app/src/main/cpp/nexotool_jni.cpp`) mới chỉ xử lý tính toán timeline, tạo header ID3v2 / MP4 `covr` và fade/normalize trên từng mảng nhỏ. Toàn bộ vòng lặp nặng vẫn chạy trên JVM/Kotlin.

### A. Audio DSP & Waveform (`RealAudioDspExporter` + `RealMediaInspector`)
- **Vấn đề hiện tại**:
  - `RealAudioDspExporter.kt` lặp từng sample bằng Kotlin trong `applyChunkEnvelopePcm16` và gọi `coreEngine.computeFadeGain(...)` qua JNI cho **từng frame** (44,100–48,000 lần mỗi giây nhạc), gây overhead JNI rất lớn.
  - `audio_dsp.cpp` dùng vòng lặp scalar và `nexotool_jni.cpp` cấp phát `std::vector` + `NewShortArray` mỗi lần gọi.
  - `RealMediaInspector.kt` decode waveform trên JVM bằng `ByteBuffer.get(...)`.
- **Đề xuất nâng cấp C++**:
  1. **Zero-copy `DirectByteBuffer` (`GetDirectBufferAddress`)**: Truyền thẳng `ByteBuffer` xuống C++ để xử lý *in-place*, bỏ hoàn toàn `GetShortArrayRegion` / `NewShortArray`.
  2. **Vector hóa bằng ARM NEON (`<arm_neon.h>`)**: Viết lại `ComputePeakNormalizationGain`, `ApplyFadeEnvelopePcm16` (xử lý 8 sample `int16x8_t` cùng lúc bằng SIMD) và hàm tính **Waveform Peaks** trong C++. Tốc độ xử lý DSP sẽ tăng **5–15×**.
  3. **Chuyển vòng lặp `AMediaExtractor` + `AMediaCodec` + `AMediaMuxer` (`<media/NdkMediaCodec.h>`) xuống C++**: Loại bỏ bước ghi file `.pcm.tmp` trung gian ở Pass 2 với track ngắn (giữ trong RAM 6/8GB qua `std::vector` hoặc ring-buffer) hoặc dùng `mmap` cho track dài.

### B. Cắt ghép & Nén Video bằng NDK Native + Đa luồng
- **Vấn đề hiện tại**:
  - `MediaIoHelpers.kt` ép toàn bộ export chạy trên **1 thread duy nhất** (`newSingleThreadExecutor`) với priority thấp (`NORM_PRIORITY - 1`), chưa tận dụng được 4 nhân Cortex-A78 (2.2–2.4 GHz) của Snapdragon 778G.
  - `RealMediaExporter.kt`, `FrameAccurateVideoTrimmer.kt`, `RealVideoCompressor.kt` chạy vòng lặp dequeue/queue buffer trên JVM, dễ bị GC pause khi xử lý video bitrate cao (4K/60fps).
- **Đề xuất nâng cấp**:
  1. **Native C++ Remuxer & Frame-Accurate Trimmer (`AMediaExtractor` / `AMediaMuxer` / `AMediaCodec`)**: Viết pipeline đọc/mux packet bằng C++ với `std::thread` tách riêng luồng Decode, GL Blit/Shader và Encode (producer-consumer queue), loại bỏ áp lực GC trên JVM.
  2. **Batch Export song song thông minh**: Cho phép cấu hình `1–3` luồng trong Settings để chạy song song nhiều job nhẹ (ví dụ: Audio DSP / Thumbnail extraction trên nhân A78 trong khi 1 job Video Encode đang chạy ở hardware block).
  3. **Mở khóa `KEY_PRIORITY = 0` ("Turbo Mode")**: Hiện tại `MediaIoHelpers.applyBackgroundCodecPriority` set `KEY_PRIORITY = 1` (background) làm hardware encoder chạy dưới mức tối đa. Thêm tùy chọn Turbo Mode (`KEY_PRIORITY = 0`) khi app đang mở hoặc đang cắm sạc để tăng tốc render.

### C. Tối ưu GPU Adreno 642L (`EglVideoSurfaceBlitter`)
- Hiện tại `EglVideoSurfaceBlitter.kt` dùng EGL14 + GLES 2.0 trên Kotlin.
- **Nâng cấp**: Chuyển sang **C++ EGL15 / GLES 3.2** (Adreno 642L hỗ trợ đầy đủ GLES 3.2 & Vulkan 1.1), dùng **`AHardwareBuffer` / `EGLImage`** để zero-copy texture, và bổ sung fragment shader xử lý trực tiếp trên GPU (sharpen, color grading, LUT 3D, blur nền cho video dọc/ngang) mà không tốn CPU.

---

## 3. Tận dụng màn hình 144Hz & Tối ưu độ mượt UI trên Motorola Edge 2021

1. **Bật chế độ 144Hz cho Window (`MainActivity.kt`)**:
   - Đặt `window.attributes.preferredDisplayModeId` chọn display mode có `refreshRate` cao nhất (144Hz / 120Hz) và dùng `Surface.setFrameRate(..., FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)` cho `VideoView` / timeline khi scrub.
2. **Baseline Profile / Dexopt cục bộ**:
   - Biên dịch kèm **Baseline Profile** (hoặc chạy `adb shell cmd package compile -m speed com.nexo.tool` sau khi cài) để Jetpack Compose không bị khựng (jank) ở những lần cuộn/mở màn hình đầu tiên trên màn hình 144Hz.
3. **Tăng tốc tạo Thumbnail Timeline bằng C++ / Song song**:
   - Hiện tại `RealMediaInspector.extractVideoFramesBatch` dùng 1 `MediaMetadataRetriever` tuần tự để trích xuất từng frame rồi nén JPEG ra `cacheDir`, và UI bỏ qua thumbnail nếu `segments.size > 20`.
   - Có thể thay bằng **C++ `AMediaExtractor` + `AMediaCodec` decode keyframe xuống `AHardwareBuffer`/`Surface`** hoặc chia 2–4 luồng song song kết hợp `LruCache` trong RAM → load timeline nhanh hơn **3–5×**.

---

## 4. Tận dụng đặc quyền "App cá nhân – Không cần quan tâm Policy"

Vì không phát hành lên Google Play, có thể bỏ qua các giới hạn của Android/Play Store đang làm chậm I/O:

1. **Dùng `MANAGE_EXTERNAL_STORAGE` (All Files Access) thay cho SAF (`OpenDocumentTree`)**:
   - Hiện tại `RealMediaExporter.kt` và `RealVideoCompressor.kt` phải render ra `cacheDir` rồi **copy lại toàn bộ file** qua `ContentResolver` vào SAF tree (tốn gấp đôi thời gian ghi UFS và gấp đôi dung lượng trống với video 4K).
   - Với `MANAGE_EXTERNAL_STORAGE` trong `AndroidManifest.xml`, C++ và `MediaMuxer` có thể mở **File Descriptor (`fd`) / đường dẫn POSIX trực tiếp** vào `/storage/emulated/0/Movies/NexoCut/` và `rename()` tức thì (0ms copy).
2. **Bỏ giới hạn `ForegroundService` timeout & xin `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`**:
   - Cho phép export batch video dài xuyên đêm không bị hệ thống bóp CPU hay dừng service giữa chừng.
3. **Loại bỏ Firebase AppCheck / Play Integrity / reCAPTCHA**:
   - Gỡ `firebase-appcheck-recaptcha` / `firebase-appcheck-debug` (và các SDK không dùng tới) trong `app/build.gradle.kts` để app nhẹ hơn, khởi động nhanh hơn và không tốn RAM nền.

---

## Lộ trình triển khai đề xuất

| Giai đoạn | Hạng mục chính | Hiệu quả kỳ vọng |
| :--- | :--- | :--- |
| **Phase 1 (Nhanh)** | Khóa ABI `arm64-v8a` + `-O3 -march=armv8.2-a`; bật 144Hz trong `MainActivity`; thêm `MANAGE_EXTERNAL_STORAGE` xuất file trực tiếp; mở khóa `KEY_PRIORITY = 0` (Turbo Mode). | Giảm thời gian xuất file lớn tới ~40–50% (bỏ bước copy SAF), UI mượt 144Hz. |
| **Phase 2 (Lõi C++ Audio)** | Viết lại `audio_dsp.cpp` bằng **ARM NEON SIMD** + `DirectByteBuffer` zero-copy, gộp tính Waveform Peaks vào C++, bỏ vòng lặp JNI từng frame trong `RealAudioDspExporter`. | Tăng tốc xử lý Audio DSP & load waveform **5–15×**. |
| **Phase 3 (Lõi C++ Video NDK)** | Chuyển `LosslessMux` / `FrameAccurateVideoTrimmer` / `EglVideoSurfaceBlitter` sang C++ NDK (`AMediaCodec` + `GLES 3.2`) đa luồng. | Loại bỏ GC pause, hỗ trợ filter GPU và batch đa luồng ổn định. |
