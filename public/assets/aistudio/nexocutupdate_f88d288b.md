# NexoCut: rà soát lỗi và đề xuất nâng cấp

> Ngày rà: 21/12/2026. Phương pháp: đọc codebase map và source (đọc tĩnh). **Chưa build, chưa chạy, chưa có log ANR.**
> Trọng tâm là luồng cắt video; các màn Audio/Merge/Compress/Settings chỉ rà một phần.

Ký hiệu: 🔴 nghiêm trọng · 🟠 nên sửa sớm · 🟡 cải thiện

---

## 1. ANR khi cắt video lớn

Phần cắt đã chạy trên `Dispatchers.IO`, nên đây không phải lỗi đơn giản kiểu "xử lý video trên main thread". Khả năng cao là nhiều nguyên nhân cộng lại. Danh sách dưới là **giả thuyết từ code**, cần trace ANR để chốt.

### 1.1 🔴 Callback từng khung hình chạy trên main thread
`EglVideoSurfaceBlitter.kt:72`: `setOnFrameAvailableListener` không truyền `Handler`. Thread IO không có Looper nên callback được đẩy về **main looper**.

- Mỗi khung hình giải mã tạo một message trên main thread.
- Ngược lại, khi main bận quá 2,5 giây, `awaitNewImage()` hết hạn và **khung hình bị bỏ âm thầm**.
- Ảnh hưởng: cắt chính xác khung, khung bìa đầu video, nén, ghép transcode.

```kotlin
private val callbackThread = HandlerThread("nexo-frame").apply { start() }

surfaceTexture = SurfaceTexture(textureId).apply {
    setOnFrameAvailableListener({
        synchronized(frameSync) {
            frameAvailable = true
            (frameSync as Object).notifyAll()
        }
    }, Handler(callbackThread.looper))
}
// close(): callbackThread.quitSafely()
```

### 1.2 🔴 Bấm Hủy không dừng được việc đang chạy
`MediaPipelineRepository.kt:204, 264`: `workJob.cancel()` chỉ là hủy hợp tác, trong khi các vòng `while` của exporter/trimmer không hề kiểm tra.

- Job đã hủy vẫn chạy tiếp, job kế tiếp khởi động ngay.
- Hai bộ mã hóa phần cứng cùng chạy, máy quá tải hoặc lỗi codec.

Cách sửa: truyền `checkCancelled` xuống mọi exporter, gọi trong mỗi vòng lặp; xóa file dở dang; chờ job cũ kết thúc (`cancelAndJoin`) rồi mới chạy job mới.

```kotlin
// trong launch(dispatchers.io)
val checkCancelled = { coroutineContext.ensureActive() }
// trong exporter
while (true) { checkCancelled(); /* ... */ }
```

Lưu ý: các `runCatching` bao ngoài phải ném lại `CancellationException`.

### 1.3 🔴 Trích thumbnail ồ ạt với video dài (ĐÃ XÁC ĐỊNH là nguyên nhân, ưu tiên số 1)
`VideoSplitterViewModel.kt:326-330`: mỗi đoạn một `launch`, không giới hạn, không hủy đợt cũ.

- Video 2 giờ, đoạn 60 giây, chồng lấn 0: khoảng 120 tác vụ được xếp chạy song song (tối đa theo số luồng IO).
- `getFrameAtTime` giải mã khung đầy đủ; video 4K tốn khoảng 33 MB mỗi ảnh.

**Bước 1: chạy tuần tự, hủy đợt cũ** (`VideoSplitterViewModel.kt`)

```kotlin
private var planJob: Job? = null

// trong recomputePlan()
planJob?.cancel()
planJob = viewModelScope.launch {
    // ... tính hydrated như cũ ...
    for (seg in hydrated) {
        ensureActive()
        // giữ nguyên điều kiện bỏ qua (dùng continue),
        // gọi extractVideoFrame(...) trực tiếp, KHÔNG bọc launch
    }
}
```

**Bước 2: giải mã ảnh nhỏ** (`RealMediaInspector.extractVideoFrameToCache`, API 27+)

```kotlin
val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
    retriever.getScaledFrameAtTime(
        timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 480
    )
} else {
    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
}
```
Giữ các nhánh dự phòng và bước thu nhỏ hiện có cho API cũ.

**Bước 3: tối ưu thêm**

- Dùng chung một `MediaMetadataRetriever` cho cả đợt thay vì mở lại file mỗi đoạn.
- Chỉ trích ảnh cho các đoạn đang hiển thị trong `LazyColumn`.
- `OverlapTimelineStrip`: hơn 20 đoạn thì chỉ vẽ màu, không tải ảnh.

**Kiểm tra lại:** nạp video dài, bấm chỉnh thời lượng đoạn liên tục. Không còn ANR và ảnh hiện dần là đạt. Nếu ANR vẫn xảy ra lúc đang xuất, xử lý tiếp 1.1 và 1.2.

