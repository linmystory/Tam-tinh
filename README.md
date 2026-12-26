# Tam Tinh Native — Bản hoàn chỉnh v1.1.0 (Kotlin + Jetpack Compose)

Dự án Android thuần chạy song song với bản Capacitor hiện tại (không ghi đè, không làm ảnh hưởng bản `tts-app-v5_4_18.zip`).

## Cấu hình công cụ build
- Kotlin `2.5.0` · AGP `9.4.1` · Gradle `9.8.1`
- `compileSdk = 37`, `targetSdk = 37`, `minSdk = 35` (Android 15+)
- `applicationId = "com.docdoc.app"`
- Không còn bất kỳ phụ thuộc Capacitor nào.

## Các mô-đun lõi đã hoàn thành (Giai đoạn 1)
- `core/audio/`: `WavPcmConverter.java`, `SoftwareSpeed.java`, `SpeedAudioPlayer.java` (giữ nguyên từ bản cũ)
- `core/tts/`: `OnlineTts.kt`, `TtsKeepAliveService.kt`, `TtsEngineManager.kt` (lớp điều phối TTS thuần Kotlin)
- `core/ocr/`: `PdfOcr.kt` (ML Kit OCR)
- `core/storage/`: `SecureStore.kt`
- `core/diag/`: `DiagLogger.kt` (tách từ `DiagLogPlugin.kt`, bỏ Capacitor)
- `core/compass/`: `CompassEngine.kt` (tách từ `CompassPlugin.kt`, bỏ Capacitor)
- `core/network/`: `CronetHttpClient.kt` (tách từ `TtsFileSaverPlugin.kt`, dùng Kotlin Coroutines, `User-Agent: TamTinhAndroid`, timeout tối đa 12 giây)
- `MainActivity.kt`: Màn hình Compose + Material 3 kiểm thử trực tiếp 4 lõi (TTS, La bàn, Cronet, Nhật ký) và **âm thanh chạm hệ thống gốc (`SoundEffectConstants.CLICK`)**.


## Các mô-đun dữ liệu & công cụ nền đã hoàn thành (Giai đoạn 2)
- `core/storage/AppStore.kt` (thay thế `www/store.js` IndexedDB — lưu chữ sách/truyện trong `filesDir/books/` + cài đặt qua `SharedPreferences`)
- `core/diag/DiagEventTracker.kt` (thay thế `www/diag.js`)
- `core/ocr/OcrCoordinator.kt` (thay thế `www/ocr.js` — gọi thẳng `PdfOcrEngine` qua Coroutines `Dispatchers.IO`, không cắt mảnh base64)
- `core/docs/DocumentReader.kt` (thay thế `www/docs.js` — TXT/MD/HTML, DOCX qua `ZipFile`, ePub qua `ZipFile` + `XmlPullParser`, PDF scan qua `OcrCoordinator`)
- `core/tts/OnlineTtsConfig.kt` (thay thế `www/online.js` — khóa API mã hóa AES-256-GCM bằng Android Keystore qua `SecureStore`, đếm ký tự tháng, tải giọng Google/Azure bằng `CronetHttpClient`)


## Các mô-đun báo, sách & truyện đã hoàn thành (Giai đoạn 3)
- `assets/papers.json`: giữ nguyên 22 báo / 112 nguồn RSS HTTPS
- `core/news/NewsCatalog.kt`: nạp danh mục báo, phân tích RSS/Atom bằng `XmlPullParser`, cập nhật cấu hình động từ GitHub
- `core/news/ArticleExtractor.kt`: bóc tách nội dung bài báo sạch qua `CronetHttpClient`
- `core/library/WikisourceClient.kt`: tìm kiếm & đọc chương Wikisource tiếng Việt qua API MediaWiki (`User-Agent: TamTinhAndroid`)
- `core/library/GutenbergClient.kt`: Gutendex JSON API + dự phòng OPDS XML + bỏ giấy phép Gutenberg
- `core/library/StoryLibrary.kt`: 4 nguồn truyện Việt (`tf`, `mtc`, `ttv`, `mth`) kèm tên miền dự phòng và cập nhật động


