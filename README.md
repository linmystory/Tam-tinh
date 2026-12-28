# Tam Tinh Native — Hướng dẫn cài đặt & Tài liệu kỹ thuật (v5.2.20)

Ứng dụng Android thuần **Kotlin + Jetpack Compose + Material 3** (không còn phụ thuộc Capacitor).

- **Tên ứng dụng:** **Tam Tinh** (*"Đọc báo, sách truyện & xem lịch pháp"*)
- **Tên gói (`applicationId`):** `com.docdoc.app`
- **Phiên bản:** `5.2.20` (`versionCode = 68`)
- **Hệ điều hành yêu cầu:** **Android 15 trở lên** (`minSdk = 35`)
- **Biểu tượng ứng dụng:** La bàn vàng 3 sao (5 mật độ `mdpi` → `xxxhdpi`, adaptive icon `ic_launcher` & `ic_launcher_round`, nền `#0B121C`)
- **Tổng số tệp trong gói:** **`96` tệp** (`44` `.kt`, `3` `.java`, `8` `.json`, `7` `.ogg`, `6` `.xml`, `15` `.png`, `3` `.kts`, `4` `.yml`, `3` `.py`, `2` `.properties`, `1` `.md`)

## 1. Cấu hình công cụ & thư viện

- **Gradle:** `9.9.4` (đọc động từ `gradle/wrapper/gradle-wrapper.properties`)
- **Android Gradle Plugin (AGP):** `9.5.3`
- **Kotlin Compose Plugin:** `2.5.0`
- **Java:** `17` (`sourceCompatibility` & `targetCompatibility = JavaVersion.VERSION_17`)
- **SDK:** `compileSdk = 37` (`minorApiLevel = 2`), `targetSdk = 37`, `minSdk = 35`
- **Thư viện chính:**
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
1. Giải nén toàn bộ tệp `tam-tinh-native-v5_2_20_final.zip` vào thư mục gốc của kho mã nguồn (giữ nguyên cấu trúc `.github/`, `app/`, `gradle/`).
2. Commit và `push` lên nhánh `main`.

### Bước 2: Build Debug APK & chạy Unit Test (không cần chữ ký)
1. Mở tab **Actions** trên GitHub → chọn **Build Tam Tinh Native APK**.
2. Workflow sẽ tự động:
   - Cài **Java 17 (Temurin)**.
   - Đọc động phiên bản Gradle (`9.9.4`) từ `gradle/wrapper/gradle-wrapper.properties`.
   - Chạy biên dịch `gradle :app:assembleDebug --no-daemon --stacktrace`.
   - Chạy toàn bộ **`19` unit test** bằng lệnh `gradle :app:testDebugUnitTest --no-daemon --stacktrace`.
3. Tải tệp cài đặt tại mục **Artifacts** → **`tam-tinh-native-debug`**.

### Bước 3: Build Release APK & AAB đã ký (tùy chọn)
Vào **Settings → Secrets and variables → Actions** và tạo đủ **4 Secrets**:
- `KEYSTORE_BASE64` (nội dung tệp `.keystore`/`.jks` mã hóa Base64)
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

Khi đủ 4 Secrets, workflow tự động chạy `gradle :app:assembleRelease :app:bundleRelease --no-daemon --stacktrace`, xuất artifact **`tam-tinh-native-release`** (gồm cả `.apk` và `.aab`) và xóa sạch `release.keystore` tạm sau khi build.

### Bước 4: Cài đặt lên điện thoại Android
1. Tải tệp `.apk` về máy và giải nén (nếu tải dạng `.zip` từ GitHub Artifacts).
2. Cấp quyền **Cài đặt ứng dụng không rõ nguồn gốc** cho trình quản lý tệp hoặc trình duyệt.
3. Nhấn tệp `.apk` → **Cài đặt** → **Mở** ứng dụng **Tam Tinh**.

## 3. Build & kiểm thử cục bộ trên máy tính (tùy chọn)

Yêu cầu **JDK 17** và **Gradle 9.9.4** (hoặc mở trực tiếp trong Android Studio):

```bash
gradle :app:assembleDebug :app:testDebugUnitTest --no-daemon --stacktrace
```

Đầu ra APK Debug nằm tại: `app/build/outputs/apk/debug/`.

## 4. Cấu trúc mô-đun & tính năng nổi bật

