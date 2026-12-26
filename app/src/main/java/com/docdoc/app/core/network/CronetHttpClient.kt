package com.docdoc.app

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.net.CronetProviderInstaller
import kotlinx.coroutines.suspendCancellableCoroutine
import org.chromium.net.CronetEngine
import org.chromium.net.CronetException
import org.chromium.net.UrlRequest
import org.chromium.net.UrlResponseInfo
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class HttpFetchResult(
    val url: String,
    val status: Int,
    val data: String,
    val protocol: String,
    val contentType: String
)

/**
 * Khách hàng HTTP thuần Android dựa trên Cronet (HTTP/3 QUIC, HTTP/2, Brotli, cache đĩa 10 MB).
 * Tách từ TtsFileSaverPlugin.kt, không phụ thuộc Capacitor.
 */
class CronetHttpClient(context: Context) {
    private val appCtx = context.applicationContext

    @Volatile
    private var cronetEngine: CronetEngine? = null
    private val cronetLock = Any()
    private val executor: ExecutorService = Executors.newFixedThreadPool(4)
    private val quicHosts = ConcurrentHashMap.newKeySet<String>()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun registerQuicHosts(hosts: Collection<String>) {
        hosts.forEach { raw ->
            val clean = raw.trim().lowercase(Locale.ROOT)
            if (clean.isNotEmpty() && clean.length <= 253 && !clean.contains('/') && !clean.contains(':') && !clean.contains(' ')) {
                quicHosts.add(clean)
            }
        }
    }

    private fun getOrCreateEngine(extraQuicHosts: List<String> = emptyList()): CronetEngine {
        registerQuicHosts(extraQuicHosts)
        cronetEngine?.let { return it }
        synchronized(cronetLock) {
            cronetEngine?.let { return it }
            try {
                val latch = CountDownLatch(1)
                CronetProviderInstaller.installProvider(appCtx).addOnCompleteListener { latch.countDown() }
                latch.await(3, TimeUnit.SECONDS)
            } catch (t: Throwable) {
                Log.w(TAG, "CronetProviderInstaller: ${t.message}")
            }
            val builder = CronetEngine.Builder(appCtx)
                .enableHttp2(true)
                .enableQuic(true)
                .enableBrotli(true)
            try {
                val cacheDir = File(appCtx.cacheDir, "cronet_cache")
                if (!cacheDir.exists()) cacheDir.mkdirs()
                builder.setStoragePath(cacheDir.absolutePath)
                    .enableHttpCache(CronetEngine.Builder.HTTP_CACHE_DISK, 10L * 1024L * 1024L)
            } catch (t: Throwable) {
                Log.w(TAG, "Cronet disk cache unavailable: ${t.message}")
            }
            for (host in quicHosts) {
                try {
                    builder.addQuicHint(host, 443, 443)
                } catch (_: Throwable) {}
            }
            return builder.build().also { cronetEngine = it }
        }
    }

    suspend fun fetch(
        url: String,
        headers: Map<String, String> = defaultHeadersFor(url),
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        quicHints: List<String> = emptyList()
    ): HttpFetchResult = suspendCancellableCoroutine { cont ->
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
            cont.resumeWithException(IllegalArgumentException("Chỉ hỗ trợ địa chỉ https://"))
            return@suspendCancellableCoroutine
        }
        val host = try { Uri.parse(cleanUrl).host?.trim()?.lowercase(Locale.ROOT).orEmpty() } catch (_: Throwable) { "" }
        if (host.isEmpty()) {
            cont.resumeWithException(IllegalArgumentException("Địa chỉ không hợp lệ."))
            return@suspendCancellableCoroutine
        }
        val cappedTimeout = timeoutMs.coerceIn(3000L, MAX_TIMEOUT_MS)
        val allHints = buildList {
            addAll(quicHints)
            add(host)
        }

        val done = AtomicBoolean(false)
        val redirects = AtomicInteger(0)
        val out = ByteArrayOutputStream(16_384)
        var currentReq: UrlRequest? = null

        val timeoutTask = Runnable {
            if (done.compareAndSet(false, true)) {
                try { currentReq?.cancel() } catch (_: Throwable) {}
                cont.resumeWithException(IllegalStateException("Hết thời gian chờ Cronet (${cappedTimeout}ms)"))
            }
        }

