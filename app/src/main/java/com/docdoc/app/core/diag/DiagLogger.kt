package com.docdoc.app

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ComponentCallbacks2
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StrictMode
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class DiagSummary(
    val nativeBytes: Long,
    val appBytes: Long,
    val totalBytes: Long,
    val nativeTail: String,
    val appTail: String,
    val exitBytes: Long = 0L
)

data class DiagExportResult(
    val fileName: String,
    val uri: Uri,
    val bytes: Int,
    val savedTo: String
)

/**
 * Bộ ghi nhật ký chẩn đoán thuần Android (chuẩn API Android 15–17, không phụ thuộc SDK bên thứ ba):
 * - Bắt lỗi crash JVM chưa xử lý (Thread.setDefaultUncaughtExceptionHandler).
 * - Đọc lịch sử thoát tiến trình từ OS (ActivityManager.getHistoricalProcessExitReasons / ApplicationExitInfo):
 *   ANR, Native Crash, Low Memory Killer (OOM), Excessive Resource Usage, Freezer, v.v.
 * - Giám sát StrictMode ở chế độ chỉ ghi log (penaltyListener, không làm treo/sập ứng dụng).
 * - Ghi nhận cảnh báo bộ nhớ (ComponentCallbacks2.onTrimMemory) kèm snapshot RAM & JVM heap.
 * - Ghi breadcrumb chuyển màn hình và ngoại lệ đã bắt (logCaught) kèm 3 khung stack trace.
 * - Che các chuỗi giống khóa API để tránh rò rỉ thông tin nhạy cảm.
 */
object DiagLogger {
    private const val TAG = "DiagLogger"
    private const val MAX_LOG_BYTES = 512L * 1024L
    private const val TRIM_KEEP_BYTES = 384 * 1024
    private const val MAX_EXIT_TRACE_BYTES = 24 * 1024
    private const val STRICT_RATE_LIMIT_MS = 1500L
    private const val PREF_NAME = "diag_logger_prefs"
    private const val KEY_LAST_EXIT_TS = "last_exit_timestamp"

