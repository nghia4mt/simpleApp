# QUY ƯỚC DỰ ÁN (áp dụng cho mọi agent)

## 1. Tổng quan
- Sản phẩm: **simpleApp** (`nghia4mt/simpleApp`) — Morphe patch bundle cho Facebook, Gboard, Instagram, Messenger, TikTok, YouTube. Nguồn đúng cho danh sách app: `.github/workflows/build.yml` và thư mục `extensions/`.
- Stack: Kotlin + Java, Gradle (dùng wrapper đã commit: `gradlew`/`gradlew.bat`), JDK 21 (CI dùng Temurin 21), Android SDK platform `android-37.0` / `compileSdk = 37` (qua biến môi trường `ANDROID_HOME`).
- Local tooling (máy Windows này, ngoài repo, không commit): `D:\workSpace\tools` (machine-specific local path; adjust on other machines) — Temurin JDK 21.0.13.1+2 (`tools\jdk21`), Android SDK (`tools\android-sdk`: platform `platforms/android-37.0`, build-tools 37.0.0 — máy còn có 36.0.0 cài sẵn nhưng project/PATH dùng 37.0.0, platform-tools 37.0.3, cmdline-tools 24.0), morphe-desktop 2.7.0 (`tools\morphe\morphe-desktop-2.7.0-all.jar`). Chi tiết + lệnh kiểm: `D:\workSpace\tools\TOOLS.md`. Env cho PowerShell (không cần `sdk.dir` trong `local.properties`):
  ```powershell
  $env:JAVA_HOME = "D:\workSpace\tools\jdk21"
  $env:ANDROID_HOME = "D:\workSpace\tools\android-sdk"
  $env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\cmdline-tools\latest\bin;$env:ANDROID_HOME\platform-tools;$env:ANDROID_HOME\build-tools\37.0.0;$env:Path"
  ```
- Module Gradle: `:patches`, `:patches:stub`, `:extensions:facebook`, `:extensions:gboard`, `:extensions:instagram`, `:extensions:messenger`, `:extensions:shared` (+ `:library`), `:extensions:shared-youtube` (+ `:library`, `:stub`), `:extensions:tiktok` (+ `:stub`), `:extensions:youtube` (+ `:stub`). `settings.gradle.kts` chỉ include `:patches:stub` và các stub/shared-youtube; module `:extensions:<app>` do plugin Morphe tự include theo thư mục `extensions/`.
- Quy trình chuẩn của repo: skill `simpleapp-workflow` (`.agents/skills/simpleapp-workflow/SKILL.md`).

## 2. Lệnh chuẩn (bắt buộc dùng đúng các lệnh này)
- Cài dependencies: không có bước cài riêng — Gradle wrapper tự tải dependencies.
- Build/test nhanh (patch-focused):
  - Windows: `.\gradlew.bat :patches:test :patches:buildAndroid --no-daemon`
  - Linux/macOS: `./gradlew :patches:test :patches:buildAndroid --no-daemon`
- Test đầy đủ theo CI (full CI-equivalent, đúng thứ tự task như `.github/workflows/build.yml:82`):
  - Windows: `.\gradlew.bat :extensions:facebook:test :extensions:gboard:test :extensions:messenger:test :extensions:instagram:test :patches:test :patches:buildAndroid --no-daemon`
  - Linux/macOS: `./gradlew :extensions:facebook:test :extensions:gboard:test :extensions:messenger:test :extensions:instagram:test :patches:test :patches:buildAndroid --no-daemon`
- Lint/format: không có task lint riêng — xác minh bằng test + build ở trên.
- Ghi chú: các lệnh trên phải được kiểm tra lại đúng theo `.github/workflows/build.yml` (nguồn chuẩn của CI).
- Python trên Windows: dùng `python` hoặc `py -3` (KHÔNG dùng `python3` — đó là stub Microsoft Store); Linux/macOS/CI dùng `python3`.

## 3. Cấu trúc thư mục quan trọng
- `patches/src/main/kotlin/app/morphe/patches/<app>/...`: định nghĩa patch, mỗi patch 1 file, class trùng tên file và kết thúc bằng `Patch`; `all` là package patch, không phải module Gradle.
- `patches/src/test/kotlin/...`: contract tests (`*PatchesContractTest.kt`) cùng một số unit test khác (vd `.../facebook/stories/anonymous/SeenFieldReadTest.kt`).
- `extensions/<app>/src/main/java/app/morphe/extension/<app>/...`: mã extension của từng app; `src/test` hiện có ở `gboard`, `instagram`, `messenger`, `tiktok`, `youtube` (tập test CI chạy: xem `.github/workflows/build.yml`).
- `patches-bundle.json`: metadata release (`version`, `download_url`, `public_key`, `description`, ...).
- `.github/workflows/build.yml`: CI duy nhất (PR, push `main`, tag `v*`, manual dispatch) và cổng kiểm tra bundle.
- `.agents/skills/simpleapp-workflow/SKILL.md`: skill quy trình repo (build/test, CI gate, release policy, commit convention).
- Vùng cấm tự ý sửa:
  - `morphe-signing.key` / mọi private key & secret (kể cả in ra log);
  - `gradle/verification-metadata.xml` (checksums — không sửa tay);
  - không bump `version` trong `gradle.properties`, không sửa `patches-bundle.json`, không tag/publish trừ khi owner ra lệnh release rõ ràng;
  - không sửa `.github/workflows` trừ khi task được giao rõ ràng;
  - không sửa file ngoài module/`<app>` liên quan tới task.

## 4. Quy tắc làm việc chung
- **Không commit trực tiếp lên `main`** (vô điều kiện — thay đổi đi qua branch/worktree + PR). Dùng worktree/branch riêng cho từng task khi thay đổi lớn/rủi ro cao hoặc khi task yêu cầu (skill `orchestration`/Orca hoặc công cụ worktree).
- Không sửa file ngoài phạm vi task đã giao. Thiếu thông tin thì dừng và báo orchestrator, không tự đoán mò.
- Mỗi thay đổi phải kèm test hoặc nêu rõ vì sao không thêm test được.
- Không `git push`, không deploy, không xoá dữ liệu khi chưa được duyệt.
- Commit ngắn gọn, theo mẫu của repo: `feat(<app>): ...`, `fix(<app>): ...`, `refactor(<app>): ...`, `chore(<app>): ...`, `build(deps): ...`, `docs(workflow): ...` (vd: `feat(tiktok): thêm patch ẩn quảng cáo`).
- UI strings/resources chỉ tiếng Anh (`values/`), không thêm locale `values-*`.
- Mỗi patch 1 file/class `*Patch` đúng package `app.morphe.patches.<app>.<category>`.
- Tham chiếu skill `simpleapp-workflow` cho lệnh build/test, CI gate, PR/merge và release policy.

## 5. Định nghĩa "xong" (Definition of Done) cho một task
1. Pass test + build theo lệnh chuẩn ở mục 2 (không có lint riêng).
2. Test liên quan pass, kèm bằng chứng (log/test output rút gọn).
3. Không phá vỡ acceptance criteria trong spec.
4. Diff chỉ chứa thay đổi thuộc phạm vi task.

Báo cáo cuối theo mẫu trong `.agents/skills/simpleapp-workflow/SKILL.md` (mục Reporting format): bổ sung branch/worktree, commit hash/PR link (nếu có), CI run URL/status, bundle path/size.
