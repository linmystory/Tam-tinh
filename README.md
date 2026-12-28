# Tam Tinh Native — Hướng dẫn cài đặt & Tài liệu kỹ thuật (v5.2.20)

Ứng dụng Android thuần **Kotlin + Jetpack Compose + Material 3** (không còn phụ thuộc Capacitor).

- **Tên gói (`applicationId`):** `com.docdoc.app`
- **Phiên bản:** `5.2.20` (`versionCode = 68`)
- **Hệ điều hành yêu cầu:** **Android 15 trở lên** (`minSdk = 35`)
- **Biểu tượng ứng dụng:** La bàn vàng 3 sao (5 mật độ `mdpi` → `xxxhdpi`, adaptive icon `ic_launcher` & `ic_launcher_round`, nền `#0B121C`)
- **Tổng số tệp trong gói:** `79` tệp (`36` `.kt`, `3` `.java`, `6` `.json`, `6` `.xml`, `15` `.png`, `3` `.kts`, `4` `.yml`, `3` `.py`, `2` `.properties`, `1` `.md`)

## 1. Cấu hình công cụ & thư viện chính xác

- **Gradle:** `9.9.4` (đọc động từ `gradle/wrapper/gradle-wrapper.properties`)
- **Android Gradle Plugin (AGP):** `9.5.3`
- **Kotlin Compose Plugin:** `2.5.0`
- **Java:** `17` (`sourceCompatibility` & `targetCompatibility = JavaVersion.VERSION_17`)
- **SDK:** `compileSdk = 37` (`minorApiLevel = 2`), `targetSdk = 37`, `minSdk = 35`
- **Thư viện:**
  - `androidx.core:core-ktx:1.20.0`
  - `androidx.activity:activity-compose:1.13.1`
  - `androidx.lifecycle:lifecycle-runtime-ktx:2.11.1`
  - `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0`
  - `androidx.compose:compose-bom:2026.12.00` (`ui`, `ui-tooling-preview`, `material3`)
  - `com.google.android.gms:play-services-cronet:18.1.1` + `org.chromium.net:cronet-api:143.7445.0`
  - `com.google.android.gms:play-services-mlkit-text-recognition:19.0.2`

## 2. Hướng dẫn Build APK/AAB bằng GitHub Actions (khuyên dùng)

Quy trình tự động nằm tại `.github/workflows/build.yml` (`Build Tam Tinh Native APK`), tự động chạy khi `push` lên nhánh `main` hoặc chạy thủ công qua `workflow_dispatch`.

### Bước 1: Đưa mã nguồn lên GitHub
1. Giải nén toàn bộ tệp `tam-tinh-native-v5_2_20.zip` vào thư mục gốc của repo (giữ nguyên cấu trúc `.github/`, `app/`, `gradle/`).
2. Commit và `push` lên nhánh `main`.

### Bước 2: Build Debug APK (không cần chữ ký)
1. Mở tab **Actions** trên GitHub → chọn **Build Tam Tinh Native APK**.
2. Workflow sẽ tự động:
   - Cài **Java 17 (Temurin)**.
   - Đọc động phiên bản Gradle (`9.9.4`) từ `gradle/wrapper/gradle-wrapper.properties`.
   - Chạy lệnh `gradle :app:assembleDebug --no-daemon --stacktrace`.
3. Tải file cài đặt tại mục **Artifacts** → **`tam-tinh-native-debug`**.

### Bước 3: Build Release APK & AAB đã ký (tùy chọn)
Vào **Settings → Secrets and variables → Actions** và tạo đủ **4 Secrets**:
- `KEYSTORE_BASE64` (nội dung tệp `.keystore`/`.jks` mã hóa Base64)
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

Khi đủ 4 Secrets, workflow tự động chạy `gradle :app:assembleRelease :app:bundleRelease --no-daemon --stacktrace`, xuất artifact **`tam-tinh-native-release`** (gồm cả `.apk` và `.aab`) và xóa sạch `release.keystore` tạm sau khi build.

### Bước 4: Cài đặt lên điện thoại Android
1. Tải tệp `.apk` về máy và giải nén (nếu tải dạng `.zip` từ GitHub Artifacts).
2. Cấp quyền **Cài đặt ứng dụng không rõ nguồn gốc** cho trình quản lý tệp / trình duyệt.
3. Nhấn tệp `.apk` → **Cài đặt** → **Mở** ứng dụng **Tam Tinh**.