### 1.4 🟠 Tranh chấp tài nguyên khi đang xuất
- Luồng xử lý chạy ưu tiên bình thường, codec không khai báo chế độ nền. Thử `KEY_PRIORITY = 1` cho encoder/decoder và một dispatcher riêng 1 luồng, ưu tiên thấp hơn một chút (đổi lại xuất có thể chậm hơn).
- `VideoView.stopPlayback()` chạy trên main đúng lúc chuyển sang hàng đợi, có thể bị chặn khi codec đang bận. Nên giải phóng preview trước, rồi mới đưa job vào hàng đợi.
- Lưu vào thư mục SAF phải ghi file hai lần (cache rồi copy), tốn I/O và gấp đôi dung lượng.

### 1.5 Cách xác nhận
- Bật Tùy chọn nhà phát triển, tái hiện ANR, rồi chọn **Báo cáo lỗi (Bug report)**. Trong file zip, tìm `ANR in com.nexo.tool` và stack của thread `main`.
- Thử riêng: bật và tắt "cắt chính xác khung"; 1 đoạn và nhiều đoạn; lưu mặc định và lưu SAF.
- Bản debug nên bật `StrictMode` để bắt I/O trên main thread.

---

## 2. Lỗi khác

### 🔴 Nghiêm trọng
| # | Lỗi | Vị trí | Cách sửa |
|---|---|---|---|
| 1 | Cắt không mã hóa lại thiếu `setOrientationHint`, video quay dọc nhiều khả năng bị xoay ngang | `RealMediaExporter.kt`, nhánh muxer | Đọc góc xoay của nguồn, gọi trước `muxer.start()` |
| 2 | Buffer cố định 1 MB; keyframe 4K bitrate cao có thể lớn hơn và làm xuất thất bại | `RealMediaExporter.kt:92` | Lấy `KEY_MAX_INPUT_SIZE` lớn nhất giữa các track, có mức sàn vài MB |
| 3 | ViewModel tạo bằng `remember`: xoay máy hoặc đổi cấu hình làm mất hàng đợi, job cũ chạy mồ côi | `NexoToolApp.kt` | Dùng `viewModel(factory = …)`; lâu dài chuyển việc xuất vào service |
| 4 | Đọc cả file vào RAM (`readBytes`) khi cắt hoặc ghép MP3 | `RealMediaExporter.kt:306`, `RealMediaMerger.kt:87` | Đọc và ghi theo khối |
| 5 | DSP âm thanh giữ toàn bộ PCM trong RAM (1 giờ stereo khoảng 635 MB), dễ OOM | `RealAudioDspExporter.kt` | Xử lý theo khối; normalize quét 2 lượt |

### 🟠 Nên sửa sớm
| # | Lỗi | Cách sửa |
|---|---|---|
| 6 | Thiếu bitrate trong track thì mặc định 4 Mbps, trần 10 Mbps: video 4K mất chất lượng rõ (`FrameAccurateVideoTrimmer.kt:60`) | Lấy bitrate từ `MediaMetadataRetriever`, tính trần theo độ phân giải và fps |
| 7 | Cắt chính xác ghi hết video rồi mới ghi audio, file xen kẽ kém | Ghi xen kẽ theo timestamp |
| 8 | Ảnh bìa gán theo số thứ tự đoạn: thêm hoặc xóa điểm cắt làm bìa lệch đoạn | Gán theo mốc thời gian của đoạn |
| 9 | Trùng tên thì file cũ bị ghi đè (lưu mặc định) | Thêm hậu tố `(1)`, `(2)` |
| 10 | Xuất lỗi để lại file hỏng; lỗi `muxer.stop()` bị nuốt nên có thể báo "hoàn thành" sai | Ghi ra file `.tmp`, chỉ đổi tên khi thành công |
| 11 | Không có wake lock: tắt màn hình lâu có thể làm việc xuất bị ngưng | `PARTIAL_WAKE_LOCK` có timeout trong service |
| 12 | Service `dataSync` không xử lý `onTimeout` (Android 15+ giới hạn thời gian), có thể crash | Override `onTimeout`, dừng service gọn |
| 13 | Tiến độ thông báo cập nhật từ Compose, có thể đứng khi app ở nền | Để service tự quan sát tiến độ |
| 14 | Vòng chờ EOS của codec không có giới hạn, codec lỗi sẽ treo mãi | Thêm watchdog: không có tiến triển trong N giây thì báo lỗi |

---

## 3. Đề xuất nâng cấp

- 🟠 Cân nhắc **Media3 Transformer** thay phần EGL/MediaCodec tự viết. Thư viện lo sẵn threading, hủy và nhiều khác biệt giữa thiết bị; cần thử lại tính năng bìa và cắt chính xác.
- 🟠 Kiểm tra dung lượng trống trước khi xuất hàng loạt.
- 🟡 Cắt nhiều đoạn: hiển thị tổng tiến độ, thời gian còn lại, nút "Hủy tất cả".
- 🟡 Lưu hàng đợi xuống đĩa để khôi phục khi app bị hệ thống đóng.
- 🟡 Bật R8 (`isMinifyEnabled`) cho bản release sau khi đã kiểm tra JNI.
- 🟡 Dọn cache `nexocut_thumbs`, `saf_export` định kỳ.
- 🟡 Thêm test cho hủy job, video xoay dọc và kế hoạch cắt hàng trăm đoạn.

