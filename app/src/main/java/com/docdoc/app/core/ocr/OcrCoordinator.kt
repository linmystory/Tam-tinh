package com.docdoc.app

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class OcrResult(
    val text: String,
    val pages: Int,
    val processed: Int,
    val textLayerPages: Int = 0,
    val ocrPages: Int = 0,
    val pageTexts: List<String> = emptyList()
)

/**
 * Điều phối đọc PDF (ưu tiên lớp chữ gốc nhanh + dự phòng OCR khi trang scan) trên luồng nền IO.
 */
class OcrCoordinator(context: Context) {
    private val engine = PdfOcrEngine(context)

    suspend fun runUri(
        uri: Uri,
        onProgress: (String) -> Unit = {},
        shouldStop: () -> Boolean = { false }
    ): OcrResult = withContext(Dispatchers.IO) {
        var donePages = 0
        var lastReportMs = 0L
        val res = engine.extractUri(uri, includeCombinedText = false) { page, total, isOcr ->
            if (shouldStop()) throw InterruptedException("Đã dừng đọc PDF theo yêu cầu.")
            donePages = page
            val now = System.currentTimeMillis()
            if (isOcr || page == 1 || page == total || now - lastReportMs >= 150L) {
                lastReportMs = now
                val msg = if (isOcr) {
                    "Đang nhận dạng OCR trang $page/$total…"
                } else {
                    "Đang đọc văn bản trang $page/$total…"
                }
                onProgress(msg)
            }
        }
        OcrResult(
            text = res.text,
            pages = res.pages,
            processed = donePages,
            textLayerPages = res.textLayerPages,
            ocrPages = res.ocrPages,
            pageTexts = res.pageTexts
        )
    }

    suspend fun runFile(
        file: File,
        onProgress: (String) -> Unit = {},
        shouldStop: () -> Boolean = { false }
    ): OcrResult = withContext(Dispatchers.IO) {
        var donePages = 0
        val res = engine.extractFile(file) { page, total, isOcr ->
            if (shouldStop()) throw InterruptedException("Đã dừng đọc PDF theo yêu cầu.")
            donePages = page
            val msg = if (isOcr) {
                "Đang nhận dạng OCR trang $page/$total…"
            } else {
                "Đang đọc văn bản trang $page/$total…"
            }
            onProgress(msg)
        }
        OcrResult(
            text = res.text,
            pages = res.pages,
            processed = donePages,
            textLayerPages = res.textLayerPages,
            ocrPages = res.ocrPages,
            pageTexts = res.pageTexts
        )
    }

    fun close() {
        engine.close()
    }
}