## 3. Build cục bộ bằng máy tính (tùy chọn)

Yêu cầu **JDK 17** và **Gradle 9.9.4** (hoặc mở trực tiếp trong Android Studio):

```bash
gradle :app:assembleDebug --no-daemon --stacktrace
```

Đầu ra APK Debug nằm tại: `app/build/outputs/apk/debug/`.

## 4. Cấu trúc mô-đun thực tế của dự án

- `app/src/main/AndroidManifest.xml`:
  - Quyền: `INTERNET`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`.
  - `<queries>` chuẩn `TextToSpeech.Engine`: `TTS_SERVICE`, `CHECK_TTS_DATA`, `INSTALL_TTS_DATA`, `GET_SAMPLE_TEXT` (không cần `QUERY_ALL_PACKAGES`).
  - `android:allowBackup="false"`, `android:usesCleartextTraffic="false"`.
- `app/src/main/java/com/docdoc/app/MainActivity.kt`: điều hướng 3 tab chính phía dưới (`Báo`, `Sách`, `Văn bản`) + menu mở rộng + thanh nút đọc nổi ngay trên thanh tab giữa (`‹ Trước` — `Dừng đọc` — `Sau ›` cho `Báo`/`Sách`; `Dừng đọc` cho `Văn bản`/Web).
- `core/audio/`: `AudioExporter.kt`, `SynthSfx.kt`, `WavPcmConverter.java`, `SoftwareSpeed.java`, `SpeedAudioPlayer.java`.
- `core/tts/`: `TtsEngineManager.kt` (quét gộp 3 nguồn bộ đọc `tts.engines`, `queryIntentServices(MATCH_ALL | GET_META_DATA)`, `queryIntentActivities(CHECK_TTS_DATA, MATCH_ALL)`), `OnlineTts.kt`, `OnlineTtsConfig.kt`, `TtsKeepAliveService.kt`.
- `core/network/`: `CronetHttpClient.kt`, `WebViewFetcher.kt`.
- `core/news/`: `NewsCatalog.kt` (`22` báo / `121` nguồn RSS HTTPS / `16` chuyên mục), `ArticleExtractor.kt`.
- `core/library/`: `BookCategories.kt`, `ListenedBooksStore.kt`, `WikisourceClient.kt`, `GutenbergClient.kt`, `ForeignBooksClient.kt` (`std`, `ol`, `ia`, `fb`, `ao3`, `rr`), `StoryLibrary.kt` (`tf`, `mtc`, `ttv`, `mth`).
- `core/docs/` & `core/ocr/`: `DocumentReader.kt` (TXT/MD/HTML/DOCX/ePub/PDF), `OcrCoordinator.kt`, `PdfOcr.kt` (ML Kit OCR).
- `core/compass/`: `CompassEngine.kt` (hysteresis tư thế `0.48f`/`0.62f`, cảnh báo nhiễu từ trường `< 20 µT` hoặc `> 65 µT`), `CompassDirections.kt` (8 hướng, 24 sơn, Tam Nguyên Long, **120 Phân Kim**, **Tam châm La Kinh**, **Tọa–Hướng đối xung**, chú giải song ngữ **Hán–Việt + tiếng Việt**), `CompassAssets.kt`.
- `core/tuvi/`: `LunarCalendar.kt` (Hồ Ngọc Đức UTC+7, **Nguyệt kiến Tiết khí**, **12 canh giờ Tý–Hợi + 12 Thần Sát**, **Giờ xuất hành Lý Thuần Phong 6 cung** thứ tự Lịch Việt, **Bành Tổ bách kỵ**, **13 ngày Dương Công Kỵ Nhật**, Tam Nương, Nguyệt Kỵ, Kua Bát Trạch, Kim Lâu, Hoang Ốc chặn tuổi mụ `< 10`, Tam Tai), `TuViAssets.kt`, `RitualCatalog.kt` (16 bài thuần tiếng Việt tách dòng cho TalkBack).
- `core/iching/`: `IChingEngine.kt`, `IChingAssets.kt` (64 quẻ Chu Dịch, gieo 3 đồng xu `SecureRandom`, Nạp Giáp, Thế Ứng).
- `core/storage/` & `core/diag/`: `AppStore.kt`, `SecureStore.kt`, `DiagLogger.kt`, `DiagEventTracker.kt`.
- `ui/`: `AppUiComponents.kt`, `FeatureScreens.kt`, `SettingsScreen.kt` (2 tab `Bộ đọc trên thiết bị` có nút `Quét lại` & `Giọng đọc Online`, dropdown tốc độ/độ cao, thẻ Giới thiệu ứng dụng).
- `app/src/main/assets/`:
  - `papers.json` (`22` báo / `121` nguồn RSS)
  - `compass_fengshui.json` (`24` sơn, `8` quái, `8` sao Bát Trạch, `5` mức Kiêm hướng / Đại Không Vong)
  - `iching_hexagrams.json` (`64` quẻ, `8` quái)
  - `rituals_verbatim.json` (`16` bài văn khấn)
  - `tuvi_data.json` (`30` Nạp Âm, `12` cung, `10` Tứ Hóa, `8` Bát Trạch)
  - `tuvi_guide.json` (`12` Trực, `28` Sao, `6` Lục Diệu, `12` cung, `14` chính tinh, `4` Tứ Hóa, `12` Tràng Sinh, `5` Cục, `9` Cửu Diệu, `5` Kim Lâu, `6` Hoang Ốc, `8` Du Tinh)

## 5. Nguồn cổ thư chính thống được đối chiếu

- **Tử Vi, Lịch Pháp, Kinh Dịch & Văn Khấn:** *Tử Vi Đẩu Số Tân Biên* (Vân Đằng Thái Thứ Lang), *Tử Vi Đẩu Số Toàn Thư* (bản dịch Vũ Tài Lục), *Khâm Định Hiệp Kỷ Biện Phương Thư (Tập 1 & 2)* (Vương Ngọc Đức chủ biên; Lưu Đạo Siêu, Phạm Hồng dịch; NXB Hồng Đức), *Ngọc Hạp Thông Thư* (Thiên Thành; NXB Thanh Hóa, 2021), *Thọ Mai Gia Lễ* (Đức Thành; NXB Hồng Đức, 2022), *Kinh Dịch trọn bộ* (Ngô Tất Tố; NXB Văn Học), *Văn khấn cổ truyền Việt Nam*, và thuật toán Âm lịch Việt Nam (**Hồ Ngọc Đức**, UTC+7).
- **La Bàn & La Kinh Phong Thủy:** *La Kinh Thấu Giải* (Vương Đạo Hanh, 1823; bản Võ Văn Ba / Tuệ Minh, NXB Hồng Đức), *Dương Trạch Tam Yếu* (Triệu Cửu Phong, 1786), *Bát Trạch Minh Cảnh* (Cố Ngô Tự; bản dịch Phan Sáng, NXB Hồng Đức).

## 6. Năm kịch bản kiểm tra nhanh sau khi cài đặt

1. **Cài đặt TTS:** mở **Cài đặt → Bộ đọc trên thiết bị**, bấm **Quét lại** để kiểm tra toàn bộ bộ đọc đã cài trên máy và toàn bộ giọng đọc của từng bộ đọc.
2. **Đọc báo & Sách:** xác nhận thanh trên cùng được ghim cố định khi cuộn, có nút `‹` / `›` chuyển chuyên mục báo và cụm 3 nút `‹ Trước` — `Dừng đọc` — `Sau ›` nổi ngay trên tab giữa.
3. **Lịch & Tử Vi:** kiểm tra ngày sát giao tiết (*Lập Xuân / Thanh Minh / Đông Chí*) để xem song song Tháng âm & Nguyệt kiến Tiết khí, đủ `12` canh giờ, Lý Thuần Phong, Bành Tổ, Dương Công Kỵ Nhật và ghi chú can Canh ở lá số Tử Vi.
4. **Kinh Dịch & Văn Khấn:** gieo quẻ 3 đồng xu (kiểm tra quẻ chủ/biến, Nạp Giáp); mở 1 trong `16` bài văn khấn thuần tiếng Việt và vuốt đọc từng dòng bằng TalkBack.
5. **La bàn & La Kinh:** xác nhận tab **La bàn** chỉ đọc độ + `8` hướng chính; tab **Phong thủy** đọc đủ `24` sơn, **120 Phân Kim**, **Tam châm**, **Tọa–Hướng**, `5` mức Kiêm hướng / Đại Không Vong và chú giải **Hán–Việt + tiếng Việt**.
