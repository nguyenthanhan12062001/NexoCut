# NexoTool — Versioning & GitHub Workflow Lifecycle Guide

Hệ thống quản lý hai vòng đời **hoàn toàn độc lập**:

| Đối tượng | Nguồn sự thật | Quy ước Tag | Kiểm tra tự động |
| --- | --- | --- | --- |
| **Phiên bản Ứng dụng** | `version.json` | Stable: `vMAJOR.MINOR.PATCH`<br>Beta: `vMAJOR.MINOR.PATCH-beta.N` | `python3 scripts/versioning/version_manager.py validate --require-git` / `./gradlew :app:verifyAppVersion` |
| **Phiên bản Workflow CI/CD** | `.github/workflow-version.json` | `wf/vMAJOR.MINOR.PATCH` | `python3 scripts/versioning/workflow_manager.py validate` / `./gradlew :app:verifyWorkflowLifecycle` |

## 1. Quy tắc Phiên bản Ứng dụng
- `versionCode` **tăng đơn điệu** toàn cục, không bao giờ tái sử dụng hoặc hạ thấp.
- Hai kênh **Stable** và **Beta** tách biệt: Beta có thể ra nhiều bản trước Stable, luôn `prerelease: true` và **không** thay thế Stable Latest.
- Danh tính bản đã phát hành (`versionName`, `versionCode`, `channel`, `releaseTag`) là bất biến; được phép sửa `releaseNotes` của bản cũ mà không cấp `versionCode` mới.
- Bắt buộc kiểm tra Git history đầy đủ (`fetch-depth: 0`); repo shallow sẽ bị chặn.
- Changelog tách biệt hai file `docs/releases/CHANGELOG_STABLE.md` và `docs/releases/CHANGELOG_BETA.md`.

## 2. Quy tắc Vòng đời Workflow GitHub
- Mọi thay đổi trong `.github/workflows/`, `.github/actions/`, `.github/workflow-version.json`, `scripts/versioning/` đều được theo dõi qua Git.
- Phân loại mức thay đổi khi diff:
  - `PATCH`: sửa lỗi nhỏ, tinh chỉnh timeout/log.
  - `MINOR`: thêm job/step/action tương thích ngược.
  - `MAJOR`: thay đổi `permissions`, `secrets`, `inputs`, `outputs`, `workflow_call`, `concurrency`.
- Đánh dấu mốc Workflow quan trọng bằng tag riêng `wf/vX.Y.Z` (không bao giờ dùng tag `vX.Y.Z` của app).
- **Khôi phục (Rollback) độc lập**: chỉ checkout các đường dẫn CI/CD từ commit/tag mục tiêu — không đụng source code app, không rewrite Git history và không di chuyển release tags.

```bash
# Xem trước diff rollback (dry-run)
python3 scripts/versioning/workflow_manager.py rollback --target wf/v1.0.0

# Áp dụng rollback trên branch riêng (an toàn)
git checkout -b workflow-rollback/manual
python3 scripts/versioning/workflow_manager.py rollback --target wf/v1.0.0 --apply
```

## 3. GitHub Secrets Ký Bản Phát Hành
| Secret | Ánh xạ vào `app/build.gradle.kts` |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | Decode ra `${RUNNER_TEMP}/release-upload-key.jks` → `KEYSTORE_PATH` (xóa sau job) |
| `RELEASE_STORE_PASSWORD` | `STORE_PASSWORD` |
| `RELEASE_KEY_PASSWORD` | `KEY_PASSWORD` |
| `RELEASE_KEY_ALIAS` | Bắt buộc bằng `upload` |

## 4. Lưu ý Ghim Commit SHA Cho External Actions
Các workflow hiện tham chiếu tag major chính thức (`actions/checkout@v4`, `actions/setup-java@v4`, `actions/upload-artifact@v4`, `actions/download-artifact@v4`, `softprops/action-gh-release@v2`). Trước khi đưa lên production, hãy ghim sang commit SHA 40 ký tự thực tế rồi bật `workflow_manager.py validate --strict-sha`.
