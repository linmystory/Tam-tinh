package com.docdoc.app

import org.json.JSONArray
import org.json.JSONObject

data class ListenedBookEntry(
    val key: String,
    val title: String,
    val sourceId: String,
    val sourceLabel: String,
    val lastChapterTitle: String,
    val lastChapterIndex: Int,
    val totalChapters: Int,
    val heardChapters: Set<Int>,
    val updatedAt: Long,
    val bookUrl: String = ""
)

/**
 * Lưu lịch sử sách và truyện đã nghe (tối đa 50 mục gần nhất).
 * Không lưu Báo, Văn bản hoặc Trang web.
 */
class ListenedBooksStore(private val store: AppStore) {
    private val prefKey = "listened_books_v1"

    fun list(): List<ListenedBookEntry> {
        val raw = store.getString(prefKey, "[]")
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<ListenedBookEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val heardArr = o.optJSONArray("heard")
                val heard = LinkedHashSet<Int>()
                if (heardArr != null) {
                    for (j in 0 until heardArr.length()) {
                        heard.add(heardArr.optInt(j))
                    }
                }
                out.add(
                    ListenedBookEntry(
                        key = o.optString("key"),
                        title = o.optString("title"),
                        sourceId = o.optString("sourceId"),
                        sourceLabel = o.optString("sourceLabel"),
                        lastChapterTitle = o.optString("lastChapterTitle"),
                        lastChapterIndex = o.optInt("lastChapterIndex", 0),
                        totalChapters = o.optInt("totalChapters", 1),
                        heardChapters = heard,
                        updatedAt = o.optLong("updatedAt", 0L),
                        bookUrl = o.optString("bookUrl", "")
                    )
                )
            }
            out.sortedByDescending { it.updatedAt }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun findByBook(sourceId: String, title: String): ListenedBookEntry? {
        val cleanTitle = title.trim().lowercase()
        if (cleanTitle.isEmpty()) return null
        val key = "${sourceId}::$cleanTitle"
        return list().firstOrNull { it.key == key }
    }

    fun record(
        sourceId: String,
        sourceLabel: String,
        title: String,
        chapterTitle: String,
        chapterIndex: Int,
        totalChapters: Int,
        bookUrl: String = ""
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        val key = "${sourceId}::${cleanTitle.lowercase()}"
        val existing = list().toMutableList()
        val old = existing.firstOrNull { it.key == key }
        val heard = LinkedHashSet<Int>()
        if (old != null) heard.addAll(old.heardChapters)
        heard.add(chapterIndex.coerceAtLeast(0))

        existing.removeAll { it.key == key }
        existing.add(
            0,
            ListenedBookEntry(
                key = key,
                title = cleanTitle,
                sourceId = sourceId,
                sourceLabel = sourceLabel,
                lastChapterTitle = chapterTitle.trim(),
                lastChapterIndex = chapterIndex.coerceAtLeast(0),
                totalChapters = totalChapters.coerceAtLeast(1),
                heardChapters = heard,
                updatedAt = System.currentTimeMillis(),
                bookUrl = bookUrl.ifBlank { old?.bookUrl.orEmpty() }
            )
        )
        save(existing.take(50))
    }

    fun remove(key: String) {
        save(list().filterNot { it.key == key })
    }

    fun clearAll() {
        store.putString(prefKey, "[]")
    }

    private fun save(items: List<ListenedBookEntry>) {
        val arr = JSONArray()
        items.forEach { it ->
            val heardArr = JSONArray()
            it.heardChapters.forEach { ch -> heardArr.put(ch) }
            arr.put(
                JSONObject()
                    .put("key", it.key)
                    .put("title", it.title)
                    .put("sourceId", it.sourceId)
                    .put("sourceLabel", it.sourceLabel)
                    .put("lastChapterTitle", it.lastChapterTitle)
                    .put("lastChapterIndex", it.lastChapterIndex)
                    .put("totalChapters", it.totalChapters)
                    .put("heard", heardArr)
                    .put("updatedAt", it.updatedAt)
                    .put("bookUrl", it.bookUrl)
            )
        }
        store.putString(prefKey, arr.toString())
    }
}
