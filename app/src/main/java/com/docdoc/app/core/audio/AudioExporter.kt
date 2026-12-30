package com.docdoc.app

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Xuất toàn bộ văn bản/chương đang đọc thành một tệp âm thanh WAV lưu vào Downloads/TamTinh/.
 * Tự động chia nhỏ theo ranh giới câu và ghép nối dữ liệu PCM để không bị cắt ở 4.000 ký tự.
 */
object AudioExporter {
    private val STAMP_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)

    suspend fun exportToDownloads(
        context: Context,
        tts: TextToSpeech,
        title: String,
        text: String,
        rate: Float = 1.0f,
        pitch: Float = 1.0f,
        onFinishedRestoreListener: (() -> Unit)? = null
    ): String {
        val clean = text.trim()
        require(clean.isNotEmpty()) { "Chưa có nội dung để lưu âm thanh." }
        val appCtx = context.applicationContext
        val stamp = LocalDateTime.now().format(STAMP_FMT)
        val safeTitle = title.replace(Regex("[^a-zA-Z0-9\u00C0-\u1EF9 _-]"), "")
            .trim().replace(Regex("\\s+"), "_").take(36).ifEmpty { "tam_tinh" }
        val fileName = "${safeTitle}_$stamp.wav"
        val safeMax = try {
            (TextToSpeech.getMaxSpeechInputLength() - 200).coerceIn(1000, TtsEngineManager.DEFAULT_CHUNK_MAX)
        } catch (_: Throwable) {
            TtsEngineManager.DEFAULT_CHUNK_MAX
        }
        val chunks = TtsEngineManager.splitIntoChunks(clean, safeMax)
        val chunkFiles = ArrayList<File>(chunks.size)
        val mergedFile = File(appCtx.cacheDir, fileName)

        try {
            tts.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
            tts.setPitch(pitch.coerceIn(0.5f, 2.0f))

            chunks.forEachIndexed { idx, chunk ->
                val part = File(appCtx.cacheDir, "${safeTitle}_${stamp}_part$idx.wav")
                chunkFiles.add(part)
                synthesizeAwait(tts, chunk, part, idx)
            }

            if (chunkFiles.size == 1) {
                if (!chunkFiles[0].renameTo(mergedFile)) {
                    chunkFiles[0].inputStream().use { inp ->
                        mergedFile.outputStream().use { out -> inp.copyTo(out) }
                    }
                }
            } else {
                mergeWavFiles(chunkFiles, mergedFile)
            }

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
                    mergedFile.inputStream().use { inp -> inp.copyTo(out) }
                } ?: throw IllegalStateException("Không mở được luồng ghi âm thanh.")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (t: Throwable) {
                DiagLogger.logCaught("AudioExporter", t, "saveWav failed")
                try { resolver.delete(uri, null, null) } catch (_: Throwable) {}
                throw t
            }
            return "Downloads/TamTinh/$fileName"
        } finally {
            chunkFiles.forEach { try { it.delete() } catch (_: Throwable) {} }
            try { mergedFile.delete() } catch (_: Throwable) {}
            onFinishedRestoreListener?.invoke()
        }
    }

    /** Ghép nhiều tệp WAV cùng định dạng PCM bằng cách giữ header đầu và cập nhật RIFF/data size. */
    private fun mergeWavFiles(parts: List<File>, outFile: File) {
        val valid = parts.filter { it.exists() && it.length() > 44 }
        require(valid.isNotEmpty()) { "Không có dữ liệu âm thanh hợp lệ để ghép." }

        var totalDataBytes = 0L
        var dataSizeOffsetInOut = -1
        val buf = ByteArray(64 * 1024)
        outFile.outputStream().use { out ->
            valid.forEachIndexed { idx, file ->
                val dataSizeOff = findDataSizeFieldOffset(file)
                val dataOffset = if (dataSizeOff >= 0) dataSizeOff + 4 else 44
                file.inputStream().use { inp ->
                    if (idx == 0) {
                        dataSizeOffsetInOut = dataSizeOff
                        val headerBuf = ByteArray(dataOffset)
                        var hRead = 0
                        while (hRead < dataOffset) {
                            val n = inp.read(headerBuf, hRead, dataOffset - hRead)
                            if (n <= 0) break
                            hRead += n
                        }
                        out.write(headerBuf, 0, hRead)
                    } else {
                        var toSkip = dataOffset.toLong()
                        while (toSkip > 0L) {
                            val skipped = inp.skip(toSkip)
                            if (skipped <= 0L) {
                                if (inp.read() < 0) break
                                toSkip--
                            } else {
                                toSkip -= skipped
                            }
                        }
                    }
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        totalDataBytes += n
                    }
                }
            }
        }
        // Cập nhật RIFF size và data chunk size trong header WAV trực tiếp trên RandomAccessFile
        RandomAccessFile(outFile, "rw").use { raf ->
            val fileLen = raf.length()
            if (fileLen >= 44) {
                val riffSize = (fileLen - 8L).coerceAtMost(0xFFFFFFFFL).toInt()
                raf.seek(4)
                raf.write(intToLe(riffSize))
                if (dataSizeOffsetInOut in 12 until (fileLen - 4)) {
                    raf.seek(dataSizeOffsetInOut.toLong())
                    raf.write(intToLe(totalDataBytes.coerceAtMost(0xFFFFFFFFL).toInt()))
                }
            }
        }
    }

    private fun findDataChunkOffset(file: File): Int {
        val sizeOffset = findDataSizeFieldOffset(file)
        return if (sizeOffset >= 0) sizeOffset + 4 else 44
    }

    private fun findDataSizeFieldOffset(file: File): Int {
        val header = ByteArray(minOf(file.length().toInt(), 4096))
        file.inputStream().use { it.read(header) }
        for (i in 12 until header.size - 8) {
            if (header[i] == 'd'.code.toByte() &&
                header[i + 1] == 'a'.code.toByte() &&
                header[i + 2] == 't'.code.toByte() &&
                header[i + 3] == 'a'.code.toByte()
            ) {
                return i + 4
            }
        }
        return -1
    }

    private fun intToLe(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

    private suspend fun synthesizeAwait(tts: TextToSpeech, text: String, outFile: File, partIdx: Int) =
        suspendCancellableCoroutine<Unit> { cont ->
            val uid = "export_${System.currentTimeMillis()}_$partIdx"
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
