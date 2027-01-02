package com.docdoc.app

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.net.CronetProviderInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.chromium.net.CronetEngine
import org.chromium.net.CronetException
import org.chromium.net.UrlRequest
import org.chromium.net.UrlResponseInfo
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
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
 * Khách hàng HTTP 3 tầng tự động thuần Android (không phụ thuộc Capacitor):
 *  - Tầng 1: Cronet (HTTP/3 QUIC, HTTP/2, Brotli, cache đĩa 10 MB)
 *  - Tầng 2: HttpsURLConnection (khi Cronet lỗi mạng, HTTP 403/429/5xx, rỗng hoặc dính challenge)
 *  - Tầng 3: WebViewFetcher ẩn (bật JavaScript + Cookie để vượt thử thách Cloudflare / JS cookie)
 */
class CronetHttpClient(context: Context) {
    private val appCtx = context.applicationContext
    private val webViewFetcher = WebViewFetcher(appCtx)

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
        quicHints: List<String> = emptyList(),
        enableFallback: Boolean = true,
        bypassCache: Boolean = false
    ): HttpFetchResult {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
            throw IllegalArgumentException("Chỉ hỗ trợ địa chỉ https://")
        }
        val cappedTimeout = timeoutMs.coerceIn(3000L, MAX_TIMEOUT_MS)

        // Tầng 1: Cronet (HTTP/3 QUIC, HTTP/2, Brotli)
        var lastResult: HttpFetchResult? = null
        var lastError: Throwable? = null
        try {
            val res = fetchCronetOnly(cleanUrl, headers, cappedTimeout, quicHints, bypassCache)
            if (!enableFallback) return res
            if (!shouldCascadeToNextTier(res)) return res
            if (isNonRetryableClientError(res.status)) return res
            lastResult = res
            Log.i(TAG, "Tầng 1 (Cronet) chưa đạt (status=${res.status}, len=${res.data.length}) -> chuyển Tầng 2: $cleanUrl")
        } catch (t: Throwable) {
            if (!enableFallback) throw t
            lastError = t
            Log.i(TAG, "Tầng 1 (Cronet) lỗi (${t.message}) -> chuyển Tầng 2: $cleanUrl")
        }

        // Tầng 2: HttpsURLConnection
        try {
            val res = fetchWithHttpUrlConnection(cleanUrl, headers, cappedTimeout, bypassCache)
            if (!shouldCascadeToNextTier(res)) return res
            if (isNonRetryableClientError(res.status)) return res
            lastResult = res
            Log.i(TAG, "Tầng 2 (HttpsURLConnection) chưa đạt (status=${res.status}, len=${res.data.length}) -> chuyển Tầng 3: $cleanUrl")
        } catch (t: Throwable) {
            lastError = t
            Log.i(TAG, "Tầng 2 (HttpsURLConnection) lỗi (${t.message}) -> chuyển Tầng 3: $cleanUrl")
        }

        // Tầng 3: WebView ẩn (JavaScript + Cookie) cho trang Cloudflare / JS challenge
        try {
            val wvTimeout = maxOf(cappedTimeout, 15_000L).coerceAtMost(20_000L)
            val res = webViewFetcher.fetch(cleanUrl, timeoutMs = wvTimeout)
            if (res.status == 200 && res.data.isNotBlank()) return res
            lastResult = res
        } catch (t: Throwable) {
            lastError = t
            Log.w(TAG, "Tầng 3 (WebView) lỗi (${t.message}): $cleanUrl")
        }

        return lastResult ?: throw (lastError ?: IllegalStateException("Không tải được trang sau cả 3 tầng dự phòng."))
    }

    /** Tải trực tiếp bằng WebView ẩn (JavaScript + Cookie) để cứu các bài báo bị thiếu nội dung ở HTML thô. */
    suspend fun fetchViaWebView(
        url: String,
        timeoutMs: Long = 15_000L
    ): HttpFetchResult {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
            throw IllegalArgumentException("Chỉ hỗ trợ địa chỉ https://")
        }
        val cappedTimeout = timeoutMs.coerceIn(5_000L, 20_000L)
        return webViewFetcher.fetch(cleanUrl, timeoutMs = cappedTimeout)
    }

    /** Tải trực tiếp bằng WebView ẩn và chạy Mozilla Readability.js ngay trên cây DOM thật. */
    suspend fun fetchViaWebViewWithReadability(
        url: String,
        timeoutMs: Long = 15_000L
    ): WebViewReadabilityResult {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
            throw IllegalArgumentException("Chỉ hỗ trợ địa chỉ https://")
        }
        val cappedTimeout = timeoutMs.coerceIn(5_000L, 20_000L)
        return webViewFetcher.fetchWithReadability(cleanUrl, timeoutMs = cappedTimeout)
    }

    private suspend fun fetchCronetOnly(
        cleanUrl: String,
        headers: Map<String, String>,
        cappedTimeout: Long,
        quicHints: List<String>,
        bypassCache: Boolean = false
    ): HttpFetchResult = suspendCancellableCoroutine { cont ->
        val host = try { Uri.parse(cleanUrl).host?.trim()?.lowercase(Locale.ROOT).orEmpty() } catch (_: Throwable) { "" }
        if (host.isEmpty()) {
            cont.resumeWithException(IllegalArgumentException("Địa chỉ không hợp lệ."))
            return@suspendCancellableCoroutine
        }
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
                if (bypassCache) reqBuilder.disableCache()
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

    private suspend fun fetchWithHttpUrlConnection(
        startUrl: String,
        headers: Map<String, String>,
        timeoutMs: Long,
        bypassCache: Boolean = false
    ): HttpFetchResult = withContext(Dispatchers.IO) {
        var currentUrl = startUrl
        var redirects = 0
        while (true) {
            if (!currentUrl.startsWith("https://", ignoreCase = true)) {
                throw IllegalStateException("Trang chuyển hướng sang địa chỉ không an toàn")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                if (bypassCache) useCaches = false
                connectTimeout = timeoutMs.toInt()
                readTimeout = timeoutMs.toInt()
                headers.forEach { (k, v) ->
                    if (k.equals("Connection", ignoreCase = true) ||
                        k.equals("Host", ignoreCase = true) ||
                        k.equals("Content-Length", ignoreCase = true)
                    ) return@forEach
                    if (v.isNotBlank()) setRequestProperty(k, v)
                }
            }
            try {
                val status = conn.responseCode
                if (status in 301..303 || status == 307 || status == 308) {
                    val loc = conn.getHeaderField("Location").orEmpty().trim()
                    if (loc.isEmpty() || ++redirects > MAX_REDIRECTS) {
                        throw IllegalStateException("Chuyển hướng không hợp lệ hoặc quá nhiều lần")
                    }
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    continue
                }
                val contentType = conn.contentType.orEmpty()
                val charset = parseCharset(contentType)
                val stream = if (status in 200..299) conn.inputStream else conn.errorStream
                val out = ByteArrayOutputStream(16_384)
                if (stream != null) {
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        if (out.size() + n > MAX_BYTES) {
                            throw IllegalStateException("Trang quá lớn")
                        }
                        out.write(buf, 0, n)
                    }
                    stream.close()
                }
                return@withContext HttpFetchResult(
                    url = currentUrl,
                    status = status,
                    data = String(out.toByteArray(), charset),
                    protocol = "https-url-connection",
                    contentType = contentType
                )
            } finally {
                conn.disconnect()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        throw IllegalStateException("Không tải được qua HttpsURLConnection.")
    }

    fun shutdown() {
        webViewFetcher.destroyAll()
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

        const val WIKIMEDIA_UA = "TamTinhAndroid (https://github.com/linmystory/Tam-tinh)"
        const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        private fun isNonRetryableClientError(status: Int): Boolean =
            status == 400 || status == 401 || status == 404 || status == 410

        private fun shouldCascadeToNextTier(res: HttpFetchResult): Boolean {
            if (res.status != 200) return true
            if (res.data.isBlank()) return true
            if (WebViewFetcher.isChallengePage(res.data)) return true
            return false
        }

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
