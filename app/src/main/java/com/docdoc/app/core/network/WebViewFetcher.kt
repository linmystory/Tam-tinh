package com.docdoc.app

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Collections
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class WebViewReadabilityResult(
    val url: String,
    val html: String,
    val title: String = "",
    val byline: String = "",
    val textContent: String = "",
    val contentHtml: String = "",
    val length: Int = 0
)

/**
 * Tầng 3 trong cơ chế tải 3 tầng: trình duyệt WebView ẩn (bật JavaScript + Cookie)
 * dùng khi Cronet (Tầng 1) và HttpsURLConnection (Tầng 2) bị chặn bởi thử thách
 * JS cookie/Cloudflare hoặc bài báo chỉ trả khung HTML rỗng (lazy-load/SPA).
 *
 * Từ v5.6.4:
 *  - Chặn tài nguyên phụ không cần thiết (ảnh, video, phông chữ, quảng cáo, analytics)
 *    qua shouldInterceptRequest để tăng tốc tải đáng kể và tiết kiệm RAM/pin.
 *  - Chờ DOM ổn định (độ dài innerText ngừng tăng) trước khi trích xuất.
 *  - Hỗ trợ chạy trực tiếp Mozilla Readability.js (assets/readability/Readability.js)
 *    ngay trên cây DOM thật đã dựng xong (giống kiến trúc Firefox Reader View).
 */
class WebViewFetcher(context: Context) {
    private val appCtx = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeViews: MutableSet<WebView> = Collections.synchronizedSet(mutableSetOf())

    @Volatile
    private var cachedReadabilityJs: String? = null

    private fun getReadabilityJs(): String {
        cachedReadabilityJs?.let { return it }
        val loaded = try {
            appCtx.assets.open(READABILITY_ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Throwable) {
            ""
        }
        if (loaded.isNotBlank()) cachedReadabilityJs = loaded
        return loaded
    }

    suspend fun fetch(
        url: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        raw: Boolean = looksLikeRawFeed(url)
    ): HttpFetchResult = suspendCancellableCoroutine { cont ->
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
            cont.resumeWithException(IllegalArgumentException("Chỉ hỗ trợ địa chỉ https://"))
            return@suspendCancellableCoroutine
        }
        val parsed = try { Uri.parse(cleanUrl) } catch (_: Throwable) { null }
        if (parsed == null || parsed.host.isNullOrBlank()) {
            cont.resumeWithException(IllegalArgumentException("Địa chỉ không hợp lệ."))
            return@suspendCancellableCoroutine
        }
        val cappedTimeout = timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS)

        val done = AtomicBoolean(false)
        val fetchStarted = AtomicBoolean(false)
        val lastTextLen = AtomicInteger(-1)
        val stablePolls = AtomicInteger(0)
        val localHandler = Handler(Looper.getMainLooper())
        var wv: WebView? = null

        fun cleanupAndFinish(ok: Boolean, payload: String, finalUrl: String = cleanUrl, status: Int = 200) {
            if (!done.compareAndSet(false, true)) return
            localHandler.removeCallbacksAndMessages(null)
            val v = wv
            wv = null
            if (v != null) {
                activeViews.remove(v)
                try { v.stopLoading() } catch (_: Throwable) {}
                try { v.webViewClient = WebViewClient() } catch (_: Throwable) {}
                try { v.destroy() } catch (_: Throwable) {}
            }
            if (!cont.isActive) return
            if (ok) {
                if (payload.length > MAX_CHARS) {
                    cont.resumeWithException(IllegalStateException("Trang quá lớn."))
                } else {
                    cont.resume(
                        HttpFetchResult(
                            url = finalUrl,
                            status = status,
                            data = payload,
                            protocol = "webview",
                            contentType = if (raw) "application/xml; charset=utf-8" else "text/html; charset=utf-8"
                        )
                    )
                }
            } else {
                cont.resumeWithException(IllegalStateException(payload))
            }
        }

        cont.invokeOnCancellation {
            mainHandler.post {
                cleanupAndFinish(false, "Yêu cầu WebView đã bị hủy.")
            }
        }

