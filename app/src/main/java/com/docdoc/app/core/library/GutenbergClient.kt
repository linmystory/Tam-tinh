package com.docdoc.app

import org.json.JSONObject
import java.net.URLEncoder

data class GutenbergBook(
    val id: Int,
    val title: String,
    val authors: String,
    val lang: String,
    val downloads: Int,
    val epubUrl: String
)

/**
 * Project Gutenberg qua Gutendex JSON API + dự phòng OPDS XML (chuyển từ www/gutenberg.js).
 */
class GutenbergClient(private val http: CronetHttpClient) {
    private val GUTENDEX_API = "https://gutendex.com/books/"
    private val OPDS_URL = "https://www.gutenberg.org/ebooks/search.opds/?query="
    private val START_MARKER = Regex("""\*\*\* ?START OF (THE|THIS) PROJECT GUTENBERG EBOOK[^\n]*""", RegexOption.IGNORE_CASE)
    private val END_MARKER = Regex("""\*\*\* ?END OF (THE|THIS) PROJECT GUTENBERG EBOOK""", RegexOption.IGNORE_CASE)
    private val EBOOK_ID_REGEX = Regex("""/ebooks/(\d+)""")
    private val ENTRY_REGEX = Regex("(?is)<entry[\\s>].*?</entry>")

    suspend fun search(query: String, lang: String = ""): Pair<List<GutenbergBook>, Boolean> {
        return try {
            searchGutendex(query, lang) to false
        } catch (_: Throwable) {
            searchOpds(query, lang) to true
        }
    }

    private suspend fun searchGutendex(query: String, lang: String): List<GutenbergBook> {
        val url = buildString {
            append(GUTENDEX_API)
            append("?search=").append(URLEncoder.encode(query, "UTF-8"))
            if (lang.isNotBlank()) append("&languages=").append(URLEncoder.encode(lang, "UTF-8"))
        }
        val res = http.fetch(url)
        DiagLogger.event("books", "Gutenberg HTTP ${res.status} (${res.protocol}) len=${res.data.length}")
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        val arr = JSONObject(res.data).optJSONArray("results") ?: return emptyList()
        val out = mutableListOf<GutenbergBook>()
        for (i in 0 until arr.length()) {
            val b = arr.optJSONObject(i) ?: continue
            val epub = b.optJSONObject("formats")?.optString("application/epub+zip", "").orEmpty()
            if (!epub.startsWith("https://", ignoreCase = true)) continue
            val authorsArr = b.optJSONArray("authors")
            val authors = buildList {
                if (authorsArr != null) {
                    for (j in 0 until authorsArr.length()) {
                        val n = authorsArr.optJSONObject(j)?.optString("name", "").orEmpty()
                        if (n.isNotBlank()) add(n)
                    }
                }
            }.joinToString("; ")
            val langsArr = b.optJSONArray("languages")
            val bLang = langsArr?.optString(0, "en").orEmpty().ifBlank { "en" }
            out.add(
                GutenbergBook(
                    id = b.optInt("id", 0),
                    title = b.optString("title", "").trim(),
                    authors = authors,
                    lang = bLang,
                    downloads = b.optInt("download_count", 0),
                    epubUrl = epub
                )
            )
        }
        return out
    }

    private suspend fun searchOpds(query: String, lang: String): List<GutenbergBook> {
        val url = OPDS_URL + URLEncoder.encode(query, "UTF-8")
        val res = http.fetch(url)
        DiagLogger.event("books", "Gutenberg HTTP ${res.status} (${res.protocol}) len=${res.data.length}")
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        val out = mutableListOf<GutenbergBook>()
        val seen = HashSet<String>()
        for (m in ENTRY_REGEX.findAll(res.data)) {
            val e = m.value
            val idStr = EBOOK_ID_REGEX.find(e)?.groupValues?.get(1) ?: continue
            if (!seen.add(idStr)) continue
            val titleRaw = Regex("(?is)<title[^>]*>(.*?)</title>").find(e)?.groupValues?.get(1).orEmpty()
            val title = DocumentReader.stripHtml(titleRaw).trim()
            if (title.isEmpty()) continue
            val authorRaw = Regex("(?is)<content[^>]*>(.*?)</content>|<name[^>]*>(.*?)</name>")
                .find(e)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }.orEmpty()
            out.add(
                GutenbergBook(
                    id = idStr.toInt(),
                    title = title,
                    authors = DocumentReader.stripHtml(authorRaw).trim(),
                    lang = lang,
                    downloads = 0,
                    epubUrl = "https://www.gutenberg.org/ebooks/$idStr.epub3.images"
                )
            )
        }
        return out
    }

    /** Bỏ phần giấy phép đầu/cuối của Project Gutenberg. */
    fun cleanLicense(parts: List<DocPart>): List<DocPart> {
        val out = mutableListOf<DocPart>()
        var started = false
        for (p in parts) {
            var t = p.text
            if (!started) {
                val m = START_MARKER.find(t)
                if (m != null) {
                    started = true
                    t = t.substring(m.range.last + 1).trim()
                }
            }
            val endMatch = END_MARKER.find(t)
            if (endMatch != null) {
                t = t.substring(0, endMatch.range.first).trim()
                if (t.isNotEmpty()) out.add(p.copy(text = t))
                break
            }
            if (t.isNotEmpty()) out.add(p.copy(text = t))
        }
        return out.ifEmpty { parts }
    }
}