        fun finishOk(result: HttpFetchResult) {
            if (done.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutTask)
                cont.resume(result)
            }
        }

        fun finishErr(message: String) {
            if (done.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutTask)
                cont.resumeWithException(IllegalStateException(message))
            }
        }

        cont.invokeOnCancellation {
            if (done.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutTask)
                try { currentReq?.cancel() } catch (_: Throwable) {}
            }
        }

        executor.execute {
            try {
                val engine = getOrCreateEngine(allHints)
                val callback = object : UrlRequest.Callback() {
                    override fun onRedirectReceived(
                        request: UrlRequest,
                        info: UrlResponseInfo,
                        newLocationUrl: String
                    ) {
                        if (!newLocationUrl.startsWith("https://", ignoreCase = true)) {
                            request.cancel()
                            finishErr("Trang chuyển hướng sang địa chỉ không an toàn")
                            return
                        }
                        if (redirects.incrementAndGet() > MAX_REDIRECTS) {
                            request.cancel()
                            finishErr("Chuyển hướng quá nhiều lần")
                            return
                        }
                        request.followRedirect()
                    }

                    override fun onResponseStarted(request: UrlRequest, info: UrlResponseInfo) {
                        if (done.get()) {
                            request.cancel()
                            return
                        }
                        request.read(ByteBuffer.allocateDirect(32 * 1024))
                    }

                    override fun onReadCompleted(
                        request: UrlRequest,
                        info: UrlResponseInfo,
                        byteBuffer: ByteBuffer
                    ) {
                        if (done.get()) {
                            request.cancel()
                            return
                        }
                        byteBuffer.flip()
                        val remaining = byteBuffer.remaining()
                        if (out.size() + remaining > MAX_BYTES) {
                            request.cancel()
                            finishErr("Trang quá lớn")
                            return
                        }
                        val chunk = ByteArray(remaining)
                        byteBuffer.get(chunk)
                        out.write(chunk)
                        byteBuffer.clear()
                        request.read(byteBuffer)
                    }

                    override fun onSucceeded(request: UrlRequest, info: UrlResponseInfo) {
                        try {
                            val contentType = info.allHeaders.entries
                                .firstOrNull { it.key.equals("content-type", ignoreCase = true) }
                                ?.value?.firstOrNull().orEmpty()
                            val charset = parseCharset(contentType)
                            val body = String(out.toByteArray(), charset)
                            val proto = info.negotiatedProtocol.orEmpty()
                            if (proto.startsWith("h3", ignoreCase = true) || proto.startsWith("quic", ignoreCase = true)) {
                                val finalHost = try { Uri.parse(info.url).host?.lowercase(Locale.ROOT) } catch (_: Throwable) { null }
                                if (!finalHost.isNullOrBlank()) quicHosts.add(finalHost)
                            }
                            finishOk(
                                HttpFetchResult(
                                    url = info.url ?: cleanUrl,
                                    status = info.httpStatusCode,
                                    data = body,
                                    protocol = proto,
                                    contentType = contentType
                                )
                            )
                        } catch (t: Throwable) {
                            finishErr("Lỗi giải mã dữ liệu Cronet: ${t.message}")
                        }
                    }

                    override fun onFailed(request: UrlRequest, info: UrlResponseInfo?, error: CronetException) {
                        finishErr("Cronet: ${error.message ?: error.javaClass.simpleName}")
                    }

                    override fun onCanceled(request: UrlRequest, info: UrlResponseInfo?) {
                        finishErr("Yêu cầu Cronet đã bị hủy")
                    }
                }

                val reqBuilder = engine.newUrlRequestBuilder(cleanUrl, callback, executor)
                    .setHttpMethod("GET")
                headers.forEach { (k, v) ->
                    if (k.equals("Connection", ignoreCase = true) ||
                        k.equals("Host", ignoreCase = true) ||
                        k.equals("Content-Length", ignoreCase = true)
                    ) return@forEach
                    if (v.isNotBlank()) reqBuilder.addHeader(k, v)
                }
                val req = reqBuilder.build()
                currentReq = req
                mainHandler.postDelayed(timeoutTask, cappedTimeout)
                req.start()
            } catch (t: Throwable) {
                finishErr("Cronet không khả dụng: ${t.message ?: t.javaClass.simpleName}")
            }
        }
    }

    fun shutdown() {
        executor.shutdownNow()
        try { cronetEngine?.shutdown() } catch (_: Throwable) {}
        cronetEngine = null
    }

    companion object {
        private const val TAG = "CronetHttpClient"
        private const val DEFAULT_TIMEOUT_MS = 12_000L
        private const val MAX_TIMEOUT_MS = 12_000L
        private const val MAX_REDIRECTS = 8
        private const val MAX_BYTES = 3_000_000

        const val WIKIMEDIA_UA = "TamTinhAndroid (https://github.com/linmystory/Voice-speak)"
        const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        fun defaultHeadersFor(url: String): Map<String, String> {
            val host = try { Uri.parse(url).host?.lowercase(Locale.ROOT).orEmpty() } catch (_: Throwable) { "" }
            val ua = if (
                host.endsWith("wikisource.org") ||
                host.endsWith("wikimedia.org") ||
                host.endsWith("wikipedia.org")
            ) {
                WIKIMEDIA_UA
            } else {
                BROWSER_UA
            }
            return mapOf(
                "User-Agent" to ua,
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Accept-Language" to "vi-VN,vi;q=0.9,en;q=0.8"
            )
        }

        fun friendlyHttpError(status: Int): String = when (status) {
            429 -> "Nguồn này đang tạm giới hạn lượt truy cập (mã 429). Hãy chờ vài phút rồi thử lại."
            403 -> "Nguồn này đang từ chối truy cập tự động (mã 403)."
            404 -> "Không tìm thấy trang (mã 404)."
            else -> "Máy chủ trả về mã lỗi HTTP $status."
        }

        private fun parseCharset(contentType: String?): Charset {
            if (contentType.isNullOrBlank()) return Charsets.UTF_8
            val m = Regex("""charset\s*=\s*["']?([a-zA-Z0-9._-]+)""", RegexOption.IGNORE_CASE).find(contentType)
            val name = m?.groupValues?.getOrNull(1)?.trim() ?: return Charsets.UTF_8
            return try {
                Charset.forName(name)
            } catch (_: Throwable) {
                Charsets.UTF_8
            }
        }
    }
}
