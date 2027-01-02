# Tam Tinh Native — Hướng dẫn cài đặt, Công nghệ & Đối chiếu nguồn sách (v5.6.26)

Ứng dụng Android thuần **Kotlin + Jetpack Compose + Material 3** (không phụ thuộc Capacitor).

- **Tên ứng dụng:** **Tam Tinh** (*"Đọc báo, sách truyện & xem lịch pháp"*)
- **Phát triển bởi:** **LinMy**
- **Tên gói (`applicationId`):** `com.docdoc.app`
- **Phiên bản:** `5.6.26` (`versionCode = 193`)
- **Hệ điều hành yêu cầu:** **Android 15 trở lên** (`minSdk = 35`)
- **Biểu tượng ứng dụng:** La bàn vàng 3 sao (5 mật độ `mdpi` → `xxxhdpi`, adaptive icon `ic_launcher` & `ic_launcher_round`, nền `#0B121C`)
- **Tổng số tệp trong gói:** **`116` tệp** (`53` `.kt`, `15` `.json`, `15` `.png`, `7` `.ogg`, `6` `.xml`, `5` `.yml`, `4` `.py`, `3` `.kts`, `3` `.java`, `2` `.properties`, `1` `.md`, `1` `.pro`, `1` `.js`)

> **Lưu ý quy chuẩn hiển thị trong ứng dụng:** Dù tài liệu `README.md` này ghi rõ tên sách, tác giả, số trang và phần trích dẫn để tiện bảo trì/tra cứu mã nguồn, **giao diện người dùng bên trong ứng dụng** tuyệt đối tuân thủ: không hiển thị số trang/tập/chương hay ghi chú biên tập nội bộ (`tr.`, `PDF`, `OCR`), mỗi thẻ/mục đặt câu chốt tham khảo và dòng `Nguồn tham khảo từ:` **một lần ở cuối cùng**, và các thẻ tra cứu lịch pháp/tuổi/Tử Vi/La Bàn **chỉ dùng năm Can Chi**.

## 1. Cấu hình công cụ, SDK & Toàn bộ thư viện

- **Gradle:** `9.9.4` (đọc động từ `gradle/wrapper/gradle-wrapper.properties`)
- **Android Gradle Plugin (AGP):** `9.5.3`
- **Kotlin Compose Plugin:** `2.5.0`
- **Java:** `17` (`sourceCompatibility` & `targetCompatibility = JavaVersion.VERSION_17`)
- **SDK:** `compileSdk = 37` (`minorApiLevel = 2`), `targetSdk = 37`, `minSdk = 35`
- **Build Release:** `isMinifyEnabled = true`, `isShrinkResources = true` (kèm `proguard-rules.pro`)
- **Toàn bộ thư viện (`app/build.gradle.kts`):**
  - `androidx.core:core:1.20.0` *(gộp sẵn KTX từ 1.19.0)*
  - `androidx.activity:activity-compose:1.13.1`
  - `androidx.lifecycle:lifecycle-runtime:2.11.1` *(gộp sẵn KTX từ 2.8.0)* *(Lưu ý: **không** khai báo `lifecycle-runtime-compose`, vì vậy toàn bộ code Compose dùng `collectAsState()` từ `androidx.compose.runtime`)*
  - `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0`
  - `androidx.compose:compose-bom:2026.12.00` (`ui`, `ui-tooling-preview`, `material3`)
  - `com.google.android.gms:play-services-cronet:18.1.1` + `org.chromium.net:cronet:500.1.0` (lõi mạng HTTP/2 & HTTP/3 QUIC, tránh trùng namespace `org.chromium.net` trên AGP 9)
  - `com.google.android.gms:play-services-mlkit-text-recognition:19.0.2` (nhận diện chữ OCR cho PDF scan)
  - `com.github.albfernandez:juniversalchardet:2.5.2` (nhận diện bảng mã ngoại ngữ cho tệp `.txt`, tách biệt với bộ giải mã VNI/TCVN3/VISCII tiếng Việt)
  - `org.jsoup:jsoup:1.24.1` (phân tích HTML5 DOM để bóc tách nội dung báo/web chuẩn xác)
  - `junit:junit:4.13.2` (kiểm thử đơn vị `testImplementation`)

## 2. Hướng dẫn Build APK/AAB bằng GitHub Actions (khuyên dùng)

Kho mã nguồn có **4 workflow** tại `.github/workflows/` cùng cấu hình `.github/dependabot.yml`:
- `build.yml` — tự động build Debug APK, chạy toàn bộ Unit Test cho cả `push` lẫn `pull_request` (bỏ qua upload artifact/ký APK trên PR), và build Release APK/AAB đã ký khi đủ Secrets.
- `dependabot-auto-merge.yml` — tự động gắn auto-merge (squash) an toàn cho PR từ `dependabot[bot]` sau khi kiểm tra `build` đạt.
- `giai-nen-zip.yml` — hỗ trợ giải nén gói mã nguồn `.zip` trên GitHub.
- `kiem-tra-bao.yml` — kiểm tra định kỳ các nguồn RSS báo chí (`scripts/check_feeds.py`) và luật bóc bài (`scripts/check_articles.py`).
- `.github/dependabot.yml` — tự động kiểm tra cập nhật Gradle và GitHub Actions kèm thời gian chờ `cooldown`.

### Bước 1: Đưa mã nguồn lên GitHub
1. Giải nén toàn bộ `tam-tinh-native-v5_6_25.zip` vào thư mục gốc của kho mã nguồn (giữ nguyên cấu trúc `.github/`, `app/`, `gradle/`, `scripts/`).
2. Commit và `push` lên nhánh `main`.

### Bước 2: Build Debug APK & chạy Unit Test (không cần chữ ký)
1. Mở tab **Actions** trên GitHub → chọn workflow build ứng dụng.
2. Workflow tự động:
   - Cài **Java 17 (Temurin)**.
   - Đọc động phiên bản Gradle (`9.9.4`) từ `gradle/wrapper/gradle-wrapper.properties`.
   - Chạy **`30` unit test** (8 tệp kiểm thử) bằng `gradle :app:testDebugUnitTest --no-daemon --stacktrace`.
   - Chạy `gradle :app:assembleDebug --no-daemon --stacktrace`.
3. Tải tệp cài đặt tại mục **Artifacts** → **`tam-tinh-native-debug`**.

### Bước 3: Build Release APK & AAB đã ký (tùy chọn)
Vào **Settings → Secrets and variables → Actions** và tạo đủ **4 Secrets**:
- `KEYSTORE_BASE64` (nội dung tệp `.keystore` / `.jks` mã hóa Base64)
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

Khi đủ 4 Secrets, workflow tự động chạy `gradle :app:assembleRelease :app:bundleRelease --no-daemon --stacktrace`, xuất artifact **`tam-tinh-native-release`** (gồm `.apk` và `.aab`) và xóa sạch keystore tạm sau khi build.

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

## 4. Quyền ứng dụng, kiến trúc mã nguồn & công nghệ