## Các mô-đun cổ học & âm thanh đã hoàn thành (Giai đoạn 4)
- `core/audio/SynthSfx.kt`: tổng hợp âm thanh offline bằng `AudioTrack` (chuông đồng Tây Tạng 8 hướng + tiếng tung đồng xu Kinh Dịch, không rung)
- `core/compass/CompassDirections.kt`: 8 hướng chính, 24 sơn hướng, quẻ & Ngũ Hành
- `core/iching/IChingEngine.kt`: 64 quẻ Kinh Dịch + gieo 3 đồng xu bằng `SecureRandom` + hào động / quẻ biến
- `core/tuvi/LunarCalendar.kt`: Can Chi, tuổi mụ, Kim Lâu, Hoang Ốc (công thức đã sửa), Tam Tai
- `core/tuvi/RitualCatalog.kt`: trích nguyên văn 12 Quan Hành khiển & 16 nghi lễ Văn khấn kèm ghi chú số lạy và hàm xuất bản chia sẻ tiếng Việt


## Giao diện Jetpack Compose Material 3 đã hoàn thành (Giai đoạn 5)
- `ui/AppUiComponents.kt`: các nút bấm dùng chung phát âm thanh chạm gốc (`SoundEffectConstants.CLICK`) và chia sẻ văn bản thuần
- `ui/FeatureScreens.kt`: 8 màn hình (`Báo`, `Sách`, `Văn bản`, `La bàn nói`, `Kinh Dịch`, `Tử Vi & Xem tuổi`, `Văn khấn` thanh chọn cố định + 2 nút + ghi chú số lạy, `Nhật ký chẩn đoán`)
- `MainActivity.kt`: thanh điều hướng dưới (3 tab chính) + menu `⋮` (5 tính năng mở rộng), kết nối trọn vẹn toàn bộ mô-đun lõi Giai đoạn 1–4

## Lưu ý
- Repo này nên tạo mới (ví dụ `TamTinhNative`) để tránh xung đột với repo Capacitor hiện tại.
- Chưa chuyển giao diện đọc báo, sách truyện, Kinh Dịch, Tử Vi và Văn khấn (sẽ thực hiện ở Giai đoạn 5 (UI Compose hoàn chỉnh)).

## Đã rà soát trước khi đóng gói v1.1.0
- Sửa lỗi phân tích `assets/papers.json` dạng object `{ "papers": [...] }` (đủ 22 báo / 112 RSS).
- Đồng bộ đúng 22 tên chuyên mục `CATEGORY_NAMES` khớp chỉ số 0..21 với `tabs.js`.
- Mở khóa hiển thị đủ 22 báo trong màn hình Báo (bỏ `.take(12)`).
- Nối `onSpeakFinished` từ `TtsEngineManager` sang `RitualScreen` để nút `Dừng đọc` tự quay về `Nghe bài khấn` khi đọc xong.
- Đính kèm biểu tượng ứng dụng `res/mipmap-xxxhdpi/ic_launcher.png` trong `AndroidManifest.xml`.
- Xác nhận 0 tham chiếu Capacitor, 0 `U+FFFD`, toàn bộ tệp Kotlin cân bằng ngoặc chính xác.

## Bản nâng cấp đầy đủ dữ liệu nguyên văn v1.1.0
- `assets/rituals_verbatim.json`: toàn bộ **16 bài Văn khấn nguyên văn** (kèm Hán–Việt ở Giỗ, bản `viOnly` để chia sẻ/sao chép, `bowNote` số lạy, 3 dòng `Nam mô A Di Đà Phật!` đầu & cuối).
- `assets/iching_hexagrams.json`: nguyên văn **64 quẻ Kinh Dịch**.
- `assets/compass_fengshui.json`: nguyên văn **24 sơn hướng**, Bát Trạch & giải nghĩa phong thủy từ `compass.js`.
- `ui/SettingsScreen.kt`: màn hình Cài đặt chọn bộ đọc thiết bị + cấu hình Google Cloud / Azure Speech mã hóa AES-256-GCM qua Android Keystore.
- `TextScreen`: tích hợp chọn tệp TXT/DOCX/ePub/PDF scan (`OpenDocument` → `DocumentReader` / `OcrCoordinator`) và ô tải URL web (`ArticleExtractor`).
- `DiagScreen`: bổ sung nút **Chia sẻ ZIP** (`DiagLogger.shareZip`).