- `app/src/main/AndroidManifest.xml`:
  - Quyền: `INTERNET`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`.
  - `<queries>` chuẩn `TextToSpeech.Engine`: `TTS_SERVICE`, `CHECK_TTS_DATA`, `INSTALL_TTS_DATA`, `GET_SAMPLE_TEXT` (không cần `QUERY_ALL_PACKAGES`).
  - `android:allowBackup="false"`, `android:usesCleartextTraffic="false"`.
- `MainActivity.kt`: điều hướng các tab chính (`Báo`, `Sách`, `Văn bản`, `Web`) + menu mở rộng (Văn khấn, Tử Vi, Kinh Dịch, La Bàn, Cài đặt, Chẩn đoán) + thanh điều khiển nổi (`‹ Trước` — `⏹ Dừng đọc` — `Sau ›`).
- `core/audio/`: `AudioExporter.kt`, `WavPcmConverter.java`, `SoftwareSpeed.java`, `SpeedAudioPlayer.java`, `SynthSfx.kt` (nạp `SoundPool` với `USAGE_ASSISTANCE_SONIFICATION`, không cướp AudioFocus của TalkBack).
  - **7 tệp âm thanh Ogg Vorbis (`app/src/main/res/raw/`):** `iching_cast.ogg` (3 lớp: *gió huyền không → chuông bát Tây Tạng → 15 nhịp thẻ tre rơi*, `2,3s`), `kv_tieu.ogg`, `kv_dai.ogg`, `tt_bac_huyen_vu.ogg`, `tt_dong_thanh_long.ogg`, `tt_nam_chu_tuoc.ogg`, `tt_tay_bach_ho.ogg`.
- `core/tts/`:
  - `TtsEngineManager.kt`: quét gộp 3 nguồn bộ đọc trên máy; tự giữ luồng đọc không bị ngắt khi chạm màn hình lúc TalkBack đang bật (`isTouchExplorationEnabled`).
  - `VietnameseDateTimeSpeech.kt`: chuẩn hóa **chỉ riêng ngày & giờ** sang tiếng Việt tự nhiên cho TTS/TalkBack trên cả 5 mục (**Báo, Truyện online, Sách PDF/cục bộ, Văn bản, Web**), giữ nguyên 100% từ viết tắt (`UBND`, `BTC`, `TNHH`, `TP.HCM`...) và phân số đứng trơ (`3/4`).
  - `OnlineTts.kt`, `OnlineTtsConfig.kt`, `TtsKeepAliveService.kt`.
- `core/news/`:
  - `NewsCatalog.kt`: `22` báo / `121` nguồn RSS HTTPS / `16` chuyên mục; gửi `Cache-Control: no-cache`, tự giải nén **GZIP** ở nhánh fallback (khắc phục feed **Tiền Phong**), giới hạn luồng đọc an toàn `750 KB` (tránh đứt luồng feed lớn), và **sắp xếp mới nhất lên đầu (`parsePubDateEpochMs`)** cho mọi chuyên mục; kết hợp tự làm mới ngầm `ON_RESUME` (sau ≥ 3 phút, giữ nguyên trạng thái bài đang đọc).
  - `ArticleExtractor.kt`: bóc tách trọn vẹn **Tiêu đề + Sapo + tiêu đề phụ (`<h2>`/`<h3>`) + toàn bộ thân bài (cả câu ngắn ≥ 12 ký tự) + Tác giả** (từ JSON-LD, `<meta>`, khối tác giả HTML, dòng in đậm căn phải) và lọc sạch quảng cáo, tin liên quan, bình luận, chân trang.
- `core/library/`, `core/docs/` & `core/ocr/`: `BookCategories.kt`, `ListenedBooksStore.kt`, `WikisourceClient.kt`, `GutenbergClient.kt`, `ForeignBooksClient.kt`, `StoryLibrary.kt`, `DocumentReader.kt` (TXT/MD/HTML/DOCX/ePub/PDF), `VietnameseEncodingDecoder.kt`, `OcrCoordinator.kt`, `PdfOcr.kt` (ML Kit OCR).
- `core/compass/`: `CompassEngine.kt`, `CompassDirections.kt` (8 hướng, 24 sơn, Tam Nguyên Long, **120 Phân Kim**, **Tam châm La Kinh**, **Tọa–Hướng đối xung**), `FlyingStarEngine.kt` (Huyền Không Phi Tinh năm/tháng/vận), `CompassAssets.kt` (`flyingStarPairMeaning81()`).
- `core/tuvi/`: `LunarCalendar.kt` (Hồ Ngọc Đức UTC+7, **Nguyệt kiến Tiết khí**, **12 canh giờ**, **Lý Thuần Phong**, **Bành Tổ bách kỵ**, **13 ngày Dương Công Kỵ Nhật**, Tam Nương, Nguyệt Kỵ, **30 Nạp Âm** khớp 100%, Kua Bát Trạch, Kim Lâu khớp 100% `KIM_LAU_DETAIL`, Hoang Ốc, Tam Tai), `TuViAssets.kt` (hợp tuổi có Thiên Can Tương Xung, Địa Chi Lục Hại, Du Tinh), `RitualCatalog.kt` (`16` bài thuần tiếng Việt).
- `core/iching/`: `IChingEngine.kt` (gieo 3 đồng xu `SecureRandom`, `64/64` quẻ duy nhất), `IChingAssets.kt` (Bát Cung Thế/Ứng, Quẻ Hỗ/Thác/Tông, Lục Thân, Lục Thú, **quy tắc đọc hào động Chu Hy 0→6 hào**, bộ nạp `ngoTatToHexagram()`/`ngoTatToLine()`).
- `ui/`: `AppUiComponents.kt`, `FeatureScreens.kt` (tích hợp thẻ `NgoTatToHexagramCard` có `contentDescription` cho TalkBack, đồng bộ độ trễ `1.050 ms` khi gieo quẻ khớp tiếng bó thẻ tre rơi), `SettingsScreen.kt`.

## 5. Tài nguyên dữ liệu JSON (`app/src/main/assets/` — `8` tệp)

- `papers.json` — `22` báo / `121` nguồn RSS HTTPS / `16` chuyên mục.
- `iching_hexagrams.json` — tóm tắt `64` quẻ, `8` quái, vị trí `6` hào, Bát Cung Thế/Ứng.
- `iching_ngo_tat_to.json` — toàn văn **64/64 Thoán Từ**, **64/64 Đại Tượng**, **384/384 Hào Từ**, **Dụng Cửu / Dụng Lục** từ *Kinh Dịch trọn bộ* (Ngô Tất Tố; NXB Văn Học), kèm ghi chú `_ocrNotes`.
- `compass_fengshui.json` — **36 tầng La Kinh** (đã chuẩn hóa thứ tự Tầng 25–33), `24` sơn, `60` Thấu Địa Long, `72` Xuyên Sơn Long, `28` Tú, `8` quái, `4` Tứ Tượng, `5` mức Không Vong.
- `flying_star_data.json` — `9` sao và **`81/81` cặp Sơn–Hướng (`"11"`–`"99"`)**.
- `rituals_verbatim.json` — `16` bài văn khấn thuần tiếng Việt.
- `tuvi_data.json` — `30` Nạp Âm, `12` cung, `10` Tứ Hóa, `8` Bát Trạch, `19` sao bổ sung riêng của *Toàn Thư*.
- `tuvi_guide.json` — `12` Trực, `28` Sao, `6` Lục Diệu, `12` cung, `14` chính tinh, `111` sao (gắn nhãn rõ trường phái *Tân Biên* / *Toàn Thư*), `4` Tứ Hóa, `12` Tràng Sinh, `5` Cục, `9` Cửu Diệu, `5` Kim Lâu, `6` Hoang Ốc, `8` Du Tinh.

## 6. Bộ kiểm thử tự động (`app/src/test/` — `5` tệp, `19` `@Test`)

- `ArticleExtractorTest.kt` (`1` test)
- `IChingAndFlyingStarTest.kt` (`5` test)
- `TuViCanonicalTest.kt` (`5` test)
- `VietnameseDateTimeSpeechTest.kt` (`3` test)
- `VietnameseEncodingAndChapterTest.kt` (`5` test)

## 7. Nguồn cổ thư chính thống được đối chiếu

- *Tử Vi Đẩu Số Tân Biên* (Vân Đằng Thái Thứ Lang), *Tử Vi Đẩu Số Toàn Thư* (bản dịch Vũ Tài Lục, Ngân Hà Thư Xã, 1973), *Khâm Định Hiệp Kỷ Biện Phương Thư (Tập 1 & 2)*, *Ngọc Hạp Thông Thư*, *Thọ Mai Gia Lễ*, *Kinh Dịch trọn bộ* (Ngô Tất Tố; NXB Văn Học), *Văn khấn cổ truyền Việt Nam*, và thuật toán Âm lịch Việt Nam (**Hồ Ngọc Đức**, UTC+7).
- *La Kinh Thấu Giải* (Vương Đạo Hanh, 1823), *Dương Trạch Tam Yếu* (Triệu Cửu Phong, 1786), *Bát Trạch Minh Cảnh* (Cố Ngô Tự), *Huyền Không Phi Tinh*.

## 8. Kịch bản kiểm tra nhanh sau khi cài đặt

1. **Cài đặt TTS:** mở **Cài đặt → Bộ đọc trên thiết bị**, bấm **Quét lại** để kiểm tra toàn bộ bộ đọc và giọng đọc trên máy.
2. **Đọc báo & nghe trọn bài:** mở **Tất cả báo** ở bất kỳ chuyên mục nào để xác nhận tin mới nhất từ cả 22 báo lên đầu, ngày giờ hiển thị gọn (`21:07, 28/12/2026`), TalkBack đọc tự nhiên và đọc trọn **Tiêu đề → Sapo + nội dung + mục con → Tác giả**.
3. **Sách, Văn bản & Web:** mở thử 1 chương truyện hiện đại hoặc PDF có `21:30`, `18h45`, `28/12/2026` để xác nhận đọc đúng giờ/ngày nhưng vẫn giữ nguyên viết tắt (`UBND`, `BTC`, `TNHH`) và phân số (`3/4`).
4. **Kinh Dịch:** bấm **Gieo quẻ** để nghe âm thanh 3 lớp *gió huyền không → chuông bát Tây Tạng → bó thẻ tre rơi* khớp khoảnh khắc hiện quẻ (`1.050 ms`); mở khối **Nguyên văn Ngô Tất Tố** xem Thoán Từ, Đại Tượng, 6 Hào Từ và quy tắc đọc hào động Chu Hy.
5. **Tử Vi & La Bàn Phong Thủy:** kiểm tra ngày sát giao tiết (*Lập Xuân / Thanh Minh / Đông Chí*), xem 36 tầng La Kinh, 24 sơn, 120 Phân Kim, Tam châm và 81 cặp Huyền Không Phi Tinh.
