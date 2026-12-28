package com.docdoc.app

import org.json.JSONObject
import java.net.URLEncoder
import java.text.Collator
import java.util.Locale

data class WikiSearchItem(
    val title: String,
    val words: Int,
    val snippet: String
)

/**
 * Thư viện mở Wikisource tiếng Việt qua API MediaWiki chính thức (chuyển từ www/wikisource.js).
 * Tự động gửi User-Agent định danh TamTinhAndroid từ CronetHttpClient.
 */
class WikisourceClient(private val http: CronetHttpClient) {
    private val API = "https://vi.wikisource.org/w/api.php"
    private val MAX_CHAPTER_PAGES = 4
    private val viCollator = Collator.getInstance(Locale.forLanguageTag("vi-VN"))

    private fun buildUrl(params: Map<String, String>): String {
        val all = linkedMapOf("format" to "json", "formatversion" to "2")
        all.putAll(params)
        return API + "?" + all.entries.joinToString("&") { (k, v) ->
            "$k=${URLEncoder.encode(v, "UTF-8")}"
        }
    }

    private suspend fun getJson(params: Map<String, String>): JSONObject {
        val res = http.fetch(buildUrl(params))
        DiagLogger.event("books", "Wikisource HTTP ${res.status} (${res.protocol}) len=${res.data.length}")
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        val obj = JSONObject(res.data)
        obj.optJSONObject("error")?.let { err ->
            throw IllegalStateException(err.optString("info", "Wikisource báo lỗi"))
        }
        return obj
    }

    suspend fun search(query: String): List<WikiSearchItem> {
        val d = getJson(
            mapOf(
                "action" to "query",
                "list" to "search",
                "srsearch" to query,
                "srnamespace" to "0",
                "srlimit" to "20"
            )
        )
        val arr = d.optJSONObject("query")?.optJSONArray("search") ?: return emptyList()
        val out = mutableListOf<WikiSearchItem>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val title = item.optString("title", "").trim()
            if (title.isEmpty()) continue
            out.add(
                WikiSearchItem(
                    title = title,
                    words = item.optInt("wordcount", 0),
                    snippet = DocumentReader.stripHtml(item.optString("snippet", ""))
                )
            )
        }
        return out
    }

    suspend fun browse(category: String): List<WikiSearchItem> =
        search(category.ifBlank { "truyện ngắn" })

    suspend fun chapters(title: String): List<String> {
        val subs = LinkedHashSet<String>()
        var apContinue = ""
        for (i in 0 until MAX_CHAPTER_PAGES) {
            val params = mutableMapOf(
                "action" to "query",
                "list" to "allpages",
                "apprefix" to "$title/",
                "apnamespace" to "0",
                "aplimit" to "500"
            )
            if (apContinue.isNotEmpty()) params["apcontinue"] = apContinue
            val d = getJson(params)
            val arr = d.optJSONObject("query")?.optJSONArray("allpages")
            if (arr != null) {
                for (j in 0 until arr.length()) {
                    val t = arr.optJSONObject(j)?.optString("title", "")?.trim().orEmpty()
                    if (t.isNotEmpty()) subs.add(t)
                }
            }
            apContinue = d.optJSONObject("continue")?.optString("apcontinue", "").orEmpty()
            if (apContinue.isEmpty()) break
        }
        return if (subs.isNotEmpty()) subs.sortedWith(viCollator) else listOf(title)
    }

    suspend fun chapterText(page: String): String {
        val d = getJson(
            mapOf(
                "action" to "parse",
                "page" to page,
                "prop" to "text",
                "redirects" to "1",
                "disableeditsection" to "1",
                "disabletoc" to "1"
            )
        )
        val html = d.optJSONObject("parse")?.optString("text", "").orEmpty()
        return DocumentReader.stripHtml(html)
    }
}
