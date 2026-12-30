package com.docdoc.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class RecentLocalBook(
    val cacheKey: String,
    val title: String,
    val fileName: String,
    val ext: String,
    val partCount: Int,
    val totalChars: Int,
    val activePartIdx: Int,
    val encodingMode: TextEncodingMode,
    val lastOpenedAt: Long
)

/**
 * Bộ nhớ đệm & tủ sách gần đây cho Tab Tệp máy (Giai đoạn 2):
 * - Lưu kết quả tách chương ra tệp JSON để mở lại sách lớn (như PDF 606 trang) tức thì < 1s.
 * - Lưu chương đang nghe dở để mở lại là tiếp tục đúng vị trí.
 * - Giới hạn tối đa MAX_CACHED_BOOKS cuốn gần nhất để gọn bộ nhớ máy.
 */
class LocalBookCache(context: Context) {
    private val appCtx = context.applicationContext
    private val cacheDir = File(appCtx.filesDir, "local_books_cache").apply { mkdirs() }
    private val prefs = appCtx.getSharedPreferences("local_books_history", Context.MODE_PRIVATE)

    fun buildKey(uriString: String, fileSize: Long, lastModified: Long, encodingMode: TextEncodingMode): String {
        val raw = "$uriString|$fileSize|$lastModified|${encodingMode.name}"
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
    }

    fun loadParts(cacheKey: String): List<DocPart>? {
        val file = File(cacheDir, "$cacheKey.json")
        if (!file.exists()) return null
        return try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val out = ArrayList<DocPart>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("t", "")
                val text = obj.optString("x", "")
                if (text.isNotEmpty()) out.add(DocPart(title, text))
            }
            if (out.isNotEmpty()) out else null
        } catch (_: Throwable) {
            null
        }
    }

    fun saveBook(
        cacheKey: String,
        title: String,
        fileName: String,
        ext: String,
        encodingMode: TextEncodingMode,
        parts: List<DocPart>,
        activePartIdx: Int = 0
    ): RecentLocalBook {
        val file = File(cacheDir, "$cacheKey.json")
        var totalChars = 0
        for (p in parts) totalChars += p.text.length
        try {
            android.util.JsonWriter(java.io.BufferedWriter(java.io.OutputStreamWriter(file.outputStream(), Charsets.UTF_8))).use { jw ->
                jw.beginArray()
                for (p in parts) {
                    jw.beginObject()
                    jw.name("t").value(p.title)
                    jw.name("x").value(p.text)
                    jw.endObject()
                }
                jw.endArray()
            }
        } catch (oom: OutOfMemoryError) {
            DiagLogger.logCaught("LocalBookCache", oom, "saveBook OOM $fileName")
            try { file.delete() } catch (_: Throwable) {}
        } catch (t: Throwable) {
            DiagLogger.logCaught("LocalBookCache", t, "saveBook failed $fileName")
            try { file.delete() } catch (_: Throwable) {}
        }

        val entry = RecentLocalBook(
            cacheKey = cacheKey,
            title = title,
            fileName = fileName,
            ext = ext.uppercase(),
            partCount = parts.size,
            totalChars = totalChars,
            activePartIdx = activePartIdx.coerceIn(0, (parts.size - 1).coerceAtLeast(0)),
            encodingMode = encodingMode,
            lastOpenedAt = System.currentTimeMillis()
        )
        upsertRecent(entry)
        return entry
    }

    fun updateProgress(cacheKey: String, activePartIdx: Int) {
        if (cacheKey.isBlank()) return
        val list = getRecentBooks().toMutableList()
        val idx = list.indexOfFirst { it.cacheKey == cacheKey }
        if (idx < 0) return
        val old = list[idx]
        list[idx] = old.copy(
            activePartIdx = activePartIdx.coerceIn(0, (old.partCount - 1).coerceAtLeast(0)),
            lastOpenedAt = System.currentTimeMillis()
        )
        saveRecentList(list)
    }

    fun getRecentBooks(): List<RecentLocalBook> {
        val raw = prefs.getString(KEY_RECENT, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<RecentLocalBook>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optString("k", "")
                if (key.isBlank()) continue
                val modeName = obj.optString("enc", TextEncodingMode.AUTO.name)
                val mode = try { TextEncodingMode.valueOf(modeName) } catch (_: Throwable) { TextEncodingMode.AUTO }
                val cachedFile = File(cacheDir, "$key.json")
                if (!cachedFile.exists()) continue
                out.add(
                    RecentLocalBook(
                        cacheKey = key,
                        title = obj.optString("t", "Tài liệu"),
                        fileName = obj.optString("fn", ""),
                        ext = obj.optString("ext", ""),
                        partCount = obj.optInt("pc", 1),
                        totalChars = obj.optInt("tc", 0),
                        activePartIdx = obj.optInt("pi", 0),
                        encodingMode = mode,
                        lastOpenedAt = obj.optLong("ts", 0L)
                    )
                )
            }
            out.sortedByDescending { it.lastOpenedAt }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun removeBook(cacheKey: String) {
        try { File(cacheDir, "$cacheKey.json").delete() } catch (_: Throwable) {}
        val kept = getRecentBooks().filterNot { it.cacheKey == cacheKey }
        saveRecentList(kept)
    }

    private fun upsertRecent(entry: RecentLocalBook) {
        val list = getRecentBooks().filterNot { it.cacheKey == entry.cacheKey }.toMutableList()
        list.add(0, entry)
        val trimmed = list.take(MAX_CACHED_BOOKS)
        val dropped = list.drop(MAX_CACHED_BOOKS)
        for (d in dropped) {
            try { File(cacheDir, "${d.cacheKey}.json").delete() } catch (_: Throwable) {}
        }
        saveRecentList(trimmed)
    }

    private fun saveRecentList(list: List<RecentLocalBook>) {
        val arr = JSONArray()
        for (item in list.sortedByDescending { it.lastOpenedAt }) {
            arr.put(
                JSONObject()
                    .put("k", item.cacheKey)
                    .put("t", item.title)
                    .put("fn", item.fileName)
                    .put("ext", item.ext)
                    .put("pc", item.partCount)
                    .put("tc", item.totalChars)
                    .put("pi", item.activePartIdx)
                    .put("enc", item.encodingMode.name)
                    .put("ts", item.lastOpenedAt)
            )
        }
        prefs.edit().putString(KEY_RECENT, arr.toString()).apply()
    }

    companion object {
        private const val KEY_RECENT = "recent_books_v1"
        private const val MAX_CACHED_BOOKS = 12
    }
}
