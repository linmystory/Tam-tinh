# Tam Tinh Native — Hướng dẫn cài đặt & Tài liệu kỹ thuật (v5.2.51)

Ứng dụng Android thuần **Kotlin + Jetpack Compose + Material 3** (không phụ thuộc Capacitor).

- **Tên ứng dụng:** **Tam Tinh** (*"Đọc báo, sách truyện & xem lịch pháp"*)
- **Phát triển bởi:** **LinMy**
- **Tên gói (`applicationId`):** `com.docdoc.app`
- **Phiên bản:** `5.2.51` (`versionCode = 92`)
- **Hệ điều hành yêu cầu:** **Android 15 trở lên** (`minSdk = 35`)
- **Biểu tượng ứng dụng:** La bàn vàng 3 sao (5 mật độ `mdpi` → `xxxhdpi`, adaptive icon `ic_launcher` & `ic_launcher_round`, nền `#0B121C`)
- **Tổng số tệp trong gói:** **`104` tệp** (`48` `.kt`, `15` `.png`, `11` `.json`, `7` `.ogg`, `6` `.xml`, `4` `.yml`, `3` `.java`, `3` `.kts`, `3` `.py`, `2` `.properties`, `1` `.md`, `1` `.pro`)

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

Quy trình tự động nằm tại `.github/workflows/build.yml`, tự động chạy khi `push` lên nhánh `main` hoặc chạy thủ công qua `workflow_dispatch`.

### Bước 1: Đưa mã nguồn lên GitHub
1. Giải nén toàn bộ tệp `tam-tinh-native-v5_2_51.zip` vào thư mục gốc của kho mã nguồn (giữ nguyên cấu trúc `.github/`, `app/`, `gradle/`).
2. Commit và `push` lên nhánh `main`.

### Bước 2: Build Debug APK & chạy Unit Test (không cần chữ ký)
1. Mở tab **Actions** trên GitHub → chọn workflow build ứng dụng.
2. Workflow tự động:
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

Khi đủ 4 Secrets, workflow tự động chạy `gradle :app:assembleRelease :app:bundleRelease --no-daemon --stacktrace`, xuất artifact **`tam-tinh-native-release`** (gồm cả `.apk` và `.aab`) và xóa sạch keystore tạm sau khi build.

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

## 4. Quyền ứng dụng & cấu trúc giao diện

