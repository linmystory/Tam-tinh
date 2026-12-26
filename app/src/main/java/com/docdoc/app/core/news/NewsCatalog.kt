package com.docdoc.app

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

data class NewsPaper(
    val name: String,
    val feeds: Map<Int, String>
)

data class NewsItem(
    val title: String,
    val link: String,
    val summary: String,
    val pubDate: String,
    val source: String
)

/**
 * Danh mục 22 báo / 112 nguồn RSS HTTPS thuần Android (nạp từ assets/papers.json).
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
            http.fetch(remoteJsonUrl)
        } catch (_: Throwable) {
            return@withContext false
        }
        if (res.status != 200) return@withContext false
        val parsed = parsePapersJson(res.data)
        if (parsed.isEmpty()) return@withContext false
        store.putString(KEY_PAPERS_JSON, res.data)
        papers = parsed
        true
    }

    suspend fun fetchCategory(paperIndex: Int, categoryIndex: Int): List<NewsItem> = withContext(Dispatchers.IO) {
        val targets = papers.mapIndexedNotNull { idx, p ->
            if (paperIndex >= 0 && idx != paperIndex) null
            else p.feeds[categoryIndex]?.let { p.name to it }
        }
        val items = mutableListOf<NewsItem>()
        for ((name, url) in targets) {
            try {
                val res = http.fetch(url)
                if (res.status == 200) {
                    items.addAll(parseRss(res.data, name))
                }
            } catch (t: Throwable) {
                DiagEventTracker.error(appCtx, "news", t)
            }
        }
        items
    }

    fun parseRss(xml: String, sourceName: String): List<NewsItem> {
        val out = mutableListOf<NewsItem>()
        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xml))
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
                        tag = parser.name.lowercase()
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
                    XmlPullParser.TEXT -> {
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
                        val endTag = parser.name.lowercase()
                        if (endTag == "item" || endTag == "entry") {
                            val cleanUrl = link.trim()
                            val cleanTitle = DocumentReader.stripHtml(title).trim()
                            if (cleanTitle.isNotEmpty() && cleanUrl.startsWith("https://", ignoreCase = true)) {
                                out.add(
                                    NewsItem(
                                        title = cleanTitle,
                                        link = cleanUrl,
                                        summary = DocumentReader.stripHtml(desc).take(320),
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
            val feeds = mutableMapOf<Int, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val catIdx = k.toIntOrNull() ?: continue
                val url = obj.optString(k, "").trim()
                if (url.startsWith("https://", ignoreCase = true)) feeds[catIdx] = url
            }
            if (feeds.isNotEmpty()) out.add(NewsPaper(name, feeds))
        }
        out
    } catch (_: Throwable) {
        emptyList()
    }

    companion object {
        private const val KEY_PAPERS_JSON = "cached_papers_json"
        val CATEGORY_NAMES = listOf(
            "Trang chủ", "Mới nhất", "Thời sự", "Thế giới", "Kinh tế", "Pháp luật",
            "Giáo dục", "Sức khỏe", "Đời sống - Gia đình", "Thể thao", "Giải trí",
            "Khoa học - Công nghệ", "Xe", "Tâm sự", "Kinh tế - Tài chính",
            "Chứng khoán", "Bất động sản", "Xã hội", "Tài chính cá nhân",
            "Văn hóa - Nghệ thuật", "Du lịch", "Chuyện lạ thế giới"
        )
    }
}
