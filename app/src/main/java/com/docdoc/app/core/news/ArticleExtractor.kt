package com.docdoc.app

import java.text.Normalizer

data class ExtractedArticle(
    val title: String,
    val text: String,
    val url: String,
    val protocol: String
)

/**
 * Bộ bóc tách nội dung bài báo/trang web thuần Android (thay thế phần gọi Readability qua WebView).
 * Dùng CronetHttpClient và lọc bỏ script/style/nav/header/footer/aside trước khi đọc TTS.
 */
class ArticleExtractor(private val http: CronetHttpClient) {
    private val NOISE_BLOCK_REGEX = Regex(
        "(?is)<(script|style|noscript|svg|nav|header|footer|aside|form|iframe)[^>]*>.*?</\\1>"
    )
    private val ARTICLE_REGEX = Regex("(?is)<article[^>]*>(.*?)</article>")
    private val MAIN_REGEX = Regex("(?is)<main[^>]*>(.*?)</main>")
    private val P_REGEX = Regex("(?is)<p[^>]*>(.*?)</p>")
    private val TITLE_REGEX = Regex("(?is)<h1[^>]*>(.*?)</h1>|<title[^>]*>(.*?)</title>")

    suspend fun fetchAndExtract(url: String, fallbackTitle: String = ""): ExtractedArticle {
        val res = http.fetch(url)
        if (res.status != 200) {
            throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        }
        val title = extractTitle(res.data).ifBlank { fallbackTitle.trim() }
        val text = extractBody(res.data, title)
        return ExtractedArticle(
            title = title,
            text = Normalizer.normalize(text, Normalizer.Form.NFC),
            url = res.url,
            protocol = res.protocol
        )
    }

    fun extractTitle(html: String): String {
        val m = TITLE_REGEX.find(html) ?: return ""
        val raw = m.groupValues[1].ifBlank { m.groupValues[2] }
        return DocumentReader.stripHtml(raw).lineSequence().firstOrNull()?.trim().orEmpty()
    }

    fun extractBody(html: String, title: String = ""): String {
        val cleaned = NOISE_BLOCK_REGEX.replace(html, "")
        val scoped = ARTICLE_REGEX.find(cleaned)?.groupValues?.get(1)
            ?: MAIN_REGEX.find(cleaned)?.groupValues?.get(1)
            ?: cleaned

        val paragraphs = P_REGEX.findAll(scoped)
            .map { DocumentReader.stripHtml(it.groupValues[1]).trim() }
            .filter { it.length >= 25 }
            .filter { title.isBlank() || !it.equals(title, ignoreCase = true) }
            .toList()

        val body = if (paragraphs.size >= 2) {
            paragraphs.joinToString("\n\n")
        } else {
            DocumentReader.stripHtml(scoped)
        }
        return body.trim()
    }
}
