package com.docdoc.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

data class PdfExtractResult(
    val text: String,
    val pages: Int,
    val textLayerPages: Int,
    val ocrPages: Int,
    val pageTexts: List<String> = emptyList()
)

/**
 * Bộ máy đọc PDF thuần Android:
 * - Ưu tiên trích xuất lớp chữ gốc nhanh bằng Android 15+ (PdfRenderer.Page.getTextContents).
 * - Tự động fallback sang ML Kit OCR khi trang PDF là bản scan, ít ký tự thực (< 40),
 *   hoặc có ảnh lớn kèm rất ít chữ watermark (< 80).
 * - Tự động loại bỏ số trang lẻ, tiêu đề đầu/cuối trang lặp lại và nối dòng gãy câu để TTS đọc mượt.
 */
class PdfOcrEngine(context: Context) {
    private val appCtx = context.applicationContext
    private val recognizerLazy = lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val recognizer get() = recognizerLazy.value

    fun recognizeUri(uri: Uri, onProgress: (page: Int, total: Int) -> Unit = { _, _ -> }): String =
        extractUri(uri) { page, total, _ -> onProgress(page, total) }.text

    fun recognizeFile(file: File, onProgress: (page: Int, total: Int) -> Unit = { _, _ -> }): String =
        extractFile(file) { page, total, _ -> onProgress(page, total) }.text

