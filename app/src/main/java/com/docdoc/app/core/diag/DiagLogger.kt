package com.docdoc.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class DiagSummary(
    val nativeBytes: Long,
    val appBytes: Long,
    val totalBytes: Long,
    val nativeTail: String,
    val appTail: String
)

data class DiagExportResult(
    val fileName: String,
    val uri: Uri,
    val bytes: Int,
    val savedTo: String
)

/**
 * Bộ ghi nhật ký chẩn đoán thuần Android (tách từ DiagLogPlugin.kt, không phụ thuộc Capacitor).
 * - Lưu cục bộ trong filesDir (tối đa 512 KB quay vòng mỗi tệp).
 * - Che các chuỗi giống khóa API để tránh rò rỉ thông tin nhạy cảm.
 */
object DiagLogger {
    private const val TAG = "DiagLogger"
    private const val MAX_LOG_BYTES = 512L * 1024L
    private const val TRIM_KEEP_BYTES = 384 * 1024
    private val FILE_LOCK = Any()
    private val LOG_TS_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val ZIP_TS_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)
    private val INFO_TS_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z", Locale.US)

    @Volatile
    private var handlerInstalled = false

    private val SECRET_REGEX = Regex(
        "(?i)(key|api[_-]?key|x-goog-api-key|ocp-apim-subscription-key|authorization|bearer)\\s*[:=]\\s*[^\\s,&\"']+"
    )

    private fun nativeLogFile(ctx: Context) = File(ctx.filesDir, "diag_native.log")
    private fun appLogFile(ctx: Context) = File(ctx.filesDir, "diag_app.log")

    fun sanitize(text: String): String =
        SECRET_REGEX.replace(text) { m -> "${m.groupValues[1]}=[REDACTED]" }

    fun installCrashHandler(ctx: Context) {
        if (handlerInstalled) return
        synchronized(FILE_LOCK) {
            if (handlerInstalled) return
            handlerInstalled = true
            val appCtx = ctx.applicationContext
            cachedAppCtx = appCtx
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    val sw = StringWriter()
                    throwable.printStackTrace(PrintWriter(sw))
                    val now = LocalDateTime.now().format(LOG_TS_FMT)
                    val entry = "=== CRASH $now | Thread: ${thread.name} ===\n${sanitize(sw.toString())}\n"
                    appendToFile(nativeLogFile(appCtx), entry)
                } catch (_: Throwable) {
                }
                prev?.uncaughtException(thread, throwable)
            }
        }
    }

    @Volatile
    private var cachedAppCtx: Context? = null

    fun event(tag: String, message: String) {
        logApp(cachedAppCtx, "[$tag] $message")
    }

    fun logNative(ctx: Context?, tag: String, message: String) {
        val target = ctx?.applicationContext?.also { cachedAppCtx = it } ?: cachedAppCtx ?: return
        try {
            val now = LocalDateTime.now().format(LOG_TS_FMT)
            appendToFile(nativeLogFile(target), "[$now] [$tag] ${sanitize(message)}\n")
        } catch (_: Throwable) {
        }
    }

    fun logApp(ctx: Context?, message: String) {
        val target = ctx?.applicationContext?.also { cachedAppCtx = it } ?: cachedAppCtx ?: return
        if (message.isEmpty()) return
        val now = LocalDateTime.now().format(LOG_TS_FMT)
        appendToFile(appLogFile(target), "[$now] ${sanitize(message)}\n")
    }

    fun getSummary(ctx: Context): DiagSummary {
        val nf = nativeLogFile(ctx)
        val af = appLogFile(ctx)
        val nativeBytes = if (nf.exists()) nf.length() else 0L
        val appBytes = if (af.exists()) af.length() else 0L
        return DiagSummary(
            nativeBytes = nativeBytes,
            appBytes = appBytes,
            totalBytes = nativeBytes + appBytes,
            nativeTail = readTail(nf, 6000),
            appTail = readTail(af, 6000)
        )
    }

    fun exportZip(ctx: Context): DiagExportResult {
        val stamp = LocalDateTime.now().format(ZIP_TS_FMT)
        val fileName = "tam-tinh-native-log-$stamp.zip"
        val zipBytes = buildZipBytes(ctx)
        val uri = saveZipToDownloads(ctx, fileName, zipBytes)
        return DiagExportResult(
            fileName = fileName,
            uri = uri,
            bytes = zipBytes.size,
            savedTo = "Downloads/$fileName"
        )
    }

    fun shareZip(ctx: Context, uri: Uri) {
        require(uri.scheme == "content" && uri.host == MediaStore.AUTHORITY) {
            "Đường dẫn file không hợp lệ."
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Chia sẻ file nhật ký (.zip)").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(chooser)
    }

    fun clearLogs(ctx: Context) {
        synchronized(FILE_LOCK) {
            try { nativeLogFile(ctx).delete() } catch (_: Throwable) {}
            try { appLogFile(ctx).delete() } catch (_: Throwable) {}
        }
    }

    private fun buildZipBytes(ctx: Context): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            writeZipEntry(zos, "device_info.txt", buildDeviceInfo(ctx))
            val nativeContent = readAll(nativeLogFile(ctx)).ifBlank { "(Chưa ghi nhận lỗi crash native nào.)\n" }
            val appContent = readAll(appLogFile(ctx)).ifBlank { "(Chưa ghi nhận sự kiện ứng dụng nào.)\n" }
            writeZipEntry(zos, "crash_native.txt", nativeContent)
            writeZipEntry(zos, "app_events.txt", appContent)
        }
        return baos.toByteArray()
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun buildDeviceInfo(ctx: Context): String {
        val sb = StringBuilder()
        val now = ZonedDateTime.now().format(INFO_TS_FMT)
        val pkgInfo = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0) } catch (_: Throwable) { null }
        sb.appendLine("Tam Tinh Native — Báo cáo chẩn đoán (Giai đoạn 1)")
        sb.appendLine("Thời điểm xuất: $now")
        sb.appendLine("App versionName: ${pkgInfo?.versionName ?: "unknown"}")
        sb.appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        sb.appendLine("Thiết bị: ${Build.MANUFACTURER} ${Build.MODEL}")
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasRot = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
        val hasAcc = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        val hasMag = sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null
        sb.appendLine("Cảm biến: ROTATION_VECTOR=$hasRot, ACCELEROMETER=$hasAcc, MAGNETIC_FIELD=$hasMag")
        return sb.toString()
    }

    private fun saveZipToDownloads(ctx: Context, fileName: String, bytes: ByteArray): Uri {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Không tạo được mục tệp trong Downloads.")
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IllegalStateException("Không mở được luồng ghi file.")
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return uri
        } catch (t: Throwable) {
            Log.e(TAG, "Lỗi lưu zip: ${t.message}", t)
            try { resolver.delete(uri, null, null) } catch (_: Throwable) {}
            throw t
        }
    }

    private fun appendToFile(file: File, text: String) {
        synchronized(FILE_LOCK) {
            try {
                file.parentFile?.mkdirs()
                file.appendText(text, Charsets.UTF_8)
                if (file.length() > MAX_LOG_BYTES) {
                    val all = file.readBytes()
                    val start = (all.size - TRIM_KEEP_BYTES).coerceAtLeast(0)
                    val trimmed = "...[Đã cắt bớt log cũ]...\n".toByteArray(Charsets.UTF_8) +
                        all.copyOfRange(start, all.size)
                    file.writeBytes(trimmed)
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun readAll(file: File): String = synchronized(FILE_LOCK) {
        try {
            if (!file.exists()) "" else file.readText(Charsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun readTail(file: File, maxChars: Int): String {
        val all = readAll(file)
        return if (all.length <= maxChars) all else "...\n" + all.takeLast(maxChars)
    }
}
