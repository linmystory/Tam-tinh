package com.docdoc.app

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Xuất văn bản đang đọc thành tệp âm thanh WAV lưu vào Downloads/TamTinh/.
 */
object AudioExporter {
    suspend fun exportToDownloads(
        context: Context,
        tts: TextToSpeech,
        title: String,
        text: String,
        rate: Float = 1.0f,
        pitch: Float = 1.0f
    ): String {
        val clean = text.trim()
        require(clean.isNotEmpty()) { "Chưa có nội dung để lưu âm thanh." }
        val appCtx = context.applicationContext
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val safeTitle = title.replace(Regex("[^a-zA-Z0-9\u00C0-\u1EF9 _-]"), "")
            .trim().replace(Regex("\\s+"), "_").take(36).ifEmpty { "tam_tinh" }
        val fileName = "${safeTitle}_$stamp.wav"
        val tempFile = File(appCtx.cacheDir, fileName)

        try {
            tts.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
            tts.setPitch(pitch.coerceIn(0.5f, 2.0f))
            synthesizeAwait(tts, clean.take(4000), tempFile)

            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/TamTinh")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = appCtx.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Không tạo được tệp trong Downloads/TamTinh/.")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    tempFile.inputStream().use { inp -> inp.copyTo(out) }
                } ?: throw IllegalStateException("Không mở được luồng ghi âm thanh.")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (t: Throwable) {
                try { resolver.delete(uri, null, null) } catch (_: Throwable) {}
                throw t
            }
            return "Downloads/TamTinh/$fileName"
        } finally {
            try { tempFile.delete() } catch (_: Throwable) {}
        }
    }

    private suspend fun synthesizeAwait(tts: TextToSpeech, text: String, outFile: File) =
        suspendCancellableCoroutine<Unit> { cont ->
            val uid = "export_${System.currentTimeMillis()}"
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == uid && cont.isActive) cont.resume(Unit)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == uid && cont.isActive) {
                        cont.resumeWithException(IllegalStateException("Bộ đọc gặp lỗi khi xuất âm thanh."))
                    }
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == uid && cont.isActive) {
                        cont.resumeWithException(IllegalStateException("Bộ đọc gặp lỗi (mã $errorCode)."))
                    }
                }
            })
            val rc = tts.synthesizeToFile(text, null, outFile, uid)
            if (rc != TextToSpeech.SUCCESS && cont.isActive) {
                cont.resumeWithException(IllegalStateException("Không khởi tạo được tiến trình xuất âm thanh."))
            }
        }
}
