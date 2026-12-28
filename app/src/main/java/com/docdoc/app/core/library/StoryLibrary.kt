package com.docdoc.app

import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.net.URLEncoder

data class StorySource(
    val id: String,
    val name: String,
    val bases: List<String>
)

data class StorySearchItem(
    val sourceId: String,
    val title: String,
    val url: String
)

data class StoryChapterItem(
    val title: String,
    val url: String
)

/**
 * 4 nguồn truyện chữ tiếng Việt thuần Android (tf, mtc, ttv, mth).
 * Hỗ trợ tìm kiếm HTML, lấy mục lục chương, đọc nội dung chương,
 * tự động chuyển tên miền dự phòng và cập nhật động từ trang-thai/library.json.
 */
class StoryLibrary(
    private val store: AppStore,
    private val http: CronetHttpClient
) {
    @Volatile
    var sources: Map<String, StorySource> = loadCachedOrDefault()
        private set

    fun quicHints(): List<String> = sources.values
        .flatMap { it.bases }
        .mapNotNull { Regex("^https://([^/]+)").find(it)?.groupValues?.get(1)?.lowercase() }
        .distinct()

    suspend fun refreshConfig(remoteConfigUrl: String): Boolean {
        if (!remoteConfigUrl.startsWith("https://", ignoreCase = true)) return false
        val res = try {
            http.fetch(remoteConfigUrl)
        } catch (_: Throwable) {
            return false
        }
        if (res.status != 200) return false
        val parsed = parseConfig(res.data)
        if (parsed.isEmpty()) return false
        store.putString(KEY_LIB_CONFIG, res.data)
        sources = parsed
        http.registerQuicHosts(quicHints())
        return true
    }

    suspend fun fetchWithFallback(sourceId: String, relativePath: String): HttpFetchResult {
        val source = sources[sourceId]
            ?: throw IllegalArgumentException("Không tìm thấy nguồn truyện: $sourceId")
        val path = if (relativePath.startsWith("/")) relativePath else "/$relativePath"
        var lastError: Throwable? = null
        for (base in source.bases) {
            val fullUrl = base.trimEnd('/') + path
            try {
                val res = http.fetch(fullUrl, quicHints = quicHints())
                if (res.status == 200) return res
                lastError = IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                DiagLogger.event("story", "[$sourceId] err=${t.message} url=$fullUrl")
                lastError = t
            }
        }
        throw (lastError ?: IllegalStateException("Không tải được từ ${source.name}."))
    }

    suspend fun search(sourceId: String, query: String): List<StorySearchItem> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val path = when (sourceId) {
            "tf" -> "/tim-kiem/?tukhoa=$q"
            "mtc" -> "/tim-kiem/?q=$q"
            "ttv" -> "/ket-qua-tim-kiem?term=$q"
            "mth" -> "/tim-kiem/?tukhoa=$q"
            else -> throw IllegalArgumentException("Nguồn truyện không hợp lệ: $sourceId")
        }
        val res = fetchWithFallback(sourceId, path)
        val baseHost = Regex("^https://[^/]+").find(res.url)?.value.orEmpty()
        val linkRe = Regex("(?i)<a[^>]*href=\"([^\"]+)\"[^>]*title=\"([^\"]{3,120})\"")
        val seen = HashSet<String>()
        return buildList {
            for (m in linkRe.findAll(res.data)) {
                val rawHref = m.groupValues[1].trim()
                val title = DocumentReader.stripHtml(m.groupValues[2]).trim()
                if (title.length < 3 || rawHref.contains("javascript:") || rawHref.contains("/the-loai/")) continue
                val full = when {
                    rawHref.startsWith("https://") -> rawHref
                    rawHref.startsWith("/") -> "$baseHost$rawHref"
                    else -> continue
                }
                if (!seen.add(full)) continue
                add(StorySearchItem(sourceId, title, full))
                if (size >= 25) break
            }
        }
    }

    suspend fun browseCategory(sourceId: String, categorySlug: String): List<StorySearchItem> {
        val slug = categorySlug.trim().lowercase()
        val path = when (sourceId) {
            "tf" -> when (slug) {
                "hot" -> "/danh-sach/truyen-hot/"
                "moi" -> "/danh-sach/truyen-moi/"
                "full" -> "/danh-sach/truyen-full/"
                else -> "/the-loai/$slug/"
            }
            "mtc" -> when (slug) {
                "hot" -> "/danh-sach/truyen-hot/"
                "full" -> "/danh-sach/truyen-full/"
                "tien-hiep-hay" -> "/danh-sach/truyen-tien-hiep-hay/"
                "kiem-hiep-hay" -> "/danh-sach/kiem-hiep-hay/"
                else -> "/the-loai/$slug/"
            }
            "ttv" -> if (slug == "moi") "/tong-hop?sort=moi" else "/the-loai/$slug"
            "mth" -> when (slug) {
                "hot" -> "/danh-sach/truyen-hot/"
                "moi" -> "/danh-sach/truyen-moi/"
                "full" -> "/danh-sach/truyen-full/"
                else -> "/the-loai/$slug/"
            }
            else -> throw IllegalArgumentException("Nguồn truyện không hợp lệ: $sourceId")
        }
        val res = fetchWithFallback(sourceId, path)
        val baseHost = Regex("^https://[^/]+").find(res.url)?.value.orEmpty()
        val linkRe = Regex("(?i)<a[^>]*href=\"([^\"]+)\"[^>]*title=\"([^\"]{3,120})\"")
        val seen = HashSet<String>()
        return buildList {
            for (m in linkRe.findAll(res.data)) {
                val rawHref = m.groupValues[1].trim()
                val title = DocumentReader.stripHtml(m.groupValues[2]).trim()
                if (title.length < 3 || rawHref.contains("javascript:") || rawHref.contains("/the-loai/") || rawHref.contains("/danh-sach/")) continue
                val full = when {
                    rawHref.startsWith("https://") -> rawHref
                    rawHref.startsWith("/") -> "$baseHost$rawHref"
                    else -> continue
                }
                if (!seen.add(full)) continue
                add(StorySearchItem(sourceId, title, full))
                if (size >= 30) break
            }
        }
    }

    suspend fun fetchChapters(storyUrl: String, maxPages: Int = 20): List<StoryChapterItem> {
        val chapRe = Regex("""(?i)<a[^>]*href="([^"]*chuong[^"]*)"[^>]*>\s*([^<]{2,120})\s*</a>""")
        val nextPageRe = Regex("""(?is)<a[^>]*href="([^"]+)"[^>]*(?:rel="next"|title="[^"]*(?:tiếp|next)[^"]*")[^>]*>""")
        val seenChapters = HashSet<String>()
        val seenPages = HashSet<String>()
        val out = mutableListOf<StoryChapterItem>()
        var currentUrl = storyUrl
        var pageCount = 0

        while (currentUrl.isNotBlank() && pageCount < maxPages && seenPages.add(currentUrl)) {
            pageCount++
            val res = http.fetch(currentUrl, quicHints = quicHints())
            if (res.status != 200) {
                if (pageCount == 1) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
                break
            }
            val baseHost = Regex("^https://[^/]+").find(res.url)?.value.orEmpty()
            var addedOnPage = 0
            for (m in chapRe.findAll(res.data)) {
                val rawHref = m.groupValues[1].trim()
                val title = DocumentReader.stripHtml(m.groupValues[2]).trim()
                val full = when {
                    rawHref.startsWith("https://", ignoreCase = true) -> rawHref
                    rawHref.startsWith("/") -> "$baseHost$rawHref"
                    else -> continue
                }
                if (!seenChapters.add(full)) continue
                out.add(StoryChapterItem(title, full))
                addedOnPage++
            }
            if (addedOnPage == 0) break
            val nextHref = nextPageRe.find(res.data)?.groupValues?.get(1)?.replace("&amp;", "&")?.trim().orEmpty()
            currentUrl = when {
                nextHref.startsWith("https://", ignoreCase = true) -> nextHref
                nextHref.startsWith("/") && baseHost.isNotEmpty() -> "$baseHost$nextHref"
                else -> ""
            }
        }
        return out
    }

    suspend fun fetchChapterText(chapterUrl: String): String {
        val res = http.fetch(chapterUrl, quicHints = quicHints())
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        val openMarkers = listOf(
            Regex("(?is)<div[^>]*(?:id|class)=\"[^\"]*chapter-c[^\"]*\"[^>]*>"),
            Regex("(?is)<div[^>]*(?:id|class)=\"[^\"]*chapter-content[^\"]*\"[^>]*>"),
            Regex("(?is)<div[^>]*(?:id|class)=\"[^\"]*box-chap[^\"]*\"[^>]*>")
        )
        val rawBody = openMarkers.firstNotNullOfOrNull { extractBalancedDiv(res.data, it) }
            ?: Regex("(?is)<article[^>]*>(.*?)</article>").find(res.data)?.groupValues?.get(1)
            ?: res.data
        return DocumentReader.stripHtml(rawBody)
    }

    private fun extractBalancedDiv(html: String, openRegex: Regex): String? {
        val startMatch = openRegex.find(html) ?: return null
        val contentStart = startMatch.range.last + 1
        var depth = 1
        var pos = contentStart
        val tagRe = Regex("""(?i)<(/?)div\b[^>]*>""")
        while (depth > 0) {
            val m = tagRe.find(html, pos) ?: return html.substring(contentStart)
            if (m.groupValues[1] == "/") {
                depth--
                if (depth == 0) return html.substring(contentStart, m.range.first)
            } else {
                depth++
            }
            pos = m.range.last + 1
        }
        return null
    }

    private fun loadCachedOrDefault(): Map<String, StorySource> {
        val cached = store.getString(KEY_LIB_CONFIG, "")
        if (cached.isNotBlank()) {
            val parsed = parseConfig(cached)
            if (parsed.isNotEmpty()) return parsed
        }
        return DEFAULT_SOURCES
    }

    private fun parseConfig(raw: String): Map<String, StorySource> = try {
        val root = JSONObject(raw)
        val out = linkedMapOf<String, StorySource>()
        for ((id, def) in DEFAULT_SOURCES) {
            val obj = root.optJSONObject(id)
            val basesArr = obj?.optJSONArray("bases")
            val bases = mutableListOf<String>()
            if (basesArr != null) {
                for (i in 0 until basesArr.length()) {
                    val u = basesArr.optString(i, "").trim().trimEnd('/')
                    if (u.startsWith("https://", ignoreCase = true)) bases.add(u)
                }
            }
            out[id] = def.copy(bases = bases.ifEmpty { def.bases })
        }
        out
    } catch (_: Throwable) {
        emptyMap()
    }

    companion object {
        private const val KEY_LIB_CONFIG = "cached_library_config"

        val DEFAULT_SOURCES = linkedMapOf(
            "tf" to StorySource(
                id = "tf",
                name = "Truyện Full",
                bases = listOf("https://truyenfull.live", "https://truyenfull.li", "https://truyenfull.com.co")
            ),
            "mtc" to StorySource(
                id = "mtc",
                name = "Mê Truyện Chữ",
                bases = listOf("https://metruyenchu.com.vn")
            ),
            "ttv" to StorySource(
                id = "ttv",
                name = "Tàng Thư Viện",
                bases = listOf("https://tangthuvien.org")
            ),
            "mth" to StorySource(
                id = "mth",
                name = "MeTruyenHot",
                bases = listOf("https://metruyenhot.fit")
            )
        )
    }
}
