package com.docdoc.app

import java.text.Normalizer

data class ExtractedArticle(
    val title: String,
    val text: String,
    val url: String,
    val protocol: String
)

/**
 * Bộ bóc tách nội dung bài báo/trang web thuần Android theo nguyên tắc Readability.
 * Ưu tiên vùng nội dung chính của các báo Việt, chấm điểm mật độ chữ/liên kết và lọc sạch
 * quảng cáo, tin liên quan, chia sẻ, bình luận, menu, chân trang trước khi đọc TTS.
 */
class ArticleExtractor(private val http: CronetHttpClient) {
    private val NOISE_BLOCK_REGEX = Regex(
        "(?is)<(script|style|noscript|svg|nav|header|footer|aside|form|iframe|button|select|option|canvas)[^>]*>.*?</\\1>"
    )
    private val NOISE_COMMENT_REGEX = Regex("(?s)<!--.*?-->")
    private val NOISE_CLASS_DIV_REGEX = Regex(
        "(?is)<(div|section|ul|ol)[^>]+(?:class|id)=[\"'][^\"']*(?:banner|advert|ads-|ad-|adbox|sponsor|promo|related|tin-lien-quan|tinlienquan|box-tin|more-news|comment|binh-luan|share|social|toolbar|breadcrumb|tag-box|tags|author-info|copyright|popup|modal|newsletter|subscribe|cookie|menu|sidebar|footer|header|navigation|widget|tab-content|recommended|suggest|most-read|xem-nhieu)[^\"']*[\"'][^>]*>(?:(?!</?\\1\\b).)*?</\\1>"
    )
    private val VN_CONTENT_CONTAINER_PATTERNS = listOf(
        Regex("""(?is)<article[^>]*class=["'][^"']*(?:fck_detail|detail-content|singular-content|article-content|content-detail)[^"']*["'][^>]*>(.*?)</article>"""),
        Regex("""(?is)<div[^>]*class=["'][^"']*(?:fck_detail|singular-content|detail-content|detail__content|article__body|article-content|content-detail|maincontent|entry-content|post-content|cms-body|wysiwyg-detail|nd-content|body-content|text-conent)[^"']*["'][^>]*>(.*?)</div>"""),
        Regex("""(?is)<article[^>]*>(.*?)</article>"""),
        Regex("""(?is)<main[^>]*>(.*?)</main>""")
    )
    private val P_REGEX = Regex("(?is)<p[^>]*>(.*?)</p>")
    private val A_REGEX = Regex("(?is)<a[^>]*>.*?</a>")
    private val TITLE_REGEX = Regex("(?is)<h1[^>]*>(.*?)</h1>|<title[^>]*>(.*?)</title>")
    private val TAIL_NOISE_REGEX = Regex(
        """(?i)^(?:xem thêm|đọc thêm|tin liên quan|bài liên quan|tin cùng chuyên mục|nguồn:|theo |ảnh:|video:|từ khóa:|chia sẻ|theo dõi|đăng ký|bản quyền|mọi ý kiến|gửi bình luận|bình luận|>>|>>>).*"""
    )

    suspend fun fetchAndExtract(url: String, fallbackTitle: String = ""): ExtractedArticle {
        val res = http.fetch(url)
        if (res.status != 200) {
            DiagLogger.event("news", "Extract HTTP ${res.status} url=$url")
            throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        }
        val title = extractTitle(res.data).ifBlank { fallbackTitle.trim() }
        val text = extractBody(res.data, title)
        DiagLogger.event("news", "Extracted len=${text.length} (${res.protocol}) url=$url")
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

    private fun linkDensity(fragment: String): Double {
        val totalText = DocumentReader.stripHtml(fragment).trim()
        if (totalText.isEmpty()) return 1.0
        val linkChars = A_REGEX.findAll(fragment).sumOf { DocumentReader.stripHtml(it.value).trim().length }
        return linkChars.toDouble() / totalText.length.toDouble()
    }

    private fun extractCleanParagraphs(scope: String, title: String): List<String> {
        return P_REGEX.findAll(scope)
            .map { m -> m.groupValues[1] }
            .filter { raw -> linkDensity(raw) < 0.45 }
            .map { raw -> DocumentReader.stripHtml(raw).replace(Regex("\\s+"), " ").trim() }
            .filter { p -> p.length >= 28 }
            .filter { p -> !TAIL_NOISE_REGEX.matches(p) }
            .filter { p -> !p.contains("http://", ignoreCase = true) && !p.contains("https://", ignoreCase = true) }
            .filter { p -> title.isBlank() || !p.equals(title, ignoreCase = true) }
            .distinct()
            .toList()
    }

    fun extractBody(html: String, title: String = ""): String {
        var cleaned = NOISE_COMMENT_REGEX.replace(html, "")
        cleaned = NOISE_BLOCK_REGEX.replace(cleaned, "")
        // Loại bỏ dần các khối chứa quảng cáo / tin liên quan / mạng xã hội lồng nhau (tối đa 4 lượt)
        repeat(4) {
            val next = NOISE_CLASS_DIV_REGEX.replace(cleaned, "")
            if (next == cleaned) return@repeat
            cleaned = next
        }

        // Thử vùng div nội dung chuẩn báo Việt bằng bộ đếm thẻ <div> cân bằng (không bị cắt cụt khi có div con)
        val vnDivOpenRegex = Regex(
            """(?is)<div[^>]*class=["'][^"']*(?:fck_detail|singular-content|detail-content|detail__content|article__body|article-content|content-detail|maincontent|entry-content|post-content|cms-body|wysiwyg-detail|nd-content|body-content|text-conent)[^"']*["'][^>]*>"""
        )
        var bestParas: List<String> = emptyList()
        for (m in vnDivOpenRegex.findAll(cleaned)) {
            val cand = extractBalancedDivFrom(cleaned, m.range.last + 1)
            val paras = extractCleanParagraphs(cand, title)
            if (paras.sumOf { it.length } > bestParas.sumOf { it.length } && paras.isNotEmpty()) {
                bestParas = paras
            }
        }

        if (bestParas.sumOf { it.length } < 400) {
            for (pat in VN_CONTENT_CONTAINER_PATTERNS) {
                for (m in pat.findAll(cleaned)) {
                    val cand = m.groupValues[1]
                    val paras = extractCleanParagraphs(cand, title)
                    if (paras.sumOf { it.length } > bestParas.sumOf { it.length } && paras.isNotEmpty()) {
                        bestParas = paras
                    }
                }
                if (bestParas.sumOf { it.length } >= 400) break
            }
        }

        if (bestParas.isEmpty()) {
            bestParas = extractCleanParagraphs(cleaned, title)
        }

        return bestParas.joinToString("\n\n").trim()
    }

    private fun extractBalancedDivFrom(html: String, contentStart: Int): String {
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
        return html.substring(contentStart)
    }
}