        mainHandler.post {
            if (done.get()) return@post
            try {
                val view = createConfiguredWebView()
                wv = view
                activeViews.add(view)

                val timeoutRunnable = Runnable {
                    cleanupAndFinish(false, "Hết thời gian chờ xác thực trang web (WebView).")
                }
                localHandler.postDelayed(timeoutRunnable, cappedTimeout)

                fun pollRawFetch(targetUrl: String, attempts: Int) {
                    if (done.get()) return
                    if (attempts <= 0) {
                        cleanupAndFinish(false, "Không tải được dữ liệu RSS qua WebView ẩn.")
                        return
                    }
                    view.evaluateJavascript("window.__tdWvFetch || ''") { rawResult ->
                        if (done.get()) return@evaluateJavascript
                        val s = decodeJsString(rawResult)
                        if (s.isEmpty()) {
                            localHandler.postDelayed({ pollRawFetch(targetUrl, attempts - 1) }, 250L)
                            return@evaluateJavascript
                        }
                        try {
                            val obj = JSONObject(s)
                            if (obj.optBoolean("ok")) {
                                val data = obj.optString("text", "")
                                val resUrl = obj.optString("url", targetUrl)
                                val st = obj.optInt("status", 200)
                                if (!resUrl.startsWith("https://", ignoreCase = true)) {
                                    cleanupAndFinish(false, "Trang chuyển hướng sang địa chỉ không an toàn.")
                                } else if (st != 200) {
                                    cleanupAndFinish(false, "Không tải được qua WebView (mã $st).")
                                } else {
                                    cleanupAndFinish(true, data, resUrl, st)
                                }
                            } else {
                                cleanupAndFinish(false, obj.optString("error", "Lỗi tải dữ liệu qua WebView ẩn."))
                            }
                        } catch (_: Throwable) {
                            cleanupAndFinish(false, "Không đọc được phản hồi từ WebView ẩn.")
                        }
                    }
                }

                fun inspectLoadedPage(loadedUrl: String, attemptsLeft: Int) {
                    if (done.get()) return
                    view.evaluateJavascript("(document.documentElement ? document.documentElement.outerHTML : '')") { rawHtml ->
                        if (done.get()) return@evaluateJavascript
                        val html = decodeJsString(rawHtml)
                        if (isChallengePage(html)) {
                            localHandler.postDelayed({ inspectLoadedPage(view.url ?: loadedUrl, attemptsLeft) }, 1000L)
                            return@evaluateJavascript
                        }
                        if (raw) {
                            if (fetchStarted.compareAndSet(false, true)) {
                                val quotedUrl = JSONObject.quote(cleanUrl)
                                val js = """
                                    (function(){
                                      window.__tdWvFetch = '';
                                      fetch($quotedUrl, { credentials: 'include' })
                                        .then(function(r){ return r.text().then(function(t){ return { ok: true, status: r.status, url: r.url || $quotedUrl, text: t }; }); })
                                        .then(function(o){ window.__tdWvFetch = JSON.stringify(o); })
                                        .catch(function(e){ window.__tdWvFetch = JSON.stringify({ ok: false, error: String(e && e.message || e) }); });
                                    })();
                                """.trimIndent()
                                view.evaluateJavascript(js, null)
                                localHandler.postDelayed({ pollRawFetch(cleanUrl, 32) }, 250L)
                            }
                            return@evaluateJavascript
                        }
                        // Chờ DOM ổn định trước khi trả HTML (tránh cắt cụt bài lazy-load)
                        view.evaluateJavascript("(document.body && document.body.innerText ? document.body.innerText.trim().length : 0)") { lenRaw ->
                            if (done.get()) return@evaluateJavascript
                            val curLen = lenRaw?.trim()?.toIntOrNull() ?: 0
                            val prev = lastTextLen.getAndSet(curLen)
                            val stable = if (curLen > 0 && curLen == prev) stablePolls.incrementAndGet() else {
                                stablePolls.set(0); 0
                            }
                            val ready = (stable >= 1 && curLen >= 400) || stable >= 2 || attemptsLeft <= 0
                            if (!ready) {
                                localHandler.postDelayed({ inspectLoadedPage(view.url ?: loadedUrl, attemptsLeft - 1) }, 350L)
                                return@evaluateJavascript
                            }
                            if (!loadedUrl.startsWith("https://", ignoreCase = true)) {
                                cleanupAndFinish(false, "Trang chuyển hướng sang địa chỉ không an toàn.")
                            } else if (html.isBlank()) {
                                cleanupAndFinish(false, "Không nhận được nội dung trang qua WebView.")
                            } else {
                                cleanupAndFinish(true, html, view.url ?: loadedUrl, 200)
                            }
                        }
                    }
                }

                view.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(v: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        return maybeBlockSubresource(request)
                    }

                    override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                        val next = request?.url?.toString().orEmpty()
                        return !next.startsWith("https://", ignoreCase = true)
                    }

                    override fun onPageFinished(v: WebView?, loadedUrl: String?) {
                        if (done.get() || loadedUrl.isNullOrBlank() || loadedUrl == "about:blank") return
                        localHandler.postDelayed({ inspectLoadedPage(loadedUrl, MAX_STABILITY_POLLS) }, 250L)
                    }

                    override fun onReceivedError(
                        v: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            val code = error?.errorCode ?: -1
                            val desc = error?.description?.toString().orEmpty()
                            cleanupAndFinish(false, "Không tải được trang qua WebView ($code: $desc).")
                        }
                    }
                }

                view.loadUrl(cleanUrl)
            } catch (t: Throwable) {
                cleanupAndFinish(false, "Không khởi tạo được WebView ẩn: ${t.message}")
            }
        }
    }

    /**
     * Mở trang trong WebView ẩn (chặn ảnh/video/font/quảng cáo), chờ DOM ổn định rồi
     * chạy trực tiếp Mozilla Readability.js trên cây DOM thật để trả về cả HTML sau render
     * lẫn kết quả bóc tách chuẩn Firefox Reader View.
     */
    suspend fun fetchWithReadability(
        url: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): WebViewReadabilityResult = suspendCancellableCoroutine { cont ->
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
            cont.resumeWithException(IllegalArgumentException("Chỉ hỗ trợ địa chỉ https://"))
            return@suspendCancellableCoroutine
        }
        val parsed = try { Uri.parse(cleanUrl) } catch (_: Throwable) { null }
        if (parsed == null || parsed.host.isNullOrBlank()) {
            cont.resumeWithException(IllegalArgumentException("Địa chỉ không hợp lệ."))
            return@suspendCancellableCoroutine
        }
        val cappedTimeout = timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS)
        val readabilityJs = getReadabilityJs()

        val done = AtomicBoolean(false)
        val lastTextLen = AtomicInteger(-1)
        val stablePolls = AtomicInteger(0)
        val localHandler = Handler(Looper.getMainLooper())
        var wv: WebView? = null

        fun cleanupAndFinishOk(result: WebViewReadabilityResult) {
            if (!done.compareAndSet(false, true)) return
            localHandler.removeCallbacksAndMessages(null)
            val v = wv
            wv = null
            if (v != null) {
                activeViews.remove(v)
                try { v.stopLoading() } catch (_: Throwable) {}
                try { v.webViewClient = WebViewClient() } catch (_: Throwable) {}
                try { v.destroy() } catch (_: Throwable) {}
            }
            if (!cont.isActive) return
            cont.resume(result)
        }

        fun cleanupAndFinishErr(message: String) {
            if (!done.compareAndSet(false, true)) return
            localHandler.removeCallbacksAndMessages(null)
            val v = wv
            wv = null
            if (v != null) {
                activeViews.remove(v)
                try { v.stopLoading() } catch (_: Throwable) {}
                try { v.webViewClient = WebViewClient() } catch (_: Throwable) {}
                try { v.destroy() } catch (_: Throwable) {}
            }
            if (!cont.isActive) return
            cont.resumeWithException(IllegalStateException(message))
        }

        cont.invokeOnCancellation {
            mainHandler.post {
                cleanupAndFinishErr("Yêu cầu WebView Readability đã bị hủy.")
            }
        }

        mainHandler.post {
            if (done.get()) return@post
            try {
                val view = createConfiguredWebView()
                wv = view
                activeViews.add(view)

                val timeoutRunnable = Runnable {
                    cleanupAndFinishErr("Hết thời gian chờ dựng trang bài báo (WebView Readability).")
                }
                localHandler.postDelayed(timeoutRunnable, cappedTimeout)

                fun runReadabilityExtraction(finalUrl: String, renderedHtml: String) {
                    if (done.get()) return
                    if (readabilityJs.isBlank()) {
                        cleanupAndFinishOk(WebViewReadabilityResult(url = finalUrl, html = renderedHtml))
                        return
                    }
                    val runJs = """
                        (function(){
                          try {
                            var docClone = document.cloneNode(true);
                            var reader = new Readability(docClone, { charThreshold: 200 });
                            var art = reader.parse();
                            if (!art) return JSON.stringify({ ok: false });
                            return JSON.stringify({
                              ok: true,
                              title: art.title || '',
                              byline: art.byline || '',
                              textContent: art.textContent || '',
                              content: art.content || '',
                              length: art.length || 0
                            });
                          } catch (e) {
                            return JSON.stringify({ ok: false, error: String(e && e.message || e) });
                          }
                        })();
                    """.trimIndent()
                    view.evaluateJavascript(readabilityJs) {
                        if (done.get()) return@evaluateJavascript
                        view.evaluateJavascript(runJs) { rawJson ->
                        if (done.get()) return@evaluateJavascript
                        val s = decodeJsString(rawJson)
                        val parsedObj = try {
                            if (s.isNotBlank()) JSONObject(s) else null
                        } catch (_: Throwable) {
                            null
                        }
                        if (parsedObj != null && parsedObj.optBoolean("ok")) {
                            cleanupAndFinishOk(
                                WebViewReadabilityResult(
                                    url = finalUrl,
                                    html = renderedHtml,
                                    title = parsedObj.optString("title", "").trim(),
                                    byline = parsedObj.optString("byline", "").trim(),
                                    textContent = parsedObj.optString("textContent", ""),
                                    contentHtml = parsedObj.optString("content", ""),
                                    length = parsedObj.optInt("length", 0)
                                )
                            )
                        } else {
                            cleanupAndFinishOk(WebViewReadabilityResult(url = finalUrl, html = renderedHtml))
                        }
                        }
                    }
                }

                fun waitForDomAndExtract(loadedUrl: String, attemptsLeft: Int) {
                    if (done.get()) return
                    view.evaluateJavascript("(document.documentElement ? document.documentElement.outerHTML : '')") { rawHtml ->
                        if (done.get()) return@evaluateJavascript
                        val html = decodeJsString(rawHtml)
                        if (isChallengePage(html)) {
                            localHandler.postDelayed({ waitForDomAndExtract(view.url ?: loadedUrl, attemptsLeft) }, 1000L)
                            return@evaluateJavascript
                        }
                        view.evaluateJavascript("(document.body && document.body.innerText ? document.body.innerText.trim().length : 0)") { lenRaw ->
                            if (done.get()) return@evaluateJavascript
                            val curLen = lenRaw?.trim()?.toIntOrNull() ?: 0
                            val prev = lastTextLen.getAndSet(curLen)
                            val stable = if (curLen > 0 && curLen == prev) stablePolls.incrementAndGet() else {
                                stablePolls.set(0); 0
                            }
                            val ready = (stable >= 1 && curLen >= 400) || stable >= 2 || attemptsLeft <= 0
                            if (!ready) {
                                localHandler.postDelayed({ waitForDomAndExtract(view.url ?: loadedUrl, attemptsLeft - 1) }, 350L)
                                return@evaluateJavascript
                            }
                            val finalUrl = view.url ?: loadedUrl
                            if (!finalUrl.startsWith("https://", ignoreCase = true)) {
                                cleanupAndFinishErr("Trang chuyển hướng sang địa chỉ không an toàn.")
                            } else if (html.isBlank()) {
                                cleanupAndFinishErr("Không nhận được nội dung trang qua WebView.")
                            } else if (html.length > MAX_CHARS) {
                                cleanupAndFinishErr("Trang quá lớn.")
                            } else {
                                runReadabilityExtraction(finalUrl, html)
                            }
                        }
                    }
                }

                view.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(v: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        return maybeBlockSubresource(request)
                    }

                    override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                        val next = request?.url?.toString().orEmpty()
                        return !next.startsWith("https://", ignoreCase = true)
                    }

                    override fun onPageFinished(v: WebView?, loadedUrl: String?) {
                        if (done.get() || loadedUrl.isNullOrBlank() || loadedUrl == "about:blank") return
                        localHandler.postDelayed({ waitForDomAndExtract(loadedUrl, MAX_STABILITY_POLLS) }, 250L)
                    }

                    override fun onReceivedError(
                        v: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            val code = error?.errorCode ?: -1
                            val desc = error?.description?.toString().orEmpty()
                            cleanupAndFinishErr("Không tải được trang qua WebView ($code: $desc).")
                        }
                    }
                }

                view.loadUrl(cleanUrl)
            } catch (t: Throwable) {
                cleanupAndFinishErr("Không khởi tạo được WebView Readability: ${t.message}")
            }
        }
    }

    private fun createConfiguredWebView(): WebView {
        val view = WebView(appCtx)
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(view, true)

        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = false
            blockNetworkImage = true
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            // Loại bỏ dấu hiệu embedded WebView ("; wv") để tránh tường lửa chặn nhầm
            userAgentString = userAgentString
                .replace("; wv", "")
                .replace(Regex("\\s+Version/\\d+(?:\\.\\d+)*"), "")
        }
        return view
    }

    fun destroyAll() {
        mainHandler.post {
            val copy = synchronized(activeViews) { activeViews.toList().also { activeViews.clear() } }
            for (v in copy) {
                try { v.stopLoading() } catch (_: Throwable) {}
                try { v.webViewClient = WebViewClient() } catch (_: Throwable) {}
                try { v.destroy() } catch (_: Throwable) {}
            }
        }
    }

    companion object {
        private const val READABILITY_ASSET_PATH = "readability/Readability.js"
        private const val DEFAULT_TIMEOUT_MS = 15_000L
        private const val MIN_TIMEOUT_MS = 3_000L
        private const val MAX_TIMEOUT_MS = 20_000L
        private const val MAX_CHARS = 3_000_000
        private const val MAX_STABILITY_POLLS = 8

        private val RAW_FEED_RE = Regex("""\.(rss|xml)(\?|$)|/rss(/|$)""", RegexOption.IGNORE_CASE)
        private val BLOCKED_EXT_RE = Regex(
            """\.(?:png|jpe?g|webp|gif|svg|ico|bmp|avif|woff2?|ttf|otf|eot|mp4|m3u8|ts|webm|mp3|ogg|wav)(?:\?|$)""",
            RegexOption.IGNORE_CASE
        )
        private val BLOCKED_HOSTS = listOf(
            "googlesyndication.com",
            "doubleclick.net",
            "googletagmanager.com",
            "google-analytics.com",
            "googleadservices.com",
            "adservice.google.com",
            "connect.facebook.net",
            "facebook.com/tr",
            "scorecardresearch.com",
            "taboola.com",
            "outbrain.com",
            "criteo.com",
            "mgid.com",
            "admicro.vn",
            "eclick.vn",
            "ants.vn",
            "blueseed.tv"
        )

        private fun emptyBlockedResponse(): WebResourceResponse =
            WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

        fun maybeBlockSubresource(request: WebResourceRequest?): WebResourceResponse? {
            if (request == null || request.isForMainFrame) return null
            val uri = request.url ?: return null
            val path = uri.path.orEmpty().lowercase(Locale.ROOT)
            val full = uri.toString().lowercase(Locale.ROOT)
            if (BLOCKED_EXT_RE.containsMatchIn(path)) {
                return emptyBlockedResponse()
            }
            val host = uri.host.orEmpty().lowercase(Locale.ROOT)
            if (BLOCKED_HOSTS.any { blocked ->
                    if (blocked.contains('/')) full.contains(blocked)
                    else host == blocked || host.endsWith(".$blocked")
                }
            ) {
                return emptyBlockedResponse()
            }
            return null
        }

        fun looksLikeRawFeed(url: String): Boolean = RAW_FEED_RE.containsMatchIn(url)

        fun isChallengePage(html: String): Boolean {
            if (html.isBlank()) return false
            val isCookieChallenge = html.length < 4000 &&
                html.contains("document.cookie", ignoreCase = true) &&
                html.contains("<script", ignoreCase = true)
            val isCfChallenge = html.length < 35_000 && (
                html.contains("cf-browser-verification", ignoreCase = true) ||
                html.contains("challenge-platform", ignoreCase = true) ||
                html.contains("__cf_chl_opt", ignoreCase = true) ||
                html.contains("<title>Just a moment", ignoreCase = true)
            )
            return isCookieChallenge || isCfChallenge
        }

        private fun decodeJsString(raw: String?): String {
            if (raw.isNullOrBlank() || raw == "null") return ""
            return try {
                JSONObject("{\"v\":$raw}").optString("v", "")
            } catch (_: Throwable) {
                ""
            }
        }
    }
}