- **`app/src/main/AndroidManifest.xml`:**
  - Quyền: `INTERNET`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`.
  - `<queries>` chuẩn `TextToSpeech.Engine`: `TTS_SERVICE`, `CHECK_TTS_DATA`, `INSTALL_TTS_DATA`, `GET_SAMPLE_TEXT` (không dùng `QUERY_ALL_PACKAGES`).
  - `android:allowBackup="false"`, `android:usesCleartextTraffic="false"`.
- **4 tab chính ở thanh điều hướng đáy:** **Báo**, **Sách**, **Văn bản**, **Web** (hỗ trợ **Lưu âm thanh** trên thanh tiêu đề).
- **6 màn hình phụ từ menu `⋮` (ẩn thanh điều hướng đáy, có nút quay lại):**
  - **Văn khấn:** `16` bài văn khấn thuần tiếng Việt; nút **Nghe / Dừng** trên thanh tiêu đề.
  - **Tử Vi:** 4 tab (**Ngày tốt**, **Xem tuổi**, **Hợp tuổi**, **Lá số**), bộ chọn ngày/giờ bằng `ModalBottomSheet`, danh sách chọn **Giờ** theo đúng đồng hồ 24h (**`Tý sớm (0h–1h)`** đầu ngày và **`Tý muộn (23h–24h) · +1 ngày`** cuối ngày, tự động cộng +1 ngày theo phép cổ *Tân Biên / Toàn Thư* khi lập lá số), 21 việc dụng sự *Khâm Định Hiệp Kỷ Biện Phương Thư*; nút **Nghe / Dừng** trên thanh tiêu đề.
  - **Kinh Dịch:** gieo 3 đồng xu `SecureRandom`, âm thanh 3 lớp `iching_cast.ogg`, toàn văn **64 quẻ Ngô Tất Tố** (chữ Hán riêng phía trên, Dịch âm & Dịch nghĩa phía dưới, mục mở rộng **Giải nghĩa Trình Di – Chu Hy** và **Lời giới thiệu quẻ**); nút **Nghe / Dừng** chỉ đọc tiếng Việt sạch.
  - **La Bàn:** 2 tab (**La bàn** & **Phong thủy**); thanh 3 nút đáy ghim cố định (**Âm hiệu**, **Khóa hướng / Mở khóa**, **Tự đọc**) + nút **Tai nghe nổi** tự hiện khi kết nối tai nghe; đầy đủ **Tam châm**, **24 sơn**, **120 Phân Kim**, **Không Vong**, **Tứ Tượng Loan Đầu**, **Gia chủ & Bát Trạch**, **Bát Sát & Hoàng Tuyền** (Tầng 3–4 *La Kinh Luận Giải*), **60 Thấu Địa Long**, **72 Xuyên Sơn Long**, **28 Tú**, **36 tầng La Kinh** và **81 cặp Huyền Không Phi Tinh**; nút **Nghe / Dừng** trên thanh tiêu đề.
  - **Cài đặt:** menu **`Công cụ TTS`** ở trên cùng (**Offline trên thiết bị** / **Online Google Cloud & Azure** hỗ trợ `vi-VN`, `en-US`, `en-GB`, tự động chuyển về offline khi lỗi, **Nghe thử Online**, xem/xóa cache), **`Giữ màn hình luôn sáng`**, **`Sách & truyện đã nghe`**, và **`Giới thiệu ứng dụng`** (*Phát triển bởi: LinMy*).
  - **Chẩn đoán:** kiểm tra trạng thái cảm biến, âm thanh và TTS trên thiết bị.

## 5. Tài nguyên dữ liệu & chuẩn hóa lịch pháp

Toàn bộ lịch pháp, giờ/ngày/tháng/năm và đọc thời gian tiếng Việt đều đồng nhất múi giờ **`GMT+07:00`** (thuật toán Âm lịch **Hồ Ngọc Đức**, UTC+7) và chuẩn chính tả Chi/Quái (**`Tỵ`**, **`Càn`**).

**`11` tệp JSON (`app/src/main/assets/`):**
- `papers.json` — `22` báo / `111` URL RSS HTTPS duy nhất / `16` chuyên mục.
- `iching_hexagrams.json` — tóm tắt `64` quẻ, `8` quái, vị trí `6` hào, Bát Cung Thế/Ứng.
- `iching_ngo_tat_to.json` — toàn văn **64 quẻ** *Kinh Dịch trọn bộ* (Ngô Tất Tố; NXB Văn Học), kèm chữ Hán và giải nghĩa Trình Di – Chu Hy.
- `compass_fengshui.json` — **36 tầng La Kinh**, `24` sơn, `60` Thấu Địa Long, `72` Xuyên Sơn Long, `28` Tú, `8` quái, `4` Tứ Tượng, `5` mức Không Vong.
- `flying_star_data.json` — `9` sao và **`81` cặp Sơn–Hướng (`"11"`–`"99"`)**.
- `hiep_ky_almanac.json` — `21` việc dụng sự, `58` mục thần sát, quy tắc chế sát & Hỷ thần theo 10 Thiên Can từ *Hiệp Kỷ Biện Phương Thư*.
- `rituals_verbatim.json` — `16` bài văn khấn thuần tiếng Việt.
- `tuvi_data.json` — `30` Nạp Âm, `12` cung, `10` Tứ Hóa, `8` Bát Trạch và dữ liệu bổ sung.
- `tuvi_tan_bien.json` — trích nguyên bản *Tử Vi Đẩu Số Tân Biên* (Vân Đằng Thái Thứ Lang: Phần 1 Lập thành, Phần 2 12 cung, Phần 3 Vận hạn).
- `tuvi_toan_thu.json` — trích nguyên bản *Tử Vi Đẩu Số Toàn Thư* (Vũ Tài Lục: *Thập nhị cung luận*, 14 chính tinh *Chư tinh vấn đáp*, *Đắc địa hợp cách / Thất hãm phá cách quyết*, *Nữ mệnh cốt tủy phú*).
- `tuvi_guide.json` — `12` Trực, `28` Sao, `6` Lục Diệu, `12` cung, `14` chính tinh, sao phụ, `4` Tứ Hóa, `12` Tràng Sinh, `5` Cục, `9` Cửu Diệu, `5` Kim Lâu, `6` Hoang Ốc, `8` Du Tinh.

**`7` tệp âm thanh Ogg Vorbis (`app/src/main/res/raw/`):** `iching_cast.ogg`, `kv_tieu.ogg`, `kv_dai.ogg`, `tt_bac_huyen_vu.ogg`, `tt_dong_thanh_long.ogg`, `tt_nam_chu_tuoc.ogg`, `tt_tay_bach_ho.ogg`.

## 6. Bộ kiểm thử tự động (`app/src/test/` — `5` tệp, `19` `@Test`)

- `ArticleExtractorTest.kt` (`1` test)
- `IChingAndFlyingStarTest.kt` (`5` test)
- `TuViCanonicalTest.kt` (`5` test)
- `VietnameseDateTimeSpeechTest.kt` (`3` test)
- `VietnameseEncodingAndChapterTest.kt` (`5` test)

## 7. Nguồn cổ thư chính thống được đối chiếu

- *Tử Vi Đẩu Số Tân Biên* (Vân Đằng Thái Thứ Lang), *Tử Vi Đẩu Số Toàn Thư* (bản dịch Vũ Tài Lục, Ngân Hà Thư Xã, 1973), *Khâm Định Hiệp Kỷ Biện Phương Thư (Tập 1 & 2)*, *Ngọc Hạp Thông Thư*, *Thọ Mai Gia Lễ*, *Kinh Dịch trọn bộ* (Ngô Tất Tố; NXB Văn Học), *Văn khấn cổ truyền Việt Nam*, và thuật toán Âm lịch Việt Nam (**Hồ Ngọc Đức**, UTC+7).
- *La Kinh Luận Giải*, *La Kinh Thấu Giải* (Vương Đạo Hanh, 1823), *Dương Trạch Tam Yếu* (Triệu Cửu Phong, 1786), *Bát Trạch Minh Cảnh* (Cố Ngô Tự), *Huyền Không Phi Tinh*.

## 8. Kịch bản kiểm tra nhanh sau khi cài đặt

1. **Cài đặt TTS:** mở **Cài đặt → Công cụ TTS**, thử chuyển đổi **Offline** và **Online** (`vi-VN` / `en-US` / `en-GB`), bấm **Nghe thử Online** và kiểm tra dòng `Phát triển bởi: LinMy` ở mục **Giới thiệu ứng dụng**.
2. **Đọc báo & nghe trọn bài:** mở **Báo** để xác nhận tin mới nhất lên đầu, ngày giờ hiển thị gọn theo `GMT+07:00`, đọc trọn **Tiêu đề → Sapo + nội dung → Tác giả**.
3. **Sách, Văn bản & Web:** mở thử 1 chương truyện hoặc PDF có giờ/ngày (`21:30`, `18h45`, `28/12/2026`) để xác nhận đọc tiếng Việt tự nhiên.
4. **Kinh Dịch:** bấm **Gieo quẻ** để nghe âm thanh 3 lớp khớp khoảnh khắc hiện quẻ; mở rộng **Giải nghĩa Trình Di – Chu Hy** và **Lời giới thiệu quẻ**, thử nút **Nghe / Dừng** trên thanh tiêu đề.
5. **Tử Vi & La Bàn Phong Thủy:** kiểm tra 4 tab Tử Vi (21 việc dụng sự *Hiệp Kỷ*), mở **La Bàn → Phong thủy** xem **Bát Sát & Hoàng Tuyền**, **60 Thấu Địa Long**, **72 Xuyên Sơn Long**, mở rộng **28 Tú** và **36 tầng La Kinh**, kiểm tra thanh 3 nút đáy ghim cố định và nút **Tai nghe nổi** khi cắm tai nghe.
