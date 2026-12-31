package com.docdoc.app

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import java.net.HttpURLConnection
import java.net.URL

data class NewsPaper(
    val name: String,
    val feeds: Map<Int, List<String>>
)

data class NewsItem(
    val title: String,
    val link: String,
    val summary: String,
    val pubDate: String,
    val source: String
)

/**
 * Danh mục 22 báo / 121 nguồn RSS HTTPS (16 chuyên mục, hỗ trợ nhiều link RSS mỗi báo/mục).
 * Hỗ trợ cập nhật cấu hình động từ GitHub (CronetHttpClient) và lưu cache qua AppStore.
 */
class NewsCatalog(
    context: Context,
    private val store: AppStore = AppStore(context),
    private val http: CronetHttpClient = CronetHttpClient(context)
) {
    private val appCtx = context.applicationContext

    @Volatile
    var papers: List<NewsPaper> = loadCachedOrAsset()
        private set

    fun categoryNames(): List<String> = CATEGORY_NAMES

    fun availableCategories(paperIndex: Int): List<Int> {
        return CATEGORY_NAMES.indices.filter { catIdx ->
            if (paperIndex < 0) papers.any { it.feeds.containsKey(catIdx) }
            else papers.getOrNull(paperIndex)?.feeds?.containsKey(catIdx) == true
        }
    }

    suspend fun refreshFromRemote(remoteJsonUrl: String): Boolean = withContext(Dispatchers.IO) {
        if (!remoteJsonUrl.startsWith("https://", ignoreCase = true)) return@withContext false
        val res = try {
            http.fetch(remoteJsonUrl, bypassCache = true)
        } catch (t: Throwable) {
            DiagEventTracker.error(appCtx, "papers_sync", t)
            return@withContext false
        }
        if (res.status != 200) {
            DiagEventTracker.event(appCtx, "papers_sync", "HTTP ${res.status} from $remoteJsonUrl")
            return@withContext false
        }
        val parsed = parsePapersJson(res.data)
        if (parsed.isEmpty()) return@withContext false
        store.putString(KEY_PAPERS_JSON, res.data)
        papers = parsed
        DiagEventTracker.event(appCtx, "papers_sync", "Updated ${parsed.size} papers")
        true
    }

    suspend fun fetchCategory(paperIndex: Int, categoryIndex: Int): List<NewsItem> = withContext(Dispatchers.IO) {
        val targets = papers.mapIndexedNotNull { idx, p ->
            if (paperIndex >= 0 && idx != paperIndex) null
            else p.feeds[categoryIndex]?.map { p.name to it }
        }.flatten()
        if (targets.isEmpty()) {
            DiagEventTracker.event(appCtx, "news", "No feeds for paper=$paperIndex cat=$categoryIndex")
            return@withContext emptyList()
        }
        val merged = coroutineScope {
            targets.map { (name, url) ->
                async(Dispatchers.IO) { fetchSingleFeed(name, url) }
            }.awaitAll().flatten()
        }
        val seen = HashSet<String>(merged.size)
        val deduped = merged.filter { item ->
            val key = item.link.substringBefore('#').trimEnd('/').lowercase()
            seen.add(key)
        }
        // Sắp xếp mới nhất lên đầu cho MỌI chuyên mục và MỌI đầu báo (tin không đọc được ngày giữ ở cuối).
        deduped.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<NewsItem>> { parsePubDateEpochMs(it.value.pubDate) }
                    .thenBy { it.index }
            )
            .map { it.value }
            .take(MAX_MERGED_ITEMS)
    }

    private suspend fun fetchSingleFeed(name: String, url: String): List<NewsItem> {
        val rssHeaders = mapOf(
            "Accept" to "application/rss+xml, application/atom+xml, application/xml, text/xml;q=0.9, */*;q=0.8",
            "Cache-Control" to "no-cache, no-store, must-revalidate, max-age=0",
            "Pragma" to "no-cache",
            "Expires" to "0",
            "User-Agent" to "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        )
        var body = ""
        var status = 0
        try {
            val res = http.fetch(url, headers = rssHeaders, timeoutMs = 12_000L, bypassCache = true)
            status = res.status
            body = res.data
            if (status == 200 && body.isNotBlank()) {
                val parsed = parseRss(body, name, url)
                if (parsed.isNotEmpty()) {
                    val newestMs = parsed.maxOfOrNull { parsePubDateEpochMs(it.pubDate) } ?: 0L
                    val ageMin = if (newestMs > 0L) ((System.currentTimeMillis() - newestMs) / 60_000L).coerceAtLeast(0L) else -1L
                    DiagEventTracker.event(appCtx, "news", "$name HTTP 200 (${parsed.size} items, age=${ageMin}m, ${res.protocol})")
                    return parsed
                }
            }
            DiagEventTracker.event(appCtx, "news", "$name Cronet HTTP $status len=${body.length}, trying fallback")
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            DiagEventTracker.error(appCtx, "news_cronet", t)
        }

        // Fallback bằng HttpsURLConnection nếu Cronet bị chặn/lỗi hoặc trả rỗng
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                rssHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            conn.useCaches = false
            val code = conn.responseCode
            val rawStream = if (code in 200..299) conn.inputStream else conn.errorStream
            val enc = conn.contentEncoding.orEmpty()
            val text = rawStream?.use { readStreamSmartUtf8(it, enc, maxBytes = 750_000) }.orEmpty()
            conn.disconnect()
            val parsed = if (code in 200..299 && text.isNotBlank()) parseRss(text, name, url) else emptyList()
            if (code in 200..299 && text.isNotBlank() && parsed.isEmpty()) {
                val preview = text.take(120).replace(Regex("\\s+"), " ").trim()
                DiagEventTracker.event(appCtx, "news", "$name fallback HTTP $code len=${text.length} items=0 preview=$preview")
            } else {
                DiagEventTracker.event(appCtx, "news", "$name fallback HTTP $code len=${text.length} items=${parsed.size}")
            }
            parsed
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            DiagEventTracker.error(appCtx, "news_fallback", t)
            emptyList()
        }
    }

    fun parseRss(xml: String, sourceName: String, feedUrl: String = ""): List<NewsItem> {
        val out = mutableListOf<NewsItem>()
        val trimmedXml = xml.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (trimmedXml.isEmpty()) return out
        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(trimmedXml))
            var event = parser.eventType
            var inItem = false
            var tag = ""
            var title = ""
            var link = ""
            var desc = ""
            var pubDate = ""

            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        tag = parser.name?.lowercase().orEmpty()
                        if (tag == "item" || tag == "entry") {
                            inItem = true
                            title = ""
                            link = ""
                            desc = ""
                            pubDate = ""
                        } else if (inItem && tag == "link" && link.isEmpty()) {
                            val href = parser.getAttributeValue(null, "href")
                            if (!href.isNullOrBlank()) link = href.trim()
                        }
                    }
                    XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                        if (inItem) {
                            val t = parser.text ?: ""
                            when (tag) {
                                "title" -> title += t
                                "link" -> if (link.isEmpty()) link += t
                                "description", "summary", "content" -> desc += t
                                "pubdate", "updated", "published" -> pubDate += t
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val endTag = parser.name?.lowercase().orEmpty()
                        if (endTag == "item" || endTag == "entry") {
                            val cleanUrl = normalizeFeedItemUrl(link, feedUrl)
                            val cleanDesc = DocumentReader.stripHtml(desc).trim()
                            val rawCleanTitle = DocumentReader.stripHtml(title).trim()
                            val cleanTitle = rawCleanTitle.ifEmpty { cleanDesc.take(240) }
                            val finalSummary = if (rawCleanTitle.isEmpty()) "" else cleanDesc.take(320)
                            if (cleanTitle.isNotEmpty() && cleanUrl.isNotEmpty()) {
                                if (out.size >= MAX_PARSE_ITEMS_PER_FEED) break
                                out.add(
                                    NewsItem(
                                        title = cleanTitle,
                                        link = cleanUrl,
                                        summary = finalSummary,
                                        pubDate = pubDate.trim(),
                                        source = sourceName
                                    )
                                )
                            }
                            inItem = false
                        }
                        tag = ""
                    }
                }
                event = parser.next()
            }
        } catch (t: Throwable) {
            DiagEventTracker.error(appCtx, "rss", t)
        }
        if (out.isEmpty() && (trimmedXml.contains("<item", ignoreCase = true) || trimmedXml.contains("<entry", ignoreCase = true))) {
            return parseRssRegexFallback(trimmedXml, sourceName, feedUrl)
        }
        return out
    }

    private fun normalizeFeedItemUrl(rawLink: String, feedUrl: String): String {
        val raw = rawLink.replace("<![CDATA[", "").replace("]]>", "").trim()
        if (raw.isEmpty()) return ""
        return when {
            raw.startsWith("https://", ignoreCase = true) -> raw
            raw.startsWith("http://", ignoreCase = true) -> "https://" + raw.substring(7)
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") && feedUrl.startsWith("https://", ignoreCase = true) -> {
                val origin = Regex("""^https://[^/]+""", RegexOption.IGNORE_CASE).find(feedUrl)?.value.orEmpty()
                if (origin.isNotEmpty()) "$origin$raw" else ""
            }
            else -> ""
        }
    }

    private fun parseRssRegexFallback(xml: String, sourceName: String, feedUrl: String): List<NewsItem> {
        val out = mutableListOf<NewsItem>()
        val itemRe = Regex("""(?is)<(?:item|entry)\b[^>]*>(.*?)</(?:item|entry)>""")
        val titleRe = Regex("""(?is)<title[^>]*>(.*?)</title>""")
        val linkTextRe = Regex("""(?is)<link[^>]*>(.*?)</link>""")
        val linkHrefRe = Regex("""(?is)<link[^>]*\bhref=["']([^"']+)["']""")
        val descRe = Regex("""(?is)<(?:description|summary|content)(?:\s[^>]*)?>(.*?)</(?:description|summary|content)>""")
        val dateRe = Regex("""(?is)<(?:pubDate|updated|published)[^>]*>(.*?)</(?:pubDate|updated|published)>""")
        for (m in itemRe.findAll(xml)) {
            val block = m.groupValues[1]
            val rawTitle = titleRe.find(block)?.groupValues?.get(1).orEmpty()
                .replace("<![CDATA[", "").replace("]]>", "")
            val rawLink = linkHrefRe.find(block)?.groupValues?.get(1)
                ?: linkTextRe.find(block)?.groupValues?.get(1).orEmpty()
            val rawDesc = descRe.find(block)?.groupValues?.get(1).orEmpty()
                .replace("<![CDATA[", "").replace("]]>", "")
            val rawDate = dateRe.find(block)?.groupValues?.get(1).orEmpty()
                .replace("<![CDATA[", "").replace("]]>", "").trim()
            val cleanUrl = normalizeFeedItemUrl(rawLink, feedUrl)
            val cleanDesc = DocumentReader.stripHtml(rawDesc).trim()
            val rawCleanTitle = DocumentReader.stripHtml(rawTitle).trim()
            val cleanTitle = rawCleanTitle.ifEmpty { cleanDesc.take(240) }
            val finalSummary = if (rawCleanTitle.isEmpty()) "" else cleanDesc.take(320)
            if (cleanTitle.isNotEmpty() && cleanUrl.isNotEmpty()) {
                out.add(
                    NewsItem(
                        title = cleanTitle,
                        link = cleanUrl,
                        summary = finalSummary,
                        pubDate = rawDate,
                        source = sourceName
                    )
                )
                if (out.size >= MAX_PARSE_ITEMS_PER_FEED) break
            }
        }
        return out
    }

    private fun loadCachedOrAsset(): List<NewsPaper> {
        val cached = store.getString(KEY_PAPERS_JSON, "")
        if (cached.isNotBlank()) {
            val parsed = parsePapersJson(cached)
            if (parsed.isNotEmpty()) return parsed
        }
        return try {
            val assetText = appCtx.assets.open("papers.json").bufferedReader(Charsets.UTF_8).readText()
            parsePapersJson(assetText)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun parsePapersJson(raw: String): List<NewsPaper> = try {
        val trimmed = raw.trim()
        val arr = if (trimmed.startsWith("{")) {
            org.json.JSONObject(trimmed).optJSONArray("papers") ?: JSONArray()
        } else {
            JSONArray(trimmed)
        }
        val out = mutableListOf<NewsPaper>()
        for (i in 0 until arr.length()) {
            val pair = arr.optJSONArray(i) ?: continue
            val name = pair.optString(0, "").trim()
            val obj = pair.optJSONObject(1) ?: continue
            if (name.isEmpty()) continue
            val feeds = mutableMapOf<Int, List<String>>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val catIdx = k.toIntOrNull() ?: continue
                val rawVal = obj.opt(k)
                val urls = when (rawVal) {
                    is JSONArray -> buildList {
                        for (j in 0 until rawVal.length()) {
                            val u = rawVal.optString(j, "").trim()
                            if (u.startsWith("https://", ignoreCase = true)) add(u)
                        }
                    }.distinct()
                    is String -> {
                        val u = rawVal.trim()
                        if (u.startsWith("https://", ignoreCase = true)) listOf(u) else emptyList()
                    }
                    else -> emptyList()
                }
                if (urls.isNotEmpty()) feeds[catIdx] = urls
            }
            if (feeds.isNotEmpty()) out.add(NewsPaper(name, feeds))
        }
        out
    } catch (_: Throwable) {
        emptyList()
    }

    /** Đọc luồng RSS an toàn: tự giải nén GZIP (theo header hoặc 2 byte 0x1F 0x8B) và giới hạn dung lượng để tránh đứt luồng feed >1 MB. */
    private fun readStreamSmartUtf8(input: InputStream, contentEncoding: String, maxBytes: Int): String {
        val buffered = BufferedInputStream(input)
        buffered.mark(2)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        val isGzip = contentEncoding.contains("gzip", ignoreCase = true) || (b1 == 0x1F && b2 == 0x8B)
        val stream = if (isGzip) GZIPInputStream(buffered) else buffered
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /** Phân tích đa định dạng pubDate của 22 báo Việt Nam về epoch millis (UTC) để sắp xếp mới nhất lên đầu. */
    internal fun parsePubDateEpochMs(raw: String): Long {
        var s = raw.replace("<![CDATA[", "").replace("]]>", "").trim()
            .replace('\u202F', ' ')
            .replace('\u00A0', ' ')
        if (s.isEmpty()) return 0L
        s = s.replace(Regex("\\bGMT([+-])(\\d{1,2})\\b", RegexOption.IGNORE_CASE)) { m ->
            val h = m.groupValues[2].padStart(2, '0')
            "${m.groupValues[1]}${h}00"
        }
        s = s.replace(Regex("\\s([+-]\\d{2})$")) { m -> " ${m.groupValues[1]}00" }
        s = s.replace(Regex("\\s([+-]\\d{2}):(\\d{2})$")) { m -> " ${m.groupValues[1]}${m.groupValues[2]}" }
        s = s.replace(Regex("([+-]\\d{2}):(\\d{2})$")) { m -> "${m.groupValues[1]}${m.groupValues[2]}" }
        s = s.replace(Regex("Z$", RegexOption.IGNORE_CASE), "+0000")
        s = s.replace(Regex("\\s+(?:UTC|GMT)$", RegexOption.IGNORE_CASE), " +0000")

        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, d MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yy HH:mm:ss Z",
            "EEE, d MMM yy HH:mm:ss Z",
            "EEEE, dd MMMM yyyy HH:mm:ss Z",
            "EEEE, d MMMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss z",
            "dd MMM yyyy HH:mm:ss Z",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pat in patterns) {
            try {
                val sdf = SimpleDateFormat(pat, Locale.US).apply {
                    isLenient = true
                    timeZone = TimeZone.getTimeZone("GMT+07:00")
                }
                val dt = sdf.parse(s)
                if (dt != null) return dt.time
            } catch (_: Throwable) {}
        }
        for (pat in listOf("M/d/yyyy h:mm:ss a", "M/d/yyyy H:mm:ss", "dd/MM/yyyy HH:mm:ss")) {
            try {
                val sdf = SimpleDateFormat(pat, Locale.US).apply {
                    isLenient = true
                    timeZone = TimeZone.getTimeZone("GMT+07:00")
                }
                val dt = sdf.parse(s)
                if (dt != null) return dt.time
            } catch (_: Throwable) {}
        }
        return 0L
    }

    companion object {
        private const val KEY_PAPERS_JSON = "cached_papers_json"
        private const val MAX_PARSE_ITEMS_PER_FEED = 300
        private const val MAX_MERGED_ITEMS = 150
        val CATEGORY_NAMES = listOf(
            "Trang chủ", "Thời sự", "Thế giới", "Kinh tế", "Pháp luật",
            "Giáo dục", "Sức khỏe", "Tình yêu, Hôn nhân & Gia đình",
            "Thể thao", "Đời sống", "Công nghệ", "Xe",
            "Kinh tế - Tài chính", "Chứng khoán", "Bất động sản",
            "Tài chính cá nhân"
        )
    }
}
