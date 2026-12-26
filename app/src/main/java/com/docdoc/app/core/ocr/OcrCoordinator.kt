package com.docdoc.app

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class OcrResult(
    val text: String,
    val pages: Int,
    val processed: Int
)

/**
 * Điều phối nhận dạng PDF scan trên luồng nền IO (thay thế www/ocr.js).
 * Không cần cắt mảnh base64 qua cầu nối JS như bản Capacitor.
 */
class OcrCoordinator(context: Context) {
    private val engine = PdfOcrEngine(context)

    suspend fun runUri(
        uri: Uri,
        onProgress: (String) -> Unit = {},
        shouldStop: () -> Boolean = { false }
    ): OcrResult = withContext(Dispatchers.IO) {
        var totalPages = 0
        var donePages = 0
        val text = engine.recognizeUri(uri) { page, total ->
            if (shouldStop()) throw InterruptedException("Đã dừng nhận dạng theo yêu cầu.")
            totalPages = total
            donePages = page
            onProgress("Đang nhận dạng chữ trang $page/$total…")
        }
        OcrResult(text = text, pages = totalPages, processed = donePages)
    }

    suspend fun runFile(
        file: File,
        onProgress: (String) -> Unit = {},
        shouldStop: () -> Boolean = { false }
    ): OcrResult = withContext(Dispatchers.IO) {
        var totalPages = 0
        var donePages = 0
        val text = engine.recognizeFile(file) { page, total ->
            if (shouldStop()) throw InterruptedException("Đã dừng nhận dạng theo yêu cầu.")
            totalPages = total
            donePages = page
            onProgress("Đang nhận dạng chữ trang $page/$total…")
        }
        OcrResult(text = text, pages = totalPages, processed = donePages)
    }

    fun close() {
        engine.close()
    }
}
