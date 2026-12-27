package com.docdoc.app

import org.json.JSONObject
import java.net.URLEncoder

data class ForeignBookResult(
    val source: String,
    val id: String,
    val title: String,
    val subtitle: String,
    val url: String,
    val isEpub: Boolean
)

/**
 * 5 nguồn sách/truyện nước ngoài thuần Android (chuyển từ www/library.js):
 * - ol  : Open Library (JSON API -> ePub qua Internet Archive)
 * - ia  : Internet Archive (JSON API -> ePub)
 * - fb  : Feedbooks Public Domain (OPDS Atom XML -> ePub)
 * - ao3 : Archive of Our Own (HTML -> tải ePub)
 * - rr  : Royal Road (HTML tìm kiếm -> mục lục -> đọc chương)
 * - std : Standard Ebooks (OPDS Atom XML -> ePub)
 */
class ForeignBooksClient(private val http: CronetHttpClient) {
    private val ENTRY_REGEX = Regex("(?is)<entry[\\s>].*?</entry>")
    private val TITLE_TAG = Regex("(?is)<title[^>]*>(.*?)</title>")
    private val AUTHOR_TAG = Regex("(?is)<name[^>]*>(.*?)</name>")
    private val EPUB_HREF = Regex("(?i)href=\"([^\"]*epub[^\"]*)\"")

