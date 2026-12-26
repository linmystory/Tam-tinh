package com.docdoc.app

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.security.MessageDigest

/**
 * Kho lưu trữ offline thuần Android (thay thế www/store.js dùng IndexedDB).
 * - Nội dung sách/truyện dài lưu thành tệp UTF-8 trong filesDir/books/ (an toàn, không giới hạn SharedPreferences).
 * - Cài đặt nhỏ, vị trí đọc, tùy chọn TTS lưu trong SharedPreferences.
 */
class AppStore(context: Context) {
    private val appCtx = context.applicationContext
    private val booksDir = File(appCtx.filesDir, "books").apply { mkdirs() }
    private val indexFile = File(booksDir, "_index.txt")
    private val prefs: SharedPreferences =
        appCtx.getSharedPreferences("tam_tinh_prefs", Context.MODE_PRIVATE)
    private val lock = Any()

    private fun fileFor(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(booksDir, "$digest.txt")
    }

    private fun readIndex(): LinkedHashSet<String> {
        val set = LinkedHashSet<String>()
        if (!indexFile.exists()) return set
        try {
            indexFile.readLines(Charsets.UTF_8)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { set.add(it) }
        } catch (_: Throwable) {}
        return set
    }

    private fun writeIndex(keys: Set<String>) {
        try {
            booksDir.mkdirs()
            indexFile.writeText(keys.joinToString("\n"), Charsets.UTF_8)
        } catch (_: Throwable) {}
    }

    fun putBook(key: String, content: String) {
        synchronized(lock) {
            booksDir.mkdirs()
            fileFor(key).writeText(content, Charsets.UTF_8)
            val idx = readIndex()
            if (idx.add(key)) writeIndex(idx)
        }
    }

    fun getBook(key: String): String? = synchronized(lock) {
        val f = fileFor(key)
        if (!f.exists()) null else try { f.readText(Charsets.UTF_8) } catch (_: Throwable) { null }
    }

    fun deleteBook(key: String) {
        synchronized(lock) {
            try { fileFor(key).delete() } catch (_: Throwable) {}
            val idx = readIndex()
            if (idx.remove(key)) writeIndex(idx)
        }
    }

    fun listBookKeys(): List<String> = synchronized(lock) {
        readIndex().toList()
    }

    fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    fun getString(key: String, default: String = ""): String =
        prefs.getString(key, default) ?: default

    fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    fun getInt(key: String, default: Int = 0): Int = prefs.getInt(key, default)

    fun putFloat(key: String, value: Float) {
        prefs.edit().putFloat(key, value).apply()
    }

    fun getFloat(key: String, default: Float = 1.0f): Float = prefs.getFloat(key, default)

    fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
}