    fun extractUri(
        uri: Uri,
        includeCombinedText: Boolean = true,
        onProgress: (page: Int, total: Int, isOcr: Boolean) -> Unit = { _, _, _ -> }
    ): PdfExtractResult {
        val tempFile = File(appCtx.cacheDir, "ocr_${UUID.randomUUID()}.pdf")
        try {
            var totalCopied = 0L
            appCtx.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        totalCopied += n
                        if (totalCopied > MAX_BYTES) {
                            throw IllegalArgumentException("PDF quá lớn để đọc")
                        }
                        output.write(buf, 0, n)
                    }
                }
            } ?: throw IllegalStateException("Không mở được tệp PDF")
            DiagLogger.logNative(appCtx, "PdfOcr", "Copied URI to cache: $totalCopied bytes")
            return extractFile(tempFile, includeCombinedText, onProgress)
        } finally {
            try { tempFile.delete() } catch (_: Throwable) {}
        }
    }

    fun extractFile(
        file: File,
        includeCombinedText: Boolean = true,
        onProgress: (page: Int, total: Int, isOcr: Boolean) -> Unit = { _, _, _ -> }
    ): PdfExtractResult {
        if (!file.exists()) throw IllegalArgumentException("Tệp PDF không tồn tại")
        if (file.length() == 0L) throw IllegalArgumentException("Tệp PDF rỗng")
        if (file.length() > MAX_BYTES) throw IllegalArgumentException("PDF quá lớn để đọc (tối đa 60 MB)")
        if (!hasValidPdfHeader(file)) {
            throw IllegalArgumentException("Tệp này không đúng định dạng PDF hoặc đã bị hỏng.")
        }

        val safeCleanupEnabled = AppStore(appCtx).getInt(VietnameseOcrCleaner.PREF_KEY_ENABLED, 1) == 1
        val rawPages = mutableListOf<String>()
        var totalPages = 0
        var textLayerPages = 0
        var ocrPages = 0
        var skippedPages = 0

        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = renderer.pageCount
                    totalPages = count
                    DiagLogger.logNative(appCtx, "PdfOcr", "Opened PdfRenderer: $count pages, ${file.length()} bytes")
                    if (count <= 0) {
                        throw IllegalStateException("Tệp PDF không có trang nào đọc được.")
                    }
                    for (index in 0 until count) {
                        val pageText = try {
                            renderer.openPage(index).use { page ->
                                val nativeText = try {
                                    page.textContents
                                        .mapNotNull { it.text?.trim() }
                                        .filter { it.isNotEmpty() }
                                        .joinToString("\n")
                                        .trim()
                                } catch (t: Throwable) {
                                    DiagLogger.logNative(appCtx, "PdfOcr", "textContents page ${index + 1} err: ${t.javaClass.simpleName}: ${t.message}")
                                    ""
                                }
                                val nativeAlnum = nativeText.count { it.isLetterOrDigit() }
                                val garbledFont = nativeAlnum >= MIN_NATIVE_PAGE_CHARS && isLikelyGarbledPdfText(nativeText)
                                if (garbledFont) {
                                    DiagLogger.logNative(appCtx, "PdfOcr", "Page ${index + 1}/$count looks garbled (broken ToUnicode CMap) -> OCR fallback")
                                }
                                val needOcr = if (garbledFont || nativeAlnum < MIN_NATIVE_PAGE_CHARS) {
                                    true
                                } else if (nativeAlnum >= MIN_MIXED_IMAGE_CHARS) {
                                    false
                                } else {
                                    try {
                                        page.imageContents.isNotEmpty()
                                    } catch (_: Throwable) {
                                        false
                                    }
                                }

                                if (!needOcr) {
                                    onProgress(index + 1, count, false)
                                    textLayerPages++
                                    nativeText
                                } else if (page.width <= 0 || page.height <= 0) {
                                    nativeText
                                } else {
                                    onProgress(index + 1, count, true)
                                    ocrPages++
                                    val maxDim = maxOf(page.width, page.height).toFloat().coerceAtLeast(1f)
                                    val scale = (MAX_SIDE / maxDim).coerceIn(0.5f, 3.0f)
                                    val w = (page.width * scale).toInt().coerceIn(1, MAX_SIDE.toInt())
                                    val h = (page.height * scale).toInt().coerceIn(1, MAX_SIDE.toInt())
                                    var bmp: Bitmap? = null
                                    val ocrRaw = try {
                                        bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                        bmp.eraseColor(Color.WHITE)
                                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        if (safeCleanupEnabled) {
                                            enhanceBitmapForOcr(bmp)
                                        }
                                        Tasks.await(
                                            recognizer.process(InputImage.fromBitmap(bmp, 0)),
                                            OCR_TIMEOUT_SEC,
                                            TimeUnit.SECONDS
                                        ).text
                                    } catch (oom: OutOfMemoryError) {
                                        DiagLogger.logNative(appCtx, "PdfOcr", "OOM OCR page ${index + 1}/$count (${w}x${h})")
                                        ""
                                    } catch (ocrErr: Throwable) {
                                        DiagLogger.logNative(appCtx, "PdfOcr", "OCR page ${index + 1}/$count err: ${ocrErr.javaClass.simpleName}: ${ocrErr.message}")
                                        ""
                                    } finally {
                                        try { bmp?.recycle() } catch (_: Throwable) {}
                                    }
                                    if (ocrRaw.count { it.isLetterOrDigit() } >= nativeAlnum) ocrRaw else nativeText
                                }
                            }
                        } catch (pageErr: Throwable) {
                            skippedPages++
                            DiagLogger.logNative(appCtx, "PdfOcr", "Skipped page ${index + 1}/$count: ${pageErr.javaClass.simpleName}: ${pageErr.message}")
                            ""
                        }
                        rawPages.add(cleanSinglePage(pageText, safeCleanupEnabled))
                    }
                }
            }
        } catch (sec: SecurityException) {
            DiagLogger.logNative(appCtx, "PdfOcr", "PDF encrypted/password-protected: ${sec.message}")
            throw IllegalStateException("Tệp PDF có mật khẩu bảo vệ nên chưa thể mở đọc trực tiếp.")
        } finally {
            if (recognizerLazy.isInitialized()) {
                try { recognizerLazy.value.close() } catch (_: Throwable) {}
            }
        }
        if (skippedPages > 0) {
            DiagLogger.logNative(appCtx, "PdfOcr", "Completed with $skippedPages/$totalPages skipped pages")
        }

        stripRepeatedHeadersFootersInPlace(rawPages)
        val combined = if (includeCombinedText) {
            rawPages.filter { it.isNotBlank() }.joinToString("\n\n")
        } else {
            ""
        }
        return PdfExtractResult(
            text = combined,
            pages = totalPages,
            textLayerPages = textLayerPages,
            ocrPages = ocrPages,
            pageTexts = rawPages
        )
    }

    private fun cleanSinglePage(raw: String, safeCleanupEnabled: Boolean): String {
        if (raw.isBlank()) return ""
        val normalized = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(HYPHEN_BREAK_RE, "$1$2")
        val kept = normalized.split('\n')
            .map { line ->
                val cleaned = if (safeCleanupEnabled) {
                    VietnameseOcrCleaner.cleanLine(line)
                } else {
                    line.replace(MULTI_SPACE_RE, " ").trim()
                }
                cleaned
            }
            .filter { line -> line.isNotEmpty() && !PAGE_NUMBER_LINE_RE.matches(line) }
        return kept.joinToString("\n").trim()
    }

    /**
     * Tiền xử lý ảnh nhẹ trước khi đưa vào ML Kit OCR (chỉ áp dụng khi trang mờ / ngả vàng / tương phản thấp):
     * - Chuyển độ sáng (luminance) nhanh bằng bảng histogram 256 mức.
     * - Bỏ qua ngay nếu nền đã trắng sáng và tương phản tốt (tránh làm chậm trang scan sắc nét).
     * - Kéo giãn tương phản theo phân vị (1% -> 99%) giúp chữ đậm rõ hơn và nền giấy sạch hơn.
     */
    private fun enhanceBitmapForOcr(bmp: Bitmap) {
        try {
            val w = bmp.width
            val h = bmp.height
            val total = w * h
            if (total <= 0) return
            val pixels = IntArray(total)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)

            val hist = IntArray(256)
            for (i in 0 until total step 2) {
                val c = pixels[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val lum = (r * 77 + g * 150 + b * 29) shr 8
                hist[lum]++
            }
            val sampled = (total + 1) / 2
            val lowTarget = (sampled * 0.01).toInt()
            val highTarget = (sampled * 0.96).toInt()
            var acc = 0
            var low = 0
            var high = 255
            var foundLow = false
            for (v in 0..255) {
                acc += hist[v]
                if (!foundLow && acc >= lowTarget) {
                    low = v
                    foundLow = true
                }
                if (acc >= highTarget) {
                    high = v
                    break
                }
            }
            // Nếu trang đã trắng sáng rõ nét (chữ đen <= 45, nền >= 235) -> giữ nguyên cho ML Kit đọc nhanh
            if (low <= 45 && high >= 235) return
            val range = (high - low).coerceAtLeast(1)
            if (range >= 210) return

            val lut = IntArray(256)
            for (v in 0..255) {
                val stretched = ((v - low) * 255 / range).coerceIn(0, 255)
                // Đẩy nền giấy xám nhạt (>220) lên trắng tinh, giữ nét chữ mờ không bị mất
                val out = if (stretched >= 225) 255 else stretched
                lut[v] = (0xFF shl 24) or (out shl 16) or (out shl 8) or out
            }
            for (i in 0 until total) {
                val c = pixels[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val lum = (r * 77 + g * 150 + b * 29) shr 8
                pixels[i] = lut[lum]
            }
            bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        } catch (_: OutOfMemoryError) {
            // Bỏ qua tiền xử lý nếu máy thiếu RAM, vẫn giữ nguyên bitmap gốc để OCR chạy bình thường
        } catch (_: Throwable) {
        }
    }

    /**
     * Loại bỏ header/footer và số trang lặp lại (nâng cấp từ bản cũ docs.js):
     * - Chuẩn hóa số thường / số La Mã thành '#' để bắt cả dạng "Chương 1 - Trang 2", "Page IV".
     * - Ngưỡng lặp >= 25% tổng số trang (tối thiểu 3 trang), không bao giờ xóa tiêu đề chương thật.
     */
    private fun headerFooterKey(line: String): String =
        HEADER_KEY_NUM_RE.replace(line.lowercase(), "#").replace(MULTI_SPACE_RE, " ").trim()

    private fun stripRepeatedHeadersFootersInPlace(pages: MutableList<String>) {
        if (pages.size < 3) return
        val freq = HashMap<String, Int>()
        for (p in pages) {
            if (p.isEmpty()) continue
            val lines = p.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            val n = lines.size
            val seen = HashSet<String>(4)
            for (idx in 0 until n) {
                if (idx >= 2 && idx < n - 2) continue
                val line = lines[idx]
                if (line.length in 1..90) {
                    seen.add(headerFooterKey(line))
                }
            }
            for (k in seen) freq[k] = (freq[k] ?: 0) + 1
        }
        val threshold = kotlin.math.ceil(pages.size * 0.25).toInt().coerceAtLeast(3)
        val noise = freq.filterValues { it >= threshold }.keys
        for (pIdx in pages.indices) {
            val p = pages[pIdx]
            if (p.isEmpty()) continue
            val lines = p.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            val n = lines.size
            pages[pIdx] = lines.filterIndexed { idx, line ->
                val isEdge = idx < 2 || idx >= n - 2
                if (!isEdge) {
                    true
                } else if (DocumentReader.isChapterHeading(line)) {
                    true
                } else if (PAGE_NUMBER_LINE_RE.matches(line)) {
                    false
                } else {
                    headerFooterKey(line) !in noise
                }
            }.joinToString("\n").trim()
        }
    }

    private fun isLikelyGarbledPdfText(text: String): Boolean {
        if (text.length < 40) return false
        var bad = 0
        var total = 0
        for (ch in text) {
            if (ch.isWhitespace()) continue
            total++
            val code = ch.code
            if (ch == '\uFFFD' || code in 0xE000..0xF8FF || (code < 0x20)) {
                bad++
            }
        }
        return total > 0 && bad * 100 >= total * 12
    }

    private fun hasValidPdfHeader(file: File): Boolean = try {
        val header = ByteArray(1024)
        val read = file.inputStream().use { it.read(header) }
        if (read < 4) false else String(header, 0, read, Charsets.ISO_8859_1).contains("%PDF-")
    } catch (_: Throwable) {
        false
    }

    fun close() {
        if (recognizerLazy.isInitialized()) {
            try { recognizerLazy.value.close() } catch (_: Throwable) {}
        }
    }

    companion object {
        const val MAX_BYTES = 60L * 1024 * 1024
        const val MAX_SIDE = 1600f
        const val OCR_TIMEOUT_SEC = 30L
        const val MIN_NATIVE_PAGE_CHARS = 40
        const val MIN_MIXED_IMAGE_CHARS = 80
        private val MULTI_SPACE_RE = Regex("[ \\t\\f]+")
        private val HEADER_KEY_NUM_RE = Regex("""\b(?:[ivxlcdm]+|\d+)\b""", RegexOption.IGNORE_CASE)
        private val HYPHEN_BREAK_RE = Regex("""(\p{L})-\s*\n\s*(\p{L})""")
        private val PAGE_NUMBER_LINE_RE = Regex(
            """^(?:(?:trang|page|tr\.?|p\.?)\s*[-–—\[\(]?\s*(?:\d{1,4}(?:\s*/\s*\d{1,4})?|[ivxlcdm]{1,7})\s*[-–—\]\)]?|[-–—\[\(]?\s*\d{1,4}(?:\s*/\s*\d{1,4})?\s*[-–—\]\)]?)$""",
            RegexOption.IGNORE_CASE
        )
    }
}