    suspend fun search(sourceId: String, query: String): List<ForeignBookResult> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return when (sourceId) {
            "std" -> searchStandardEbooks(q)
            "ol" -> searchOpenLibrary(q)
            "ia" -> searchInternetArchive(q)
            "fb" -> searchFeedbooks(q)
            "ao3" -> searchAo3(q)
            "rr" -> searchRoyalRoad(q)
            else -> emptyList()
        }
    }

    private suspend fun searchStandardEbooks(q: String): List<ForeignBookResult> {
        val url = "https://standardebooks.org/opds/all?query=${URLEncoder.encode(q, "UTF-8")}"
        val res = http.fetch(url)
        DiagLogger.event("books", "StandardEbooks HTTP ${res.status} (${res.protocol}) len=${res.data.length}")
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        return buildList {
            for (m in ENTRY_REGEX.findAll(res.data)) {
                val block = m.groupValues[1]
                val title = DocumentReader.stripHtml(TITLE_TAG.find(block)?.groupValues?.get(1).orEmpty()).trim()
                val author = DocumentReader.stripHtml(AUTHOR_TAG.find(block)?.groupValues?.get(1).orEmpty()).trim()
                val rawHref = EPUB_HREF.find(block)?.groupValues?.get(1)?.replace("&amp;", "&").orEmpty().trim()
                val epubUrl = when {
                    rawHref.startsWith("https://", ignoreCase = true) -> rawHref
                    rawHref.startsWith("/") -> "https://standardebooks.org$rawHref"
                    else -> ""
                }
                if (title.isNotEmpty() && epubUrl.isNotEmpty()) {
                    add(
                        ForeignBookResult(
                            source = "std",
                            id = epubUrl,
                            title = title,
                            subtitle = author,
                            url = epubUrl,
                            isEpub = true
                        )
                    )
                }
            }
        }
    }

    private suspend fun searchOpenLibrary(q: String): List<ForeignBookResult> {
        val url = "https://openlibrary.org/search.json?q=${URLEncoder.encode(q, "UTF-8")}&has_fulltext=true&limit=20"
        val res = http.fetch(url)
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        val docs = JSONObject(res.data).optJSONArray("docs") ?: return emptyList()
        return buildList {
            for (i in 0 until docs.length()) {
                val d = docs.optJSONObject(i) ?: continue
                val iaArr = d.optJSONArray("ia") ?: continue
                val iaId = iaArr.optString(0, "").trim()
                if (iaId.isEmpty()) continue
                val title = d.optString("title", "").trim()
                if (title.isEmpty()) continue
                val author = d.optJSONArray("author_name")?.optString(0, "").orEmpty()
                add(
                    ForeignBookResult(
                        source = "ol",
                        id = iaId,
                        title = title,
                        subtitle = author,
                        url = "https://archive.org/download/$iaId/$iaId.epub",
                        isEpub = true
                    )
                )
            }
        }
    }

    private suspend fun searchInternetArchive(q: String): List<ForeignBookResult> {
        val aq = "($q) AND mediatype:texts AND format:EPUB"
        val url = "https://archive.org/advancedsearch.php?q=${URLEncoder.encode(aq, "UTF-8")}&fl[]=identifier,title,creator&rows=20&output=json"
        val res = http.fetch(url)
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        val docs = JSONObject(res.data).optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()
        return buildList {
            for (i in 0 until docs.length()) {
                val d = docs.optJSONObject(i) ?: continue
                val id = d.optString("identifier", "").trim()
                val title = d.optString("title", "").trim()
                if (id.isEmpty() || title.isEmpty()) continue
                val creator = d.optString("creator", "")
                add(
                    ForeignBookResult(
                        source = "ia",
                        id = id,
                        title = title,
                        subtitle = creator,
                        url = "https://archive.org/download/$id/$id.epub",
                        isEpub = true
                    )
                )
            }
        }
    }

    private suspend fun searchFeedbooks(q: String): List<ForeignBookResult> {
        val url = "https://catalog.feedbooks.com/publicdomain/browse/search.atom?query=${URLEncoder.encode(q, "UTF-8")}"
        val res = http.fetch(url)
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        return buildList {
            for (m in ENTRY_REGEX.findAll(res.data)) {
                val e = m.value
                val title = DocumentReader.stripHtml(TITLE_TAG.find(e)?.groupValues?.get(1).orEmpty()).trim()
                val author = DocumentReader.stripHtml(AUTHOR_TAG.find(e)?.groupValues?.get(1).orEmpty()).trim()
                val href = EPUB_HREF.find(e)?.groupValues?.get(1).orEmpty()
                if (title.isNotEmpty() && href.startsWith("https://", ignoreCase = true)) {
                    add(ForeignBookResult("fb", href, title, author, href, isEpub = true))
                }
            }
        }
    }

    private suspend fun searchAo3(q: String): List<ForeignBookResult> {
        val url = "https://archiveofourown.org/works/search?work_search[query]=${URLEncoder.encode(q, "UTF-8")}"
        val res = http.fetch(url)
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        val linkRe = Regex("""(?i)<a href="/works/(\d+)"[^>]*>([^<]+)</a>""")
        val seen = HashSet<String>()
        return buildList {
            for (m in linkRe.findAll(res.data)) {
                val id = m.groupValues[1]
                if (!seen.add(id)) continue
                val title = DocumentReader.stripHtml(m.groupValues[2]).trim()
                if (title.isNotEmpty()) {
                    add(
                        ForeignBookResult(
                            source = "ao3",
                            id = id,
                            title = title,
                            subtitle = "AO3 #$id",
                            url = "https://archiveofourown.org/downloads/$id/$id.epub",
                            isEpub = true
                        )
                    )
                }
                if (size >= 20) break
            }
        }
    }

    private suspend fun searchRoyalRoad(q: String): List<ForeignBookResult> {
        val url = "https://www.royalroad.com/fictions/search?title=${URLEncoder.encode(q, "UTF-8")}"
        val res = http.fetch(url)
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        val linkRe = Regex("""(?i)<a href="(/fiction/\d+/[^"]+)"[^>]*class="font-red-sunglo bold"[^>]*>([^<]+)</a>""")
        val seen = HashSet<String>()
        return buildList {
            for (m in linkRe.findAll(res.data)) {
                val rel = m.groupValues[1]
                if (!seen.add(rel)) continue
                val title = DocumentReader.stripHtml(m.groupValues[2]).trim()
                if (title.isNotEmpty()) {
                    add(
                        ForeignBookResult(
                            source = "rr",
                            id = rel,
                            title = title,
                            subtitle = "Royal Road",
                            url = "https://www.royalroad.com$rel",
                            isEpub = false
                        )
                    )
                }
                if (size >= 20) break
            }
        }
    }

    suspend fun fetchRoyalRoadChapters(fictionUrl: String): List<Pair<String, String>> {
        val res = http.fetch(fictionUrl)
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        val chapRe = Regex("""(?i)<a href="(/fiction/\d+/[^"]+/chapter/\d+/[^"]+)"[^>]*>\s*([^<]+?)\s*</a>""")
        val seen = HashSet<String>()
        return buildList {
            for (m in chapRe.findAll(res.data)) {
                val rel = m.groupValues[1]
                if (!seen.add(rel)) continue
                val title = DocumentReader.stripHtml(m.groupValues[2]).trim()
                if (title.isNotEmpty()) add(title to "https://www.royalroad.com$rel")
            }
        }
    }

    suspend fun fetchChapterText(chapterUrl: String): String {
        val res = http.fetch(chapterUrl)
        if (res.status != 200) throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        val body = Regex("(?is)<div[^>]*class=\"[^\"]*chapter-inner[^\"]*\"[^>]*>(.*?)</div>")
            .find(res.data)?.groupValues?.get(1) ?: res.data
        return DocumentReader.stripHtml(body)
    }
}
