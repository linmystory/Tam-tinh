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
            return extractFile(tempFile, onProgress)
        } finally {
            try { tempFile.delete() } catch (_: Throwable) {}
        }
    }

    fun extractFile(
        file: File,
        onProgress: (page: Int, total: Int, isOcr: Boolean) -> Unit = { _, _, _ -> }
    ): PdfExtractResult {
        if (!file.exists()) throw IllegalArgumentException("Tệp PDF không tồn tại")
        if (file.length() > MAX_BYTES) throw IllegalArgumentException("PDF quá lớn để đọc")

        val rawPages = mutableListOf<String>()
        var totalPages = 0
        var textLayerPages = 0
        var ocrPages = 0

        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val count = renderer.pageCount
                totalPages = count
                for (index in 0 until count) {
                    val pageText = renderer.openPage(index).use { page ->
                        val nativeText = try {
                            page.textContents
                                .mapNotNull { it.text?.trim() }
                                .filter { it.isNotEmpty() }
                                .joinToString("\n")
                                .trim()
                        } catch (_: Throwable) {
                            ""
                        }
                        val hasImages = try {
                            page.imageContents.isNotEmpty()
                        } catch (_: Throwable) {
                            false
                        }
                        val nativeAlnum = nativeText.count { it.isLetterOrDigit() }
                        val needOcr = nativeAlnum < MIN_NATIVE_PAGE_CHARS ||
                            (hasImages && nativeAlnum < MIN_MIXED_IMAGE_CHARS)

                        if (!needOcr) {
                            onProgress(index + 1, count, false)
                            textLayerPages++
                            nativeText
                        } else {
                            onProgress(index + 1, count, true)
                            ocrPages++
                            val scale = (MAX_SIDE / maxOf(page.width, page.height).toFloat()).coerceIn(0.5f, 4f)
                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            val ocrRaw = try {
                                bmp.eraseColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                Tasks.await(
                                    recognizer.process(InputImage.fromBitmap(bmp, 0)),
                                    90,
                                    TimeUnit.SECONDS
                                ).text
                            } finally {
                                bmp.recycle()
                            }
                            if (ocrRaw.count { it.isLetterOrDigit() } >= nativeAlnum) ocrRaw else nativeText
                        }
                    }
                    rawPages.add(cleanSinglePage(pageText))
                }
            }
        }

        val cleanedPages = stripRepeatedHeadersFooters(rawPages)
        val combined = cleanedPages.filter { it.isNotBlank() }.joinToString("\n\n")
        return PdfExtractResult(
            text = combined,
            pages = totalPages,
            textLayerPages = textLayerPages,
            ocrPages = ocrPages,
            pageTexts = cleanedPages
        )
    }

    private fun cleanSinglePage(raw: String): String {
        if (raw.isBlank()) return ""
        val normalized = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(HYPHEN_BREAK_RE, "$1$2")
        val kept = normalized.split('\n')
            .map { it.replace(MULTI_SPACE_RE, " ").trim() }
            .filter { line -> line.isNotEmpty() && !PAGE_NUMBER_LINE_RE.matches(line) }
        return kept.joinToString("\n").trim()
    }

    /** Loại bỏ dòng header/footer ngắn lặp lại trên >= 40% số trang (từ 4 trang trở lên). */
    private fun stripRepeatedHeadersFooters(pages: List<String>): List<String> {
        if (pages.size < 4) return pages
        val freq = HashMap<String, Int>()
        pages.forEach { p ->
            val lines = p.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            val candidates = (lines.take(2) + lines.takeLast(2))
                .filter { it.length in 3..80 }
                .distinct()
            candidates.forEach { c ->
                val key = c.lowercase()
                freq[key] = (freq[key] ?: 0) + 1
            }
        }
        val threshold = (pages.size * 0.4).toInt().coerceAtLeast(3)
        val noise = freq.filterValues { it >= threshold }.keys
        if (noise.isEmpty()) return pages
        return pages.map { p ->
            val lines = p.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            lines.filterIndexed { idx, line ->
                val isEdge = idx < 2 || idx >= lines.size - 2
                !(isEdge && line.lowercase() in noise)
            }.joinToString("\n").trim()
        }
    }

    fun close() {
        if (recognizerLazy.isInitialized()) {
            try { recognizerLazy.value.close() } catch (_: Throwable) {}
        }
    }

    companion object {
        const val MAX_BYTES = 60L * 1024 * 1024
        const val MAX_SIDE = 2200f
        const val MIN_NATIVE_PAGE_CHARS = 40
        const val MIN_MIXED_IMAGE_CHARS = 80
        private val MULTI_SPACE_RE = Regex("[ \\t\\f]+")
        private val HYPHEN_BREAK_RE = Regex("""(\p{L})-\s*\n\s*(\p{L})""")
        private val PAGE_NUMBER_LINE_RE = Regex(
            """^(?:(?:trang|page|tr\.?|p\.?)\s*[-–—\[\(]?\s*(?:\d{1,4}(?:\s*/\s*\d{1,4})?|[ivxlcdm]{1,7})\s*[-–—\]\)]?|[-–—\[\(]?\s*\d{1,4}(?:\s*/\s*\d{1,4})?\s*[-–—\]\)]?)$""",
            RegexOption.IGNORE_CASE
        )
    }
}
