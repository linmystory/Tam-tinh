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
    val ocrPages: Int
)

/**
 * Bộ máy đọc PDF thuần Android (tách từ PdfOcr.kt, không phụ thuộc Capacitor).
 * Ưu tiên trích xuất lớp chữ gốc siêu nhanh bằng API Android 15+ (PdfRenderer.Page.getTextContents).
 * Chỉ khi trang PDF là bản scan hoặc quá ít chữ (< 20 ký tự) mới vẽ Bitmap và chạy ML Kit OCR.
 * Nên gọi trên luồng nền (Dispatchers.IO).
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

        val out = StringBuilder()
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

                        if (nativeText.length >= MIN_NATIVE_PAGE_CHARS) {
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
                            try {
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
                        }
                    }
                    if (pageText.isNotBlank()) {
                        if (out.isNotEmpty()) out.append("\n\n")
                        out.append(pageText.trim())
                    }
                }
            }
        }
        return PdfExtractResult(
            text = out.toString(),
            pages = totalPages,
            textLayerPages = textLayerPages,
            ocrPages = ocrPages
        )
    }

    fun close() {
        if (recognizerLazy.isInitialized()) {
            try { recognizerLazy.value.close() } catch (_: Throwable) {}
        }
    }

    companion object {
        const val MAX_BYTES = 60L * 1024 * 1024
        const val MAX_SIDE = 2200f
        const val MIN_NATIVE_PAGE_CHARS = 20
    }
}