    private val FILE_LOCK = Any()
    private val LOG_EXECUTOR = Executors.newSingleThreadExecutor { r ->
        Thread(r, "DiagLogger-IO").apply { isDaemon = true }
    }
    private val LOG_TS_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val ZIP_TS_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)
    private val INFO_TS_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z", Locale.US)
    private val strictExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "TamTinh-StrictModeLog").apply { isDaemon = true }
    }
    private val lastStrictLogMs = AtomicLong(0L)

    @Volatile
    private var handlerInstalled = false

    @Volatile
    private var strictInstalled = false

    @Volatile
    private var cachedAppCtx: Context? = null

    @Volatile
    private var lastUiSnapshot: String = ""

    private val uiHistory = java.util.ArrayDeque<String>()
    private const val MAX_UI_HISTORY = 25
    private const val MAX_UI_TEXT_CHARS = 1800

    private val SECRET_REGEX = Regex(
        "(?i)(key|api[_-]?key|token|access[_-]?token|secret|x-goog-api-key|ocp-apim-subscription-key|authorization|bearer)\\s*[:=]\\s*[^\\s,&\"']+"
    )

    private fun nativeLogFile(ctx: Context) = File(ctx.filesDir, "diag_native.log")
    private fun appLogFile(ctx: Context) = File(ctx.filesDir, "diag_app.log")
    private fun exitLogFile(ctx: Context) = File(ctx.filesDir, "diag_exit_reasons.log")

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
                    val memSnap = heapSummary()
                    val entry = "=== CRASH $now | Thread: ${thread.name} | $memSnap ===\n${sanitize(sw.toString())}\n"
                    appendToFile(nativeLogFile(appCtx), entry)
                } catch (_: Throwable) {
                }
                prev?.uncaughtException(thread, throwable)
            }
        }
    }

    /**
     * Truy vấn lý do thoát tiến trình do Android ghi nhận (ANR, Native crash, OOM/LMK, Freezer...).
     * Chạy trên luồng nền để không ảnh hưởng thời gian khởi động ứng dụng.
     */
    fun recordExitReasonsAsync(ctx: Context) {
        val appCtx = ctx.applicationContext
        cachedAppCtx = appCtx
        strictExecutor.execute {
            recordExitReasons(appCtx)
        }
    }

    private fun recordExitReasons(appCtx: Context) {
        try {
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
            val reasons = am.getHistoricalProcessExitReasons(appCtx.packageName, 0, 12)
            if (reasons.isEmpty()) return

            val prefs = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val lastSeenTs = prefs.getLong(KEY_LAST_EXIT_TS, 0L)
            var maxTs = lastSeenTs

            val newEntries = reasons
                .filter { it.timestamp > lastSeenTs }
                .sortedBy { it.timestamp }

            if (newEntries.isEmpty()) return

            val sb = StringBuilder()
            for (aei in newEntries) {
                if (aei.timestamp > maxTs) maxTs = aei.timestamp
                val whenStr = Instant.ofEpochMilli(aei.timestamp)
                    .atZone(ZoneId.systemDefault())
                    .format(INFO_TS_FMT)
                val reasonName = exitReasonName(aei.reason)
                val desc = aei.description.orEmpty().trim()
                val pssMb = aei.pss / 1024L
                val rssMb = aei.rss / 1024L
                sb.appendLine("=== EXIT $whenStr | reason=$reasonName (${aei.reason}) | pid=${aei.pid} | status=${aei.status} | importance=${aei.importance} | pss=${pssMb}MB rss=${rssMb}MB ===")
                if (desc.isNotBlank()) {
                    sb.appendLine("desc: ${sanitize(desc)}")
                }
                if (aei.reason == ApplicationExitInfo.REASON_ANR || aei.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                    appendExitTraceSnippet(aei, sb)
                }
                sb.appendLine()
            }

            appendToFile(exitLogFile(appCtx), sb.toString())
            prefs.edit().putLong(KEY_LAST_EXIT_TS, maxTs).apply()
            logApp(appCtx, "[exit] Recorded ${newEntries.size} OS exit reason(s) into exit_reasons.txt")
        } catch (t: Throwable) {
            logCaught("ExitReasons", t)
        }
    }

    private fun appendExitTraceSnippet(aei: ApplicationExitInfo, sb: StringBuilder) {
        try {
            val stream = aei.traceInputStream ?: return
            stream.use { inp ->
                val buf = ByteArray(MAX_EXIT_TRACE_BYTES)
                val total = inp.read(buf)
                if (total <= 0) return
                if (aei.reason == ApplicationExitInfo.REASON_ANR) {
                    val traceText = String(buf, 0, total, Charsets.UTF_8)
                    sb.appendLine("--- ANR trace (first $total bytes) ---")
                    sb.appendLine(sanitize(traceText))
                } else {
                    // Android 12+ trả về tombstone dạng protobuf nhị phân cho REASON_CRASH_NATIVE
                    sb.appendLine("--- Native tombstone present ($total+ bytes protobuf) ---")
                }
            }
        } catch (t: Throwable) {
            sb.appendLine("(Không đọc được trace: ${t.javaClass.simpleName}: ${t.message})")
        }
    }

    private fun exitReasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_ANR -> "REASON_ANR"
        ApplicationExitInfo.REASON_CRASH -> "REASON_CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "REASON_CRASH_NATIVE"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "REASON_LOW_MEMORY"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "REASON_EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_FREEZER -> "REASON_FREEZER"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "REASON_INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "REASON_DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_EXIT_SELF -> "REASON_EXIT_SELF"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "REASON_PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_SIGNALED -> "REASON_SIGNALED"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "REASON_USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "REASON_USER_STOPPED"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "REASON_PACKAGE_STATE_CHANGE"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "REASON_PACKAGE_UPDATED"
        ApplicationExitInfo.REASON_OTHER -> "REASON_OTHER"
        else -> "REASON_UNKNOWN"
    }

    /**
     * Kích hoạt StrictMode ở chế độ chỉ ghi nhật ký (không làm treo hay sập ứng dụng).
     * Phát hiện mạng, ghi ổ đĩa hoặc tác vụ chậm bất thường chạy trên luồng giao diện (main thread).
     */
    fun installStrictModeLogger(ctx: Context) {
        if (strictInstalled) return
        synchronized(FILE_LOCK) {
            if (strictInstalled) return
            strictInstalled = true
            val appCtx = ctx.applicationContext
            cachedAppCtx = appCtx
            try {
                val policy = StrictMode.ThreadPolicy.Builder()
                    .detectNetwork()
                    .detectDiskWrites()
                    .detectCustomSlowCalls()
                    .penaltyListener(strictExecutor) { violation ->
                        val nowMs = System.currentTimeMillis()
                        val prevMs = lastStrictLogMs.get()
                        if (nowMs - prevMs >= STRICT_RATE_LIMIT_MS && lastStrictLogMs.compareAndSet(prevMs, nowMs)) {
                            val stack = violation.stackTrace
                                .take(4)
                                .joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                            val msg = "${violation.javaClass.simpleName}: ${violation.message.orEmpty()} | $stack"
                            logNative(appCtx, "StrictMode", msg)
                        }
                    }
                    .build()
                StrictMode.setThreadPolicy(policy)
            } catch (_: Throwable) {
            }
        }
    }

    fun coroutineExceptionHandler(area: String): CoroutineExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            logCaught("Coroutine:$area", throwable)
        }

    fun logMemoryTrim(ctx: Context, level: Int) {
        val levelName = when (level) {
            ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> "TRIM_MEMORY_UI_HIDDEN"
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> "TRIM_MEMORY_BACKGROUND"
            else -> "TRIM_LEVEL_$level"
        }
        logApp(ctx, "[mem] onTrimMemory=$levelName | ${heapSummary()}")
    }

    fun logBreadcrumb(screen: String, detail: String = "") {
        val extra = if (detail.isNotBlank()) " ($detail)" else ""
        logApp(cachedAppCtx, "[nav] -> $screen$extra")
    }

    /**
     * Ghi nhận bản chụp giao diện (màn hình, trạng thái phát và nội dung chữ đang hiển thị)
     * trong bộ nhớ đệm vòng (tối đa 25 mục) để đính kèm vào ui_snapshot.txt khi xuất nhật ký.
     */
    fun recordUiSnapshot(screen: String, ttsState: String, visibleText: String = "") {
        val now = LocalDateTime.now().format(LOG_TS_FMT)
        val cleanText = sanitize(visibleText.trim().replace(Regex("\\s+"), " "))
            .take(MAX_UI_TEXT_CHARS)
        val entry = buildString {
            appendLine("[$now] Màn hình: $screen | TTS: $ttsState")
            if (cleanText.isNotBlank()) {
                appendLine("Nội dung: $cleanText")
            }
        }
        synchronized(FILE_LOCK) {
            lastUiSnapshot = entry
            uiHistory.addLast(entry)
            while (uiHistory.size > MAX_UI_HISTORY) {
                uiHistory.removeFirst()
            }
        }
    }

    fun logCaught(area: String, err: Throwable, detail: String = "") {
        val prefix = if (detail.isNotBlank()) "$detail | " else ""
        val topFrames = err.stackTrace
            .take(3)
            .joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        val msg = "$prefix${err.javaClass.simpleName}: ${err.message.orEmpty()} | $topFrames"
        logNative(cachedAppCtx, area, msg)
    }

    fun event(tag: String, message: String) {
        logApp(cachedAppCtx, "[$tag] $message")
    }

    fun logNative(ctx: Context?, tag: String, message: String) {
        val target = ctx?.applicationContext?.also { cachedAppCtx = it } ?: cachedAppCtx ?: return
        try {
            val now = LocalDateTime.now().format(LOG_TS_FMT)
            val line = "[$now] [$tag] ${sanitize(message)}\n"
            LOG_EXECUTOR.execute {
                try { appendToFile(nativeLogFile(target), line) } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {
        }
    }

    fun logApp(ctx: Context?, message: String) {
        val target = ctx?.applicationContext?.also { cachedAppCtx = it } ?: cachedAppCtx ?: return
        if (message.isEmpty()) return
        val now = LocalDateTime.now().format(LOG_TS_FMT)
        val line = "[$now] ${sanitize(message)}\n"
        LOG_EXECUTOR.execute {
            try { appendToFile(appLogFile(target), line) } catch (_: Throwable) {}
        }
    }

    fun getSummary(ctx: Context): DiagSummary {
        val nf = nativeLogFile(ctx)
        val af = appLogFile(ctx)
        val ef = exitLogFile(ctx)
        val nativeBytes = if (nf.exists()) nf.length() else 0L
        val appBytes = if (af.exists()) af.length() else 0L
        val exitBytes = if (ef.exists()) ef.length() else 0L
        return DiagSummary(
            nativeBytes = nativeBytes,
            appBytes = appBytes,
            totalBytes = nativeBytes + appBytes + exitBytes,
            nativeTail = readTail(nf, 6000),
            appTail = readTail(af, 6000),
            exitBytes = exitBytes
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
            try { exitLogFile(ctx).delete() } catch (_: Throwable) {}
            lastUiSnapshot = ""
            uiHistory.clear()
        }
    }

    private fun buildZipBytes(ctx: Context): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            writeZipEntry(zos, "device_info.txt", buildDeviceInfo(ctx))
            val exitContent = readAll(exitLogFile(ctx)).ifBlank { "(Chưa ghi nhận sự kiện thoát bất thường / ANR / OOM từ hệ điều hành.)\n" }
            val nativeContent = readAll(nativeLogFile(ctx)).ifBlank { "(Chưa ghi nhận lỗi crash, ngoại lệ hoặc cảnh báo StrictMode nào.)\n" }
            val appContent = readAll(appLogFile(ctx)).ifBlank { "(Chưa ghi nhận sự kiện ứng dụng nào.)\n" }
            val uiContent = synchronized(FILE_LOCK) {
                if (uiHistory.isEmpty()) "(Chưa có bản chụp giao diện nào trong phiên này.)\n"
                else uiHistory.joinToString("\n")
            }
            writeZipEntry(zos, "exit_reasons.txt", exitContent)
            writeZipEntry(zos, "crash_native.txt", nativeContent)
            writeZipEntry(zos, "app_events.txt", appContent)
            writeZipEntry(zos, "ui_snapshot.txt", uiContent)
        }
        return baos.toByteArray()
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun heapSummary(): String {
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        val maxMb = rt.maxMemory() / (1024L * 1024L)
        return "heap=${usedMb}/${maxMb}MB"
    }

    private fun buildDeviceInfo(ctx: Context): String {
        val sb = StringBuilder()
        val now = ZonedDateTime.now().format(INFO_TS_FMT)
        val pkgInfo = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0) } catch (_: Throwable) { null }
        val verCode = pkgInfo?.longVersionCode ?: -1L
        sb.appendLine("Tam Tinh Native — Báo cáo chẩn đoán")
        sb.appendLine("Thời điểm xuất: $now")
        sb.appendLine("App versionName: ${pkgInfo?.versionName ?: "unknown"} (versionCode=$verCode)")
        sb.appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        sb.appendLine("Thiết bị: ${Build.MANUFACTURER} ${Build.MODEL} (ABI: ${Build.SUPPORTED_ABIS.joinToString(",")})")
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am != null) {
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val availMb = mi.availMem / (1024L * 1024L)
            val totalMb = mi.totalMem / (1024L * 1024L)
            sb.appendLine("RAM thiết bị: còn ${availMb}MB / tổng ${totalMb}MB (lowMemory=${mi.lowMemory})")
        }
        sb.appendLine("JVM Heap: ${heapSummary()}")
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasRot = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
        val hasAcc = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        val hasMag = sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null
        sb.appendLine("Cảm biến: ROTATION_VECTOR=$hasRot, ACCELEROMETER=$hasAcc, MAGNETIC_FIELD=$hasMag")
        val ef = exitLogFile(ctx)
        sb.appendLine("Tệp exit_reasons.txt: ${if (ef.exists()) "${ef.length()} B" else "0 B"}")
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