---

## 4. Nâng cấp tính năng

### Đáng làm nhất
- **Smart cut:** chỉ mã hóa lại đoạn ngắn ở hai đầu vết cắt, phần giữa sao chép nguyên. Nhanh, ít nóng máy, gần như giữ nguyên chất lượng. Khó vì phải khớp thông số codec.
- **Nhận video từ app khác:** thêm intent filter `ACTION_SEND` cho `video/*`.
- **Chia sẻ tất cả các đoạn một lần:** `ACTION_SEND_MULTIPLE`.

### Trải nghiệm
- Phóng to timeline, nút lùi/tiến từng khung.
- Gợi ý điểm cắt theo khoảng lặng.
- Chuyển thông báo viết cứng tiếng Anh vào `strings.xml`.

### Chất lượng video
- Tùy chọn nén HEVC, chỉ bật khi máy hỗ trợ.
- Kiểm tra video HDR trên máy thật (màu có thể bị nhạt).

---

## 5. Thứ tự làm

1. **Đợt 1 (ANR):** 1.3 trước, rồi 1.1 và 1.2.
2. **Đợt 2 (đúng kết quả):** lỗi 1, 2, 6, 10.
3. **Đợt 3 (ổn định):** lỗi 3, 11, 12, 13 và phần 1.4.
4. **Đợt 4:** bộ nhớ âm thanh (4, 5) và nâng cấp ở mục 3.
5. **Đợt 5:** tính năng ở mục 4.

---

## 6. Kho đề xuất mở rộng

Độ khó: **D** dễ · **V** vừa · **K** khó.

### 6.1 Cắt video
| Đề xuất | Độ khó |
|---|---|
| Chia theo dung lượng (xấp xỉ khi không mã hóa lại) | V |
| Chia theo số phần bằng nhau | D |
| Xóa đoạn giữa rồi ghép phần còn lại | V |
| Chọn/bỏ chọn từng đoạn trước khi xuất | D |
| Hoàn tác/làm lại điểm cắt | D |
| Nhập mốc cắt từ văn bản (`00:01:30`) | D |
| Hiện keyframe trên timeline, hít điểm cắt vào keyframe | V |
| Tự phát hiện chuyển cảnh | K |

### 6.2 Chỉnh sửa và xuất
| Đề xuất | Độ khó |
|---|---|
| Khung 9:16, 1:1 (nền mờ hoặc cắt giữa) | V |
| Xoay, lật video | V |
| Tắt hoặc thay tiếng | V |
| Đổi tốc độ 0.5x–2x | V |
| Chèn chữ "Phần 1/N", logo | V |
| Xuất GIF từ đoạn ngắn | V |
| Trích một khung hình thành ảnh | D |
| Mẫu tên file | D |

### 6.3 Hàng đợi
| Đề xuất | Độ khó |
|---|---|
| Tạm dừng/tiếp tục thật sự (hiện chỉ khởi động job đang chờ) | K |
| Sắp xếp lại thứ tự job | D |
| Thông báo khi xong, có nút Chia sẻ | D |
| Nút Hủy ngay trên thông báo | V |
| Hiện dung lượng ước tính trước khi xuất | D |
| Cảnh báo khi máy nóng (`PowerManager` thermal, API 29+) | V |

### 6.4 Dự án và giao diện
| Đề xuất | Độ khó |
|---|---|
| Lưu dự án đang làm dở, mở lại được | V |
| Lịch sử nhiều hơn 12 mục, có tìm và xóa từng mục | D |
| Xem trước riêng từng đoạn | V |
| Kéo thả điểm cắt trên timeline | V |
| Bố cục cho tablet và xoay ngang | V |
| Material You (màu theo hình nền, Android 12+) | D |

### 6.5 Độ ổn định và kỹ thuật
| Đề xuất | Độ khó |
|---|---|
| Màn nhật ký lỗi (`ApplicationExitInfo`, Android 11+) | V |
| Nút xuất log để gửi khi báo lỗi | D |
| LeakCanary cho bản debug | D |
| Baseline Profile | V |
| Android lint và ktlint trong CI | D |
| Test trên máy ảo trong CI cho luồng cắt | K |

### 6.6 Xa hơn
- Phụ đề tự động chạy trên máy (**K**, app nặng thêm và tốn pin).
- Cắt hàng loạt nhiều video theo cùng một preset (**V**).

---


 đọc `docs/CODEBASE_MAP.md`, giữ ranh giới `api/impl`, file Kotlin dưới 400 dòng, thêm chuỗi cho cả VI và EN, cập nhật codebase map.