### 4.1. `app/src/main/AndroidManifest.xml`
- **Quyền:** `INTERNET`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`.
- **Truy vấn TTS (`<queries>`):** `TTS_SERVICE`, `CHECK_TTS_DATA`, `INSTALL_TTS_DATA`, `GET_SAMPLE_TEXT` (không dùng `QUERY_ALL_PACKAGES`).
- **Bảo mật:** `android:allowBackup="false"`, `android:usesCleartextTraffic="false"`.
- **Activity chính (`.MainActivity`):** `launchMode="singleTask"`, nhận intent chia sẻ văn bản/URL (`ACTION_SEND`, `text/plain`) từ trình duyệt để tự động mở tab **Web**, trích xuất URL sạch và đọc luôn (tắt lời chào khởi động).
- **Dịch vụ nền (`.TtsKeepAliveService`):** `foregroundServiceType="mediaPlayback"`, `exported="false"` (giữ tiến trình không bị hệ thống đóng băng khi khóa màn hình hoặc chạy nền).

### 4.2. Sơ đồ mô-đun Kotlin (`45` tệp chính trong `app/src/main/java/com/docdoc/app/`)
- **Giao diện (`ui/` + `MainActivity.kt`):**
  - `MainActivity.kt` — điều phối màn hình, thanh trên/dưới, nhận `ACTION_SEND`, tích hợp `DiagLogger.logBreadcrumb` & `DiagLogger.recordUiSnapshot`.
  - `FeatureScreens.kt` — các màn hình Báo, Sách, Văn bản, Web, Văn khấn, Tử Vi & Xem tuổi (4 tab: Ngày tốt, Xem tuổi, Hợp tuổi, Lá số), Kinh Dịch, La Bàn & Phong thủy.
  - `SettingsScreen.kt` — Công cụ TTS (Offline thiết bị / Online Google Cloud & Azure), không hiện số đếm bộ đọc/giọng đọc, không có nút Quét lại/Làm mới dư thừa; giữ màn hình sáng; sách đã nghe; Giới thiệu (`Phát triển bởi: LinMy`).
  - `AlmanacSheets.kt`, `SelectorBottomSheet.kt`, `AppIcons.kt`, `AppUiComponents.kt` — thành phần UI Material 3, biểu tượng vector (gồm `AppIcons.PauseBars`), hộp thoại chọn ngày/giờ/công việc và hỗ trợ TalkBack (`contentDescription` + `stateDescription`).
- **Âm thanh & TTS (`core/tts/`, `core/audio/`):**
  - `TtsEngineManager.kt` — quản lý trạng thái phát thống nhất **`TtsPlaybackState`** (`IDLE`, `PLAYING`, `PAUSED`) qua `StateFlow<TtsPlaybackState>` làm nguồn sự thật duy nhất cho nút `Phát ↔ Tạm dừng` trên toàn bộ ứng dụng.
  - `TtsKeepAliveService.kt` (`package com.docdoc.app`) — giữ sống dịch vụ phát âm thanh nền.
  - `OnlineTts.kt`, `OnlineTtsConfig.kt` — hỗ trợ giọng đọc Online Google Cloud & Azure (`vi-VN`, `en-US`, `en-GB`), tự động dự phòng về Offline khi mất mạng/lỗi.
  - `VietnameseDateTimeSpeech.kt` — chuẩn hóa cách đọc ngày/giờ/tháng/năm tiếng Việt theo múi giờ **`GMT+07:00`**.
  - `AudioExporter.kt`, `SynthSfx.kt` — xuất file âm thanh và phát hiệu ứng âm thanh tổng hợp.
- **Mạng, Báo chí & Trích xuất Web (`core/network/`, `core/news/`):**
  - `CronetHttpClient.kt` + `WebViewFetcher.kt` — tải nội dung 3 tầng: (1) Cronet HTTP/2–3 (hỗ trợ `bypassCache = true` gọi `UrlRequest.Builder.disableCache()` & `useCaches = false` cho RSS/cập nhật báo để không dính cache đĩa 10 MB), (2) dự phòng `HttpsURLConnection`, và (3) `WebViewFetcher` khi gặp Cloudflare/JS challenge.
  - `ArticleExtractor.kt` — dùng `Jsoup` + JSON-LD `articleBody` (chỉ ưu tiên khi dài hơn `domBody * 1.4` và `domBody + 200`), giữ lại đoạn văn bản có URL nội tuyến (chỉ xóa phần URL), bóc tách tiêu đề/tác giả/thân bài.
  - `NewsCatalog.kt` — đọc `papers.json` (`21` đầu báo, `117` mục RSS HTTPS — `107` URL khác nhau, `16` chuyên mục). Hỗ trợ tự tải cấu hình từ GitHub (`linmystory/Tam-tinh`) khi mở ứng dụng và mục **Làm mới danh mục** trong menu.
- **Tài liệu, OCR & Thư viện sách (`core/docs/`, `core/ocr/`, `core/library/`):**
  - `DocumentReader.kt`, `LocalBookCache.kt` — đọc PDF, DOCX, TXT, ePub, HTML (giới hạn `TextScreen` nâng lên **`200.000` ký tự**), chia phần tự động với tài liệu dài.
  - `VietnameseEncodingDecoder.kt` — giải mã bảng mã tiếng Việt cổ VNI / TCVN3 / VISCII kết hợp `juniversalchardet` cho ngoại ngữ.
  - `OcrCoordinator.kt`, `PdfOcr.kt` — OCR PDF bằng ML Kit (kiểm tra dung lượng tối đa 60 MB, chữ ký `%PDF-`, phát hiện PDF đặt mật khẩu).
  - `StoryLibrary.kt`, `BookCategories.kt`, `WikisourceClient.kt`, `GutenbergClient.kt`, `ForeignBooksClient.kt`, `ListenedBooksStore.kt` — kho sách/truyện và lịch sử nghe.
- **Chẩn đoán & Nhật ký (`core/diag/`):**
  - `DiagLogger.kt`, `DiagEventTracker.kt` — ghi nhật ký bất đồng bộ, ẩn dữ liệu nhạy cảm, xuất file `.zip` gồm **5 tệp**:
    1. `device_info.txt` — thông tin máy, Android, RAM, cảm biến.
    2. `exit_reasons.txt` — lý do thoát tiến trình từ hệ điều hành (ANR, Native Crash, OOM, LMK, Freezer).
    3. `crash_native.txt` — crash JVM, ngoại lệ đã bắt, cảnh báo StrictMode.
    4. `app_events.txt` — sự kiện ứng dụng, mốc chuyển màn hình `[nav]`, cảnh báo `onTrimMemory`.
    5. `ui_snapshot.txt` — vòng đệm **25 ảnh chụp giao diện gần nhất** (tên màn hình, trạng thái TTS và tối đa 1.800 ký tự văn bản thực tế đang hiển thị).
- **Lưu trữ (`core/storage/`):** `AppStore.kt`, `SecureStore.kt`.
- **Lịch pháp, Tử Vi, Kinh Dịch & La Bàn (`core/tuvi/`, `core/iching/`, `core/compass/`):**
  - `LunarCalendar.kt` — thuật toán Âm lịch Việt Nam (**Hồ Ngọc Đức**, UTC+7), chuẩn chính tả `Tỵ` / `Càn`.
  - `HiepKyAssets.kt`, `RitualCatalog.kt`, `TuViAssets.kt`, `IChingAssets.kt`, `IChingEngine.kt`, `CompassAssets.kt`, `CompassDirections.kt`, `CompassEngine.kt`, `FlyingStarEngine.kt`.

## 5. Cấu trúc chức năng & màn hình chính

- **4 tab chính ở thanh điều hướng đáy:** **Báo**, **Sách**, **Văn bản**, **Web** (nút **Lưu âm thanh** trên thanh tiêu đề; thanh điều khiển **Trước / Sau** chỉ hiển thị ở **Báo** và **Sách**, đồng bộ `TtsPlaybackState`).
- **6 màn hình phụ từ menu `⋮` (ẩn thanh điều hướng đáy, có nút quay lại):**
  - **Văn khấn:** `16` bài văn khấn thuần tiếng Việt, gán ngày âm/dương theo `GMT+07:00`, chia sẻ văn bản sạch, nút `Phát ↔ Tạm dừng`.
  - **Tử Vi & Xem tuổi (4 tab):**
    - **Ngày tốt:** danh sách **21 việc dụng sự** ghim ngay dưới thanh tab, đối chiếu tuổi Can Chi, thần sát, Hỷ thần, chế sát.
    - **Xem tuổi:** thẻ thu gọn **Chọn thông tin xem tuổi**, tách **4 thẻ độc lập** (Bản mệnh & Tuổi Âm lịch, Cung Phi & Bát-Trạch, Sao Cửu Diệu chiếu mệnh, Hạn năm & Xây dựng), mỗi thẻ 1 dòng `Nguồn:` ở cuối.
    - **Hợp tuổi:** thẻ thu gọn **Chọn thông tin hai người** (tự đổi ngày dương sang âm lịch qua `LunarCalendar.evaluateDay` để không sai năm trước Tết), tách **2 thẻ độc lập** (Cung Phi Hôn nhơn & Bát San Giao Hợp) + **Nam can thú Nữ chi**.
    - **Lá số:** hỗ trợ tách bạch 2 hệ **Tân Biên** và **Toàn Thư**, chọn giờ 24h (**`Tý sớm (0h–1h)`** / **`Tý muộn (23h–24h) · +1 ngày`**), các mốc lưu niên/tiểu vận/tiểu hạn dùng năm Can Chi.
  - **Kinh Dịch:** gieo 3 đồng xu `SecureRandom`, âm thanh 3 lớp `iching_cast.ogg`, toàn văn **64 quẻ Ngô Tất Tố** (chữ Hán riêng, Dịch âm & Dịch nghĩa, **Giải nghĩa Trình Di – Chu Hy**, **Lời giới thiệu quẻ**).
  - **La Bàn (2 tab: La bàn & Phong thủy):** thanh 3 nút đáy ghim cố định (**Âm hiệu**, **Khóa hướng / Mở khóa**, **Tự đọc**), nút **Tai nghe nổi** tự hiện khi kết nối tai nghe, **Tam châm**, **24 sơn**, **120 Phân Kim**, **Không Vong**, **Tứ Tượng Loan Đầu**, **Gia chủ & Bát Trạch**, **Bát Sát & Hoàng Tuyền**, **60 Thấu Địa Long**, **72 Xuyên Sơn Long**, **28 Tú**, **36 tầng La Kinh**, **81 cặp Huyền Không Phi Tinh**.
  - **Cài đặt:** **Công cụ TTS** (Offline / Online), **Giữ màn hình luôn sáng**, **Sách & truyện đã nghe**, **Giới thiệu ứng dụng** (*Phát triển bởi: LinMy*).
  - **Chẩn đoán:** xem trạng thái cảm biến/TTS/RAM và xuất file log `.zip` gồm đủ 5 tệp (có `ui_snapshot.txt`).

## 6. Bảng đối chiếu 15 tệp dữ liệu JSON & nguồn sách gốc (tra cứu bảo trì)

| Mục / Tính năng | Tệp JSON (`app/src/main/assets/`) | Mã Kotlin xử lý | Nguồn sách gốc, Tác giả & NXB | Phạm vi trang / Phần dùng trong app & Ghi chú đối chiếu |
| --- | --- | --- | --- | --- |
| **Báo chí (RSS)** | `papers.json` | `NewsCatalog.kt` | Tổng hợp nguồn RSS công khai HTTPS | **21** đầu báo, **117** mục RSS HTTPS (**107** URL khác nhau), **16** chuyên mục. Kiểm tra sống qua `scripts/check_feeds.py` & `kiem-tra-bao.yml`. |
| **Luật bóc bài báo** | `article_rules.json` | `ArticleExtractor.kt` | Luật CSS riêng theo mô hình Miniflux | **21** bộ luật cho **21** đầu báo Việt Nam, kết hợp `Readability.js` nội bộ (`assets/readability/Readability.js`). |
| **Ngày tốt (21 việc & thần sát)** | `hiep_ky_almanac.json` | `HiepKyAssets.kt`, `LunarCalendar.kt` | *Khâm định Hiệp kỷ biện phương thư* — Mai Cốc Thành chủ biên; Vũ Hoàng, Lân Bình dịch (NXB Mũi Cà Mau 1998, dịch từ bản NXB Cổ tịch Thượng Hải 1995) | Đối chiếu từ bản PDF **Tập 1 (979 trang)** & **Tập 2 (1.001 trang)**; tách **21** dụng sự, **58** thần sát, **10** Thiên Can Hỷ thần, **3** quy tắc chế sát và nhóm *Biện ngụy* (Dương Công Kỵ, Tam Nương, Nguyệt Kỵ, Sát Chủ, Thụ Tử, Lỗ Ban Sát, Tội Chỉ). |
| **Xem tuổi (Cửu Diệu, Hoang Ốc, Kim Lâu, Tam Tai, Vận Niên)** | `xem_tuoi_nguyen_ban.json` | `TuViAssets.kt`, `FeatureScreens.kt` | (1) *Ngọc Hạp Chánh Tông — Lập thành dễ hiểu* (Viên-Tài Hà-Tấn-Phát)<br>(2) *Sách Số Coi Tuổi Làm Nhà và Dựng Vợ Gả Chồng* (Chiêm Tinh Gia Huỳnh Liên, Hương Hoa Xuất Bản) | Trích **9/9** sao Cửu Diệu (Huỳnh Liên), **6/6** cung Hoang Ốc, **5/5** trạng thái Kim Lâu (Hà-Tấn-Phát & Huỳnh Liên), Tam Tai & **9/9** năm Vận-niên (Hà-Tấn-Phát). Đã đính chính số ngọn đèn & ngày cúng 5 sao (Thái Dương 12, Vân Hớn 15, Thổ Tú 5, La Hầu 9, Kế Đô 20/ngày 18) theo lệ cổ truyền. |
| **Hợp tuổi (Bát San Giao Hợp & Nam can thú Nữ chi)** | `hop_tuoi_huynh_lien.json` | `TuViAssets.kt`, `FeatureScreens.kt` | *Sách Số Coi Tuổi Làm Nhà và Dựng Vợ Gả Chồng* (Chiêm Tinh Gia Huỳnh Liên, Hương Hoa Xuất Bản); đối chiếu bổ sung tài liệu *Thiên Can Thú Địa Chi* (7 trang) & bản tổng hợp cổ truyền | Đối chiếu PDF gốc **`coi-tuoi-lam-nha_trang-15-47.pdf` (33 trang, tương ứng trang 15–47 của sách)**. Đủ **64/64** cặp Bát San Giao Hợp (đính chính 3 lỗi in tên cung: Cấn × Tốn, Chấn × Khảm, Đoài × Tốn) và **120/120** cặp Nam can thú Nữ chi. |
| **Cung Phi & Bát-Trạch (Xem tuổi, Hợp tuổi, La bàn)** | `bat_trach_minh_canh.json` | `TuViAssets.kt`, `CompassEngine.kt`, `FeatureScreens.kt` | *Kim-Oanh-Ký: Bát-Trạch Minh-Cảnh* — Thái-Kim-Oanh (Bình-Dương, 1964) | Trích từ bản scan **`BatTrachMinhCanh_059cf60d1f.pdf` (131 trang)**, in lần thứ nhứt năm 1964, **đã áp dụng Bản Đính-Chánh cuối sách (trang 130)**. Đủ 8 cung `kuaInfo` và 8×8 `duNienTable`. |
| **Lá số Tử Vi — dữ liệu nền & quy tắc an sao** | `tuvi_data.json` | `TuViAssets.kt`, `LunarCalendar.kt` | Tách bạch 2 hệ: (1) *Tử Vi Đẩu Số Tân Biên* (Vân Đằng Thái Thứ Lang, 1956) & *Toàn Tập* (Quách Ngọc Bội dịch); (2) *Tử Vi Đẩu Số Toàn Thư* (Hi Di Trần Đoàn, Vũ Tài Lục dịch, Ngân Hà Thư Xã, 1973) | Gồm `30` Nạp Âm, `12` cung, `10` Tứ Hóa, `8` Bát Trạch, Vòng Thái Tuế/Bác Sĩ, Khôi/Việt, Hóa Linh. Đối chiếu trực tiếp bản PDF Toàn Thư (170 trang): 85 sao gốc La Hồng Tiên + 19 sao Việt truyền thêm (tổng 104 vị). |
| **Tử Vi — Hệ Tân Biên** | `tuvi_tan_bien.json` | `TuViAssets.kt`, `FeatureScreens.kt` | *Tử Vi Đẩu Số Tân Biên* — Vân Đằng Thái Thứ Lang | Đối chiếu từ **`tu-vi-dau-so-tan-bien-van-dang-thai-thu-lang.pdf` (214 trang)**. Trích 3 phần: **Phần 1** (`lapThanh`, `chuY`), **Phần 2** (`palaces` — 12 cung), **Phần 3** (`vanHan`). |
| **Tử Vi — Hệ Toàn Thư** | `tuvi_toan_thu.json` | `TuViAssets.kt`, `FeatureScreens.kt` | *Tử Vi Đẩu Số Toàn Thư* — Hi Di Trần Đoàn (bản dịch & bình chú Vũ Tài Lục, Ngân Hà Thư Xã, 1973) | Đối chiếu từ **`TuViDauSoToanThu.pdf` (170 trang)**. Trích: *Thập nhị cung luận* (`thapNhiCungIntro`, `palaceDescriptions` — 12 cung), **14** chính tinh *Chư tinh vấn đáp* (`chuTinhVanDap`), *Đắc địa hợp cách / Thất hãm phá cách quyết* (`hopCachQuyet`, `phaCachQuyet`, `hopCachByChi`, `phaCachByChi` — 12 chi), *Nữ mệnh cốt tủy phú* (`nuMenhCotTuyPhu`). |
| **Tử Vi — Từ điển tra cứu nhanh** | `tuvi_guide.json` | `TuViAssets.kt` | Tổng hợp đối chiếu *Tân Biên*, *Toàn Thư* và lịch pháp cổ truyền | Gồm `12` Trực, `28` Sao, `6` Lục Diệu, `12` cung, `14` chính tinh, sao phụ, `4` Tứ Hóa, `12` Tràng Sinh, `5` Cục, `9` Cửu Diệu, `5` Kim Lâu, `6` Hoang Ốc, `8` Du Tinh, thần sát & cách cục. |
| **Kinh Dịch — Cấu trúc 64 quẻ & Nạp Giáp** | `iching_hexagrams.json` | `IChingAssets.kt`, `IChingEngine.kt` | Kinh Dịch cổ truyền (tổng hợp cấu trúc quái/hào) | Tóm tắt **64** quẻ, **8** quái, **6** hào, Nạp Giáp và Bát Cung Thế/Ứng phục vụ gieo quẻ nhanh. |
| **Kinh Dịch — Toàn văn 64 quẻ Ngô Tất Tố** | `iching_ngo_tat_to.json` | `IChingAssets.kt`, `FeatureScreens.kt` | *Kinh Dịch trọn bộ* — Ngô Tất Tố dịch và chú giải (NXB Văn Học) | Đối chiếu từ **`KinhDichNgoTatTo.pdf` (938 trang)**. Toàn văn **64/64 quẻ** kèm chữ Hán, Dịch âm, Dịch nghĩa, Giải nghĩa Trình Di – Chu Hy. Đã khôi phục 20 hào thiếu do lỗi OCR tiêu đề gốc và sửa sạch ghi chú nội bộ tại **hào Sơ Cửu, Quẻ 43 (Quải)**. |
| **Văn khấn cổ truyền** | `rituals_verbatim.json` | `RitualCatalog.kt`, `FeatureScreens.kt` | *Văn khấn cổ truyền Việt Nam* & nghi lễ gia truyền (*Thọ Mai Gia Lễ*) | **16** bài văn khấn thuần tiếng Việt kèm hướng dẫn khấn/lạy (`bowNote`), tự điền năm/tháng/ngày Can Chi theo `GMT+07:00`. |
| **La Bàn Phong Thủy — 36 tầng La Kinh** | `compass_fengshui.json` | `CompassAssets.kt`, `CompassDirections.kt`, `CompassEngine.kt` | (1) *La Kinh Thấu Giải* (羅經透解) — Vương Đạo Hanh (1823), bản dịch TT Nghiên cứu Lý học Đông phương (3/2009)<br>(2) *La Kinh Luận Giải* (`La_kinh_lun_gii.pdf`, **149 trang**)<br>(3) *Dương Trạch Tam Yếu* — Triệu Cửu Phong (1786)<br>(4) *Bát Trạch Chánh Tông* (`bat_trach_chanh_tong.pdf`, **177 trang**) | Gồm **36** tầng La Kinh, **24** sơn, **60** Thấu Địa Long, **72** Xuyên Sơn Long, **28** Tú, **8** quái, **4** Tứ Tượng Loan Đầu, **5** mức Không Vong, **Bát Sát & Hoàng Tuyền**. |
| **La Bàn — Huyền Không Phi Tinh** | `flying_star_data.json` | `FlyingStarEngine.kt`, `FeatureScreens.kt` | *Huyền Không Phi Tinh* — Bình Nguyên Quân (dẫn *Thẩm Thị Huyền Không Học*) | Đối chiếu từ **`HuyenKhongPhiTinh.pdf` (8 trang)** & **`HuyenKhongPhiTinh1.pdf` (66 trang)**. Gồm **9** sao và trọn bộ **81** cặp Sơn–Hướng (`"11"`–`"99"`). |

## 7. Tài nguyên âm thanh & Bộ kiểm thử tự động

- **`7` tệp âm thanh Ogg Vorbis (`app/src/main/res/raw/`):**
  `iching_cast.ogg`, `kv_tieu.ogg`, `kv_dai.ogg`, `tt_bac_huyen_vu.ogg`, `tt_dong_thanh_long.ogg`, `tt_nam_chu_tuoc.ogg`, `tt_tay_bach_ho.ogg`.
- **`8` tệp kiểm thử đơn vị (`app/src/test/java/com/docdoc/app/` — tổng `30` `@Test`):**
  - `ArticleExtractorTest.kt` (`1` test)
  - `IChingAndFlyingStarTest.kt` (`5` test)
  - `LunarCalendarCanonicalTest.kt` (`4` test)
  - `SunMoonCalculatorTest.kt` (`3` test)
  - `TuViCanonicalTest.kt` (`5` test)
  - `VietnameseDateTimeSpeechTest.kt` (`3` test)
  - `VietnameseEncodingAndChapterTest.kt` (`5` test)
  - `VietnameseOcrCleanerTest.kt` (`4` test)

## 8. Kịch bản kiểm tra nhanh sau khi cài đặt

1. **Cài đặt TTS:** mở **Cài đặt → Công cụ TTS**, kiểm tra chuyển đổi **Offline** và **Online** (`vi-VN` / `en-US` / `en-GB`), bấm **Nghe thử Online** và xác nhận dòng **`Phát triển bởi: LinMy`** ở mục **Giới thiệu ứng dụng**.
2. **Đọc báo & chia sẻ Web (`ACTION_SEND`):** mở **Báo** (không còn số đếm tờ báo thừa trên nhãn), nghe trọn **Tiêu đề → Sapo + nội dung → Tác giả**; từ Chrome/trình duyệt chia sẻ một bài viết sang **Tam Tinh** để kiểm tra tự mở **Web** và đọc ngay.
3. **Sách & Văn bản:** mở một chương truyện hoặc PDF (hỗ trợ tối đa **200.000** ký tự ở tab **Văn bản**) có giờ/ngày (`21:30`, `18h45`, `31/12/2026`) để xác nhận đọc tiếng Việt tự nhiên và nút **`Phát ↔ Tạm dừng`** hoạt động mượt.
4. **Kinh Dịch:** gieo quẻ để nghe hiệu ứng 3 lớp khớp lúc hiện quẻ, kiểm tra **Quẻ 43 (Quải) hào Sơ Cửu** sạch hoàn toàn ghi chú OCR/PDF, mở rộng **Giải nghĩa Trình Di – Chu Hy**.
5. **Tử Vi & La Bàn:** kiểm tra 4 tab Tử Vi (**21** việc dụng sự ở **Ngày tốt**, **4** thẻ độc lập ở **Xem tuổi**, **2** thẻ độc lập ở **Hợp tuổi**, **Tân Biên / Toàn Thư** tách bạch, chỉ dùng năm Can Chi); mở **La Bàn → Phong thủy** kiểm tra **36 tầng La Kinh**, **81 cặp Phi Tinh** và thanh 3 nút đáy ghim cố định.
6. **Chẩn đoán & Nhật ký:** mở **Chẩn đoán**, xuất file `.zip` và kiểm tra đủ **5 tệp** gồm `device_info.txt`, `exit_reasons.txt`, `crash_native.txt`, `app_events.txt` (có mốc `[nav]`) và **`ui_snapshot.txt`** (chụp nội dung màn hình đang hiển thị).

## Cập nhật v5.4.3 (`versionCode = 150`)
- Thêm `app/src/main/assets/article_rules.json` (luật CSS bóc tách riêng theo mô hình Miniflux cho đủ 21 đầu báo Việt Nam, cập nhật nóng từ `trang-thai/article_rules.json`).
- Nâng cấp `ArticleExtractor.kt` lên kiến trúc lai 2 tầng: Tầng 1 áp dụng luật CSS riêng của từng báo (chỉ xoá `remove` selector của báo đó), Tầng 2 loại node ẩn (`hidden`/`display:none`/`visibility:hidden`), bảo vệ khung bài trong `pruneNoiseNodes`, chấm điểm Readability + fallback DOM nguyên bản + JSON-LD.
- Thêm `scripts/check_articles.py` và nối vào `.github/workflows/kiem-tra-bao.yml` để tự xuất bản `trang-thai/article_rules.json` và cảnh báo khi bài báo mới nhất tụt ngắn bất thường.

### v5.4.4 (versionCode 151)
- **Xem tuổi 2 tầng mạch lạc & chính xác tuyệt đối**:
  - Bổ sung chọn **Giờ sinh** (tách rõ *Không rõ giờ*, *Giờ Tý sớm 0h–1h*, và *Giờ Tý muộn 23h–24h · +1 ngày*) và hiển thị đầy đủ trụ Can Chi **năm, tháng, ngày, giờ** (không tự suy diễn khi chưa rõ giờ).
  - Thiết kế lại 4 thẻ (*Tổng quan & Bản mệnh*, *Cung Phi & Hướng nhà*, *Sao Cửu Diệu chiếu mệnh*, *Hạn năm & Xây dựng*) theo **2 tầng**: tầng trên (hiển thị mặc định & đọc TTS) là **văn xuôi tiếng Việt mượt mà, dễ hiểu** tổng hợp đúng từ dữ liệu tính toán của riêng tuổi đó; tầng dưới (mở bằng *Xem nguyên văn sách gốc*) giữ **100% nguyên văn sách cổ** kèm duy nhất dòng `Nguồn:` ở cuối thẻ.
  - Khóa biên `tuoiMu <= 0` cho `checkKimLau` và `vanNienKey` để tránh sai lệch khi năm xem nhỏ hơn năm sinh.

### v5.4.5 (versionCode 152)
- **Xem tuổi liền mạch hơn**: Gom toàn bộ nút & nội dung *Xem nguyên văn sách gốc* xuống **duy nhất 1 thẻ ở cuối cùng** sau cả 4 thẻ văn xuôi (*Tổng quan & Bản mệnh*, *Cung Phi & Hướng nhà*, *Sao Cửu Diệu chiếu mệnh*, *Hạn năm & Xây dựng*). Khi đọc hoặc vuốt TalkBack từ trên xuống dưới không còn bị nút nguyên văn chen giữa các thẻ.

### v5.4.6 (versionCode 153)
- **Hoàn thiện chuẩn văn xuôi 2 tầng liền mạch cho toàn bộ mục còn lại**:
  - **Ngày tốt**: Tách tầng văn xuôi mượt mà (tự đọc TTS) ở trên, gom toàn bộ thần sát, 12 canh giờ và dòng `Nguồn:` xuống duy nhất 1 nút mở rộng ở cuối.
  - **Hợp tuổi**: Chuyển toàn bộ các thẻ (*Cung Phi & Hôn nhân*, *Bát San Giao Hợp*, *Ngũ Hành Nạp Âm/Can Chi*, *Tổng hợp tham khảo X/10*, *Nam can thú Nữ chi*) sang văn xuôi tiếng Việt mượt mà liền mạch (không nút chen giữa), gom toàn bộ nguyên văn sách gốc + `Nguồn:` xuống duy nhất 1 thẻ ở dưới cùng.
  - **Lá số Tử Vi**: Sửa lỗi **văng ứng dụng (crash)** khi chọn *Giờ Tý muộn (23h–24h · +1 ngày)* (`birthHourIdx == 12`) chuyển từ tab Xem tuổi sang Lá số; đồng bộ tính Kim Lâu / Hoang Ốc / Tam Tai / Cửu Diệu theo đúng `chartLunarYear` (an toàn cả đêm Giao Thừa); mượt hóa giọng đọc TTS tổng quan lá số.

### v5.4.7 (versionCode 154)
- **Hoàn thiện Kinh Dịch & rà soát toàn diện toàn ứng dụng**:
  - **Kinh Dịch**: Mở đầu bằng đoạn văn xuôi mạch lạc tóm tắt quẻ chính, số hào động và quẻ biến; **bỏ lặp TTS** (chỉ đọc 1 mạch bản dịch Ngô Tất Tố, không đọc đúp lời quẻ chính hai lần); dời nút *Xem nguyên văn chữ Hán* và mục *Bát cung, Thế–Ứng & Quẻ liên quan* xuống phía cuối để mạch đọc tiếng Việt hoàn toàn liền mạch.
  - **Rà soát toàn bộ `birthHourIdx`**: Vá nốt lỗi **văng ứng dụng (`IndexOutOfBoundsException`)** còn sót lại trong hộp thoại chọn *Ngày giờ người xem* của tab **Lá số Tử Vi** khi `birthHourIdx == 12` (giờ Tý muộn).
  - **Kiểm tra toàn dự án**: Đã rà cú pháp lexer toàn bộ tệp `.kt` và kiểm tra không còn rò rỉ số trang/tập/chương trên giao diện người dùng hay tệp dữ liệu.

### v5.4.8 (versionCode 155)
- **Đối chiếu các nền tảng Tử Vi lớn & đồng bộ hoàn toàn hiển thị ↔ giọng đọc**:
  - **Tổng quan Lá số Tử Vi**: Hiển thị trực tiếp thẻ **văn xuôi mạch lạc** ngay trên màn hình (khớp 100% với giọng đọc TTS), bổ sung phân tích **tương quan Ngũ hành Mệnh ↔ Cục** (*Cục sinh Mệnh / Mệnh sinh Cục / Đồng hành / Mệnh khắc Cục / Cục khắc Mệnh*), gom toàn bộ thông số kỹ thuật thô xuống duy nhất 1 thẻ mở rộng bên dưới.
  - **Bảo vệ biên phòng thủ**: Khóa `coerceIn(0, 11)` trên toàn bộ truy cập `LunarCalendar.CHI` và `LunarCalendar.HOUR_RANGES` trong `FeatureScreens.kt`.

### v5.4.9 (versionCode 156)
- **Hoàn thiện văn xuôi liền mạch cho tab Phong thủy (La bàn)**:
  - Giữ nguyên **tab La bàn** gọn nhẹ để xoay máy đo nhanh; giữ nguyên **100% dữ liệu, nguyên tắc và bảng tra sách gốc** bên dưới (Tam Châm, 120 Phân Kim, Đo 3 điểm, Tứ Tượng Loan Đầu & 28 Tú, Bát Trạch, Huyền Không Phi Tinh, Bát Sát & Hoàng Tuyền, 60/72 Long, 36 tầng).
  - Bổ sung thẻ **Tổng quan phong thủy** viết bằng **văn xuôi tiếng Việt mượt mà** ngay đầu tab *Phong thủy* (chạm đọc liền mạch một lượt), tổng hợp đúng dữ liệu đang đo: *Tọa/Hướng, chính hướng hay Không Vong, đánh giá Bát Trạch theo gia chủ, 4 mặt Tứ Tượng Loan Đầu, Huyền Không Phi Tinh và cảnh báo Bát Sát*.

### v5.5.0 (versionCode 157)
- **Bản kiểm toán toàn diện**: Sửa lỗi lặp từ `nên nên tránh` → `cần tránh` trong thẻ *Tổng quan phong thủy* (La bàn); xác nhận **48/48 tệp `.kt`** sạch lỗi cú pháp, **15/15 tệp JSON** hợp lệ, **109 tệp** kèm `.github/` đầy đủ và CRC sạch.

### v5.5.1 (versionCode 158)
- **Sửa lỗi giữ tên chương gốc cho sách PDF & ePub (`DocumentReader.kt`)**: Chỉ tự chia thành `Phần 1, Phần 2...` khi sách **thực sự không có tiêu đề chương nào** (`!foundHeading`). Mọi sách đã có chương rõ ràng sẽ giữ nguyên **100% tên chương gốc** (chỉ gắn `(1)`, `(2)` khi 1 chương dài hơn 48.000 ký tự để tránh tràn bộ nhớ TTS).

### v5.5.2 (versionCode 159)
- Thêm `VietnameseOcrCleaner.kt` (lọc lỗi OCR bảo thủ offline, giữ nguyên từ cổ & Hán-Việt, Whitelist Tử Vi/Kinh Dịch/Phong Thủy/Can Chi).
- Thêm tiền xử lý kéo giãn tương phản histogram trước OCR trong `PdfOcr.kt` và công tắc **Lọc lỗi OCR bảo thủ** trong `SettingsScreen.kt` (mặc định bật).
- Thêm `VietnameseOcrCleanerTest.kt`.

### v5.5.3 (versionCode 160)
- Tách danh sách chương thành màn hình toàn phần độc lập `FullScreenChapterPickerDialog` cho cả `BooksScreen` và `DocumentScreen`.
- Ẩn hoàn toàn thanh `‹ Trước | Tạm dừng/Phát | Tiếp ›` và nút thừa khi chọn chương; bấm chương phát ngay và tự động đóng; giữ nguyên `autoNextChapter`.

### v5.5.4 (versionCode 161)
- Sửa `Calendar.set(birthYear, birthMonth - 1, safeBirthDay, 12, 0, 0)` cho giờ Tý muộn (+1 ngày) ở Lá số Tử Vi.
- Đồng bộ `chartTuoiMu` theo `LunarCalendar.tuoiMu(...)` và đổi dòng `Tứ Hóa Lưu Niên` sang năm Can Chi.
- Thêm `LunarCalendarCanonicalTest.kt` (kiểm chứng Tết 2024–2027, tháng 6 nhuận 2025, ngày 01/01/2027).

### v5.5.5 (versionCode 162)
- Khóa kín nốt nhánh `overviewProse` khi `chartTuoiMu <= 0` trong tab Lá số Tử Vi.
- Đồng bộ lại phiên bản và nhật ký thay đổi trong `README.md`.

### v5.5.6 (versionCode 163)
- Thay âm thanh hướng **Bắc — Huyền Vũ** (`res/raw/tt_bac_huyen_vu.ogg`) bằng mẫu sóng nước êm **Calm ocean waves** của SamsterBirdies (Freesound `578524`, giấy phép **CC0 1.0**).
- Cắt đoạn sóng êm 1,25 giây (t=21,50s), lọc ấm (`highpass 55 Hz`, `lowpass 3800 Hz`) chống chát trên loa điện thoại, fade-in/fade-out mềm, cân âm lượng (-14,0 dB) ngang với Thanh Long / Chu Tước / Bạch Hổ.

### v5.5.7 (versionCode 164)
- Rà soát đồng bộ âm thanh và giọng nói La bàn 100%: hủy trực tiếp `pendingSecondRunnable` trong `SynthSfx.stopActiveSounds()` để không còn callback chờ 380 ms khi thoát màn hình hoặc chuyển sang cảnh báo Không Vong.

### v5.5.8 (versionCode 165)
- Sửa lỗi biên dịch Kotlin ở `FeatureScreens.kt` (dòng 4632): tách `ncQuoteSuffix` và thoát dấu ngoặc kép `\"$q\"` trong phần *Nam can thú Nữ chi* của tab Hợp tuổi.

