package com.docdoc.app

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Tầng 3 trong cơ chế tải 3 tầng: trình duyệt WebView ẩn (bật JavaScript + Cookie)
 * dùng khi Cronet (Tầng 1) và HttpsURLConnection (Tầng 2) bị chặn bởi thử thách
 * JS cookie hoặc Cloudflare. Chỉ chấp nhận https://, có timeout cứng và luôn destroy()
 * để tránh rò rỉ bộ nhớ. Chuyển thể thuần Android từ TtsFileSaverPlugin.kt bản cũ.
 */
class WebViewFetcher(context: Context) {
    private val appCtx = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeViews: MutableSet<WebView> = Collections.synchronizedSet(mutableSetOf())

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
                val view = WebView(appCtx)
                wv = view
                activeViews.add(view)

                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(view, true)

                view.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    allowFileAccess = false
                    allowContentAccess = false
                    // Loại bỏ dấu hiệu embedded WebView ("; wv") để tránh tường lửa chặn nhầm
                    userAgentString = userAgentString
                        .replace("; wv", "")
                        .replace(Regex("\\s+Version/\\d+(?:\\.\\d+)*"), "")
                }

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

                fun inspectLoadedPage(loadedUrl: String) {
                    if (done.get()) return
                    view.evaluateJavascript("(document.documentElement ? document.documentElement.outerHTML : '')") { rawHtml ->
                        if (done.get()) return@evaluateJavascript
                        val html = decodeJsString(rawHtml)
                        if (isChallengePage(html)) {
                            // Đợi script xác thực cookie / Cloudflare hoàn tất rồi kiểm tra lại
                            localHandler.postDelayed({ inspectLoadedPage(view.url ?: loadedUrl) }, 1200L)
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
                        } else {
                            if (!loadedUrl.startsWith("https://", ignoreCase = true)) {
                                cleanupAndFinish(false, "Trang chuyển hướng sang địa chỉ không an toàn.")
                            } else if (html.isBlank()) {
                                cleanupAndFinish(false, "Không nhận được nội dung trang qua WebView.")
                            } else {
                                cleanupAndFinish(true, html, loadedUrl, 200)
                            }
                        }
                    }
                }

                view.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                        val next = request?.url?.toString().orEmpty()
                        return !next.startsWith("https://", ignoreCase = true)
                    }

                    override fun onPageFinished(v: WebView?, loadedUrl: String?) {
                        if (done.get() || loadedUrl.isNullOrBlank() || loadedUrl == "about:blank") return
                        localHandler.postDelayed({ inspectLoadedPage(loadedUrl) }, 300L)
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
        private const val DEFAULT_TIMEOUT_MS = 15_000L
        private const val MIN_TIMEOUT_MS = 3_000L
        private const val MAX_TIMEOUT_MS = 20_000L
        private const val MAX_CHARS = 3_000_000

        private val RAW_FEED_RE = Regex("""\.(rss|xml)(\?|$)|/rss(/|$)""", RegexOption.IGNORE_CASE)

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