### v5.5.9 (versionCode 166)
- Sửa bộ ghép chữ đơn giãn cách trong `VietnameseOcrCleaner.kt` (lỗi test `preservesShortPairsAndRomanNumerals` do `"a e ở"` bị ghép thành `"aeở"`): yêu cầu cụm chữ đơn phải có ít nhất 1 phụ âm tiếng Việt (`bcdđghklmnpqrstvx`).

- **v5.6.26 (`versionCode = 193`)**: Sửa lỗi **La bàn** không tắt cảm biến khi rời màn hình (`rememberUpdatedState` trong `CompassScreen`); đưa `lastHandledShareSeq` và văn bản dán **Văn bản** (`TextScreen`) lên `MainActivity` kèm `rememberSaveable` cho tab hiện tại/`lastPrimaryTab` để tránh tải lại link chia sẻ và không mất văn bản khi đổi tab hoặc xoay máy; cải thiện TalkBack hộp thoại **Lưu âm thanh** (`toggleable` cả hàng); thêm `ImeAction.Go`/`Search` cho ô URL và tìm sách; ẩn ký tự khóa API (`PasswordVisualTransformation`); bổ sung che `token=`/`access_token=`/`secret=` trong `DiagLogger`; chuyển xuất ZIP nhật ký sang `Dispatchers.IO`; đồng bộ `README.md` và tên bước CI trong `build.yml`.
- **v5.6.25 (`versionCode = 192`)**: Sửa lỗi biên dịch ký tự thoát bất hợp pháp `Regex("\s+")` → `Regex("\\s+")` ở `ArticleExtractor.kt` dòng 215 (từ tệp người dùng gửi); đã quét toàn bộ 53 tệp `.kt` xác nhận còn `0` lỗi escape.
- **v5.6.24 (`versionCode = 191`)**: Hoàn thiện giao diện và TalkBack — thêm `.imePadding()` ở khung `Scaffold` (`MainActivity.kt`), `maxLines = 1, overflow = TextOverflow.Ellipsis` cho `TopAppBar` & `NavigationBarItem`, `heightIn(min = 48.dp)` mặc định cho `ClickButton` / `ClickOutlinedButton`, nhãn `contentDescription` cho nút `‹`/`›` chọn chuyên mục ở `NewsScreen`, và đồng bộ `README.md`.
- **v5.6.23 (`versionCode = 190`)**: Sửa dứt điểm lỗi **Lưu âm thanh** rò rỉ chương sách sang tab Văn bản/Web/Báo (`MainActivity.kt` xóa sạch `saveItems`/`selectedSaveIdx`/`showSaveDialog` mỗi khi đổi tab), thêm `AppScreen.TEXT` vào `singleOnlyScreen`, và bỏ tự động tích chọn hết chương khi mở hộp thoại lưu ở **Đọc sách**.
- **v5.6.22 (`versionCode = 189`)**: Sửa lỗi biên dịch `remember(articles)` → `remember(items)` ở `NewsScreen`, đồng bộ dự phòng tóm tắt/tiêu đề và kiểm tra rỗng/TTS ở nhánh chuyển bài `transportStepSeq`, chỉnh dòng trạng thái `TextScreen` về đúng `200.000 ký tự`.
- **v5.6.21 (`versionCode = 188`)**: Bỏ nhánh `HttpsURLConnection` tải lặp thứ 4 ở `NewsCatalog.kt` (tránh chờ thêm và giữ khóa HTTPS-only redirect), cập nhật `WIKIMEDIA_UA` sang `linmystory/Tam-tinh`, đổi tên cache ePub ở `ForeignBooksClient.kt` sang SHA-256 rút gọn 16 ký tự hex.
- **v5.6.20 (`versionCode = 187`)**: Sửa lỗi biên dịch `Text(...)` 2 chuỗi liền nhau ở thẻ Bát Sát & Hoàng Tuyền (`FeatureScreens.kt`), sửa chính tả `"phạ cung"` → `"phạm cung"` (`CompassAssets.kt`), bổ sung câu chốt tham khảo trước `Nguồn tham khảo từ:` ở Kinh Dịch và La bàn.
- **v5.6.19 (`versionCode = 186`)**: Hoàn thiện rà soát **Xem tuổi** (`isLateTy` trong `baseResetKey`, khử lặp câu chốt), **Hợp tuổi** (bổ sung câu chốt trước dòng nguồn) và **Lá số** (`safeChartHourChi`/`useLateTyNextDay` trong key `remember`, đảm bảo câu chốt và nguồn trên cả thẻ Đại vận *Tân Biên* và *Toàn Thư*).
- **v5.6.18 (`versionCode = 185`)**: Gom **Ngày tốt** thành 1 thẻ văn xuôi duy nhất khớp TTS 1-1, tách rõ chế độ `Xem chung` (tự đối chiếu 21 quy tắc Hiệp kỷ) và chọn từng việc, sửa ID `"dung_cot"` → `"cat_xa"` (`HiepKyAssets.kt`), chuẩn hóa toàn bộ dòng nguồn sang `Nguồn tham khảo từ:` (phân cách bằng dấu phẩy).
- **v5.6.17 (`versionCode = 184`)**: Thêm nhánh `pull_request: branches: [ main ]` vào `.github/workflows/build.yml` và chặn upload artifact/ký APK trên PR để chạy kiểm tra `build` an toàn.
- **v5.6.16 (`versionCode = 183`)**: Bổ sung quy tắc `cooldown` vào `.github/dependabot.yml` và siết an toàn `.github/workflows/dependabot-auto-merge.yml` (chỉ `gh pr merge --auto --squash` cho `dependabot[bot]`, bỏ lệnh fallback cưỡng bức).
- **v5.6.15 (`versionCode = 182`)**: Nâng cấp các thư viện lên bản ổn định mới nhất (`cronet:500.1.0` thay `cronet-api` cũ, `core:1.20.0`, `lifecycle-runtime:2.11.1`, `juniversalchardet:2.5.2`).
- **v5.6.8 (`versionCode = 175`)**: Nâng cấp lõi tính lịch âm dương thiên văn trong `LunarCalendar.kt` lên chuỗi đầy đủ **Jean Meeus (*Astronomical Algorithms*, Ch. 49: 25 số hạng Mặt Trăng–Mặt Trời + 14 số hạng nhiễu loạn hành tinh A1..A14 + đa thức ΔT Espenak/Meeus + Ch. 25 kinh độ Mặt Trời biểu kiến có chương động & quang sai)** — sửa dứt điểm sai lệch điểm Sóc sát nửa đêm (như `22/03/2023 00:23 GMT+7` khớp chính xác 0 phút so với NASA). Nới phạm vi năm sinh phụ trong `Ngày tốt` lên `1800..2200`.
- **v5.6.7 (`versionCode = 174`)**: Chuẩn hóa 3 lỗi tinh tế: (1) không tự thêm dấu chấm cuối dòng cho subtitle chương IN HOA trong `reflowPdfParagraphs()` để `isAllCapsSubtitle` luôn ghép đúng tiêu đề 2 dòng; (2) sửa điều kiện tách chương phụ trong `readEpub()` để chương thật không bị đổi nhầm sang `"Phần 1, Phần 2"`; (3) lọc bỏ ký tự đầu dòng OCR thừa khỏi `mergedTitle` và ẩn `summary` RSS trùng lặp với tiêu đề bài báo.
- **v5.6.6 (`versionCode = 173`)**: Chuyển nhánh đọc PDF lớn (`>= 40` trang) trong `DocumentReader.kt` sang **tách chương dạng luồng (`splitPdfPagesByHeadings`)** — nhận diện đúng tên chương gốc của sách (kể cả tiêu đề 2 dòng IN HOA) mà không gây tràn RAM (`OutOfMemoryError`). Nới rộng `isChapterHeading` (`3–120` ký tự, bỏ qua ký tự đầu dòng OCR), hỗ trợ tách nhiều chương trong cùng 1 tệp XHTML của ePub, bỏ ký hiệu `tr.` khỏi tên cụm dự phòng `"Phần 1, Phần 2..."`, và cập nhật chú thích dòng `154` của `ArticleExtractor.kt`.
- **v5.6.5 (`versionCode = 172`)**: Hiển thị thời gian tương đối cho thẻ báo (**Vừa xong**, **X phút trước**, **X giờ trước**, **Hôm qua**, **X ngày trước**, quá 7 ngày hiện `dd/MM/yyyy`) kèm TalkBack tự nhiên; đổi `maybeBlockSubresource` sang so khớp theo `host` cho tên miền quảng cáo; nâng ngưỡng cứu hộ WebView Readability lên `< 700` ký tự hoặc `<= 2` đoạn; siết `isLenient = false` và chặn mốc thời gian lỗi tương lai trong `parsePubDateEpochMs`; bỏ tải lặp `HttpsURLConnection` khi Cronet đã nhận HTTP 200 với XML lỗi.
- **v5.6.4 (`versionCode = 171`)**: Tích hợp trực tiếp **Mozilla Readability.js** chính thức (Apache 2.0, đặt nội bộ tại `app/src/main/assets/readability/Readability.js`) chạy ngay trên cây DOM thật trong `WebViewFetcher`. Bổ sung `shouldInterceptRequest` chặn ảnh/video/phông chữ/quảng cáo/analytics để tăng tốc tải và chờ DOM ổn định (`innerText.length` ngừng tăng) trước khi bóc tách. `ArticleExtractor.fetchAndExtract()` đối chiếu cả luật báo Việt trên DOM thật lẫn kết quả từ Mozilla Readability.js để chọn bản đầy đủ, sạch rác nhất.
- **v5.6.3 (`versionCode = 170`)**: Khắc phục tận gốc lỗi đọc báo chỉ được vài dòng đầu trên cả 21 đầu báo — tự động thử lại bằng WebView ẩn (`CronetHttpClient.fetchViaWebView`) khi HTML thô bóc được `< 550` ký tự, và bổ sung nhánh tách đoạn lá `<div>` / `<br>` trong `ArticleExtractor.extractCleanBlocks`.
- **v5.6.2 (`versionCode = 169`)**: Sửa lỗi lặp từ `Kim Lâu Kim Lâu Thê/Thân/Tử/Súc` trong phần tổng quan Lá số Tử Vi (`FeatureScreens.kt`) phát hiện từ log thực tế Samsung SM-A346E Android 17; bổ sung selector `div.article__body`, `div.cms-body` cho `soha.vn` (`article_rules.json`).
- **v5.6.1 (`versionCode = 168`)**: Rà soát toàn diện 53 tệp Kotlin, 15 JSON, 6 XML và 4 script Python; dọn biến thừa/nhánh chết trong `SunMoonCalculator.kt`, thêm cuộn ngang cho hàng chọn vùng `Nắng & Trăng` khi phóng to chữ, khử trùng lặp `PROTECTED_TOKENS` trong `VietnameseOcrCleaner.kt`.
- **v5.6.0 (`versionCode = 167`)**: Thêm công cụ **Nắng & Trăng** (hướng Mặt Trời, giờ mọc/lặn, pha trăng & hướng Mặt Trăng, đối chiếu hướng đang đo) tính 100% ngoại tuyến theo giờ Việt Nam (không dùng GPS/quyền vị trí), ghim sát cạnh nút **Gia chủ & năm vận** trong **La bàn → Phong thủy**; bổ sung unit test `SunMoonCalculatorTest`.
