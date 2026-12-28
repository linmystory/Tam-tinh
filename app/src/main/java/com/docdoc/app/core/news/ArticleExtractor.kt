package com.docdoc.app

import java.text.Normalizer

data class ExtractedArticle(
    val title: String,
    val text: String,
    val url: String,
    val protocol: String,
    val author: String = ""
)

/**
 * Bộ bóc tách nội dung bài báo/trang web thuần Android theo nguyên tắc Readability.
 * Đọc trọn vẹn: Tiêu đề + Sapo (đoạn dẫn) + tiêu đề phụ (h2/h3) + toàn bộ đoạn thân bài + Tác giả,
 * đồng thời lọc sạch quảng cáo, tin liên quan, chia sẻ, bình luận, menu, chân trang trước khi đọc TTS.
 */
class ArticleExtractor(private val http: CronetHttpClient) {
    private val NOISE_BLOCK_REGEX = Regex(
        """(?is)<(script|style|noscript|svg|nav|header|footer|aside|form|iframe|button|select|option|canvas)[^>]*>.*?</\1>"""
    )
    private val NOISE_COMMENT_REGEX = Regex("(?s)<!--.*?-->")
    private val NOISE_CLASS_DIV_REGEX = Regex(
        """(?is)<(div|section|ul|ol)[^>]+(?:class|id)=["'][^"']*(?:banner|advert|ads-|ad-|adbox|sponsor|promo|related|tin-lien-quan|tinlienquan|box-tin|more-news|comment|binh-luan|share|social|toolbar|breadcrumb|tag-box|tags|copyright|popup|modal|newsletter|subscribe|cookie|menu|sidebar|footer|header|navigation|widget|tab-content|recommended|suggest|most-read|xem-nhieu)[^"']*["'][^>]*>(?:(?!</?\1\b).)*?</\1>"""
    )
    private val VN_CONTENT_CONTAINER_PATTERNS = listOf(
        Regex("""(?is)<article[^>]*class=["'][^"']*(?:fck_detail|detail-content|singular-content|article-content|content-detail)[^"']*["'][^>]*>(.*?)</article>"""),
        Regex("""(?is)<div[^>]*class=["'][^"']*(?:fck_detail|singular-content|detail-content|detail__content|article__body|article-content|content-detail|maincontent|entry-content|post-content|cms-body|wysiwyg-detail|nd-content|body-content|text-conent)[^"']*["'][^>]*>(.*?)</div>"""),
        Regex("""(?is)<article[^>]*>(.*?)</article>"""),
        Regex("""(?is)<main[^>]*>(.*?)</main>""")
    )
    private val BLOCK_REGEX = Regex("""(?is)<(p|h2|h3)(?:\s[^>]*)?>(.*?)</\1>""")
    private val A_REGEX = Regex("(?is)<a[^>]*>.*?</a>")
    private val TITLE_REGEX = Regex("(?is)<h1[^>]*>(.*?)</h1>|<title[^>]*>(.*?)</title>")
    private val TAIL_NOISE_REGEX = Regex(
        """(?i)^(?:xem thêm|đọc thêm|tin liên quan|bài liên quan|tin cùng chuyên mục|ảnh:|video:|từ khóa:|chia sẻ|theo dõi|đăng ký|bản quyền|mọi ý kiến|gửi bình luận|bình luận|>>|>>>).*"""
    )

    private val JSON_LD_AUTHOR_OBJ_RE = Regex(
        "(?is)\"author\"\\s*:\\s*(?:\\[\\s*)?\\{\\s*[^{}]*?\"name\"\\s*:\\s*\"([^\"]{2,80})\""
    )
    private val JSON_LD_AUTHOR_STR_RE = Regex(
        "(?is)\"author\"\\s*:\\s*\"([^\"]{2,80})\""
    )
    private val META_AUTHOR_RE = Regex(
        """(?is)<meta[^>]+(?:name=["']author["']|property=["']article:author["'])[^>]+content=["']([^"']{2,80})["']"""
    )
    private val META_AUTHOR_REV_RE = Regex(
        """(?is)<meta[^>]+content=["']([^"']{2,80})["'][^>]+(?:name=["']author["']|property=["']article:author["'])"""
    )
    private val HTML_AUTHOR_BLOCK_RE = Regex(
        """(?is)<(?:p|div|span|a)[^>]+class=["'][^"']*(?:author_mail|author-name|detail-author|cms-author|byline|article-author|author-info)[^"']*["'][^>]*>(.*?)</(?:p|div|span|a)>"""
    )
    private val RIGHT_ALIGN_STRONG_RE = Regex(
        """(?is)<p[^>]+(?:style=["'][^"']*text-align\s*:\s*right[^"']*["']|align=["']right["'])[^>]*>\s*(?:<strong[^>]*>|<b[^>]*>)(.*?)(?:</strong>|</b>)\s*</p>"""
    )
    private val SAPO_BLOCK_RE = Regex(
        """(?is)<(?:p|h2|div)[^>]+class=["'][^"']*(?:detail-sapo|singular-sapo|article-sapo|cms-desc|article-lead|description|sapo|lead)[^"']*["'][^>]*>(.*?)</(?:p|h2|div)>"""
    )

    suspend fun fetchAndExtract(url: String, fallbackTitle: String = ""): ExtractedArticle {
        val res = http.fetch(url)
        if (res.status != 200) {
            DiagLogger.event("news", "Extract HTTP ${res.status} url=$url")
            throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        }
        val title = extractTitle(res.data).ifBlank { fallbackTitle.trim() }
        val author = extractAuthor(res.data)
        val text = extractBody(res.data, title, author)
        DiagLogger.event("news", "Extracted len=${text.length} author=${author.isNotBlank()} (${res.protocol}) url=$url")
        return ExtractedArticle(
            title = title,
            text = Normalizer.normalize(text, Normalizer.Form.NFC),
            url = res.url,
            protocol = res.protocol,
            author = Normalizer.normalize(author, Normalizer.Form.NFC)
        )
    }

    fun extractTitle(html: String): String {
        val m = TITLE_REGEX.find(html) ?: return ""
        val raw = m.groupValues[1].ifBlank { m.groupValues[2] }
        return DocumentReader.stripHtml(raw).lineSequence().firstOrNull()?.trim().orEmpty()
    }

    /** Bóc tách tên tác giả từ JSON-LD, thẻ meta, khối tác giả chuẩn báo Việt, hoặc dòng tác giả in đậm căn phải. */
    fun extractAuthor(html: String): String {
        fun cleanCandidate(raw: String): String {
            val txt = DocumentReader.stripHtml(raw)
                .replace(Regex("""\s+"""), " ")
                .replace(Regex("""^(?:tác giả|bài|thực hiện)\s*:\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
                .trim('-', '–', '—', '.', ',', ':')
            if (txt.length < 2 || txt.length > 75) return ""
            if (txt.contains("http://", ignoreCase = true) || txt.contains("https://", ignoreCase = true)) return ""
            if (txt.contains("@")) return ""
            return txt
        }

        // 1. JSON-LD (chính xác nhất trên VnExpress, Tuổi Trẻ, Thanh Niên, Dân Trí, VietNamNet...)
        JSON_LD_AUTHOR_OBJ_RE.find(html)?.groupValues?.get(1)?.let {
            val c = cleanCandidate(it)
            if (c.isNotEmpty()) return c
        }
        JSON_LD_AUTHOR_STR_RE.find(html)?.groupValues?.get(1)?.let {
            val c = cleanCandidate(it)
            if (c.isNotEmpty()) return c
        }
        // 2. Meta author
        (META_AUTHOR_RE.find(html)?.groupValues?.get(1) ?: META_AUTHOR_REV_RE.find(html)?.groupValues?.get(1))?.let {
            val c = cleanCandidate(it)
            if (c.isNotEmpty()) return c
        }
        // 3. Khối tác giả HTML
        for (m in HTML_AUTHOR_BLOCK_RE.findAll(html)) {
            val c = cleanCandidate(m.groupValues[1])
            if (c.isNotEmpty()) return c
        }
        // 4. Dòng chữ đậm căn phải cuối bài (phổ biến ở báo Việt như VnExpress/CafeF)
        RIGHT_ALIGN_STRONG_RE.findAll(html).lastOrNull()?.let { m ->
            val c = cleanCandidate(m.groupValues[1])
            if (c.isNotEmpty() && c.length <= 45) return c
        }
        return ""
    }

    /** Bóc đoạn dẫn (sapo) đầu bài nếu nằm ngoài thẻ nội dung chính. */
    private fun extractSapo(cleanedHtml: String, title: String): String {
        val m = SAPO_BLOCK_RE.find(cleanedHtml) ?: return ""
        val txt = DocumentReader.stripHtml(m.groupValues[1]).replace(Regex("""\s+"""), " ").trim()
        if (txt.length < 20 || txt.length > 500) return ""
        if (title.isNotBlank() && txt.equals(title, ignoreCase = true)) return ""
        if (TAIL_NOISE_REGEX.matches(txt)) return ""
        return txt
    }

    private fun linkDensity(fragment: String): Double {
        val totalText = DocumentReader.stripHtml(fragment).trim()
        if (totalText.isEmpty()) return 1.0
        val linkChars = A_REGEX.findAll(fragment).sumOf { DocumentReader.stripHtml(it.value).trim().length }
        return linkChars.toDouble() / totalText.length.toDouble()
    }

    private fun extractCleanBlocks(scope: String, title: String, minParaLen: Int): List<String> {
        return BLOCK_REGEX.findAll(scope)
            .map { m -> m.groupValues[1].lowercase() to m.groupValues[2] }
            .filter { (_, raw) -> linkDensity(raw) < 0.45 }
            .map { (tag, raw) -> tag to DocumentReader.stripHtml(raw).replace(Regex("""\s+"""), " ").trim() }
            .filter { (tag, p) ->
                val minLen = if (tag == "h2" || tag == "h3") 6 else minParaLen
                p.length >= minLen
            }
            .filter { (_, p) -> !TAIL_NOISE_REGEX.matches(p) }
            .filter { (_, p) -> !p.contains("http://", ignoreCase = true) && !p.contains("https://", ignoreCase = true) }
            .filter { (_, p) -> title.isBlank() || !p.equals(title, ignoreCase = true) }
            .map { (_, p) -> p }
            .distinct()
            .toList()
    }

    fun extractBody(html: String, title: String = "", author: String = ""): String {
        var cleaned = NOISE_COMMENT_REGEX.replace(html, "")
        cleaned = NOISE_BLOCK_REGEX.replace(cleaned, "")
        // Loại bỏ dần các khối chứa quảng cáo / tin liên quan / mạng xã hội lồng nhau (tối đa 4 lượt)
        repeat(4) {
            val next = NOISE_CLASS_DIV_REGEX.replace(cleaned, "")
            if (next == cleaned) return@repeat
            cleaned = next
        }

        val sapo = extractSapo(cleaned, title)

        // Thử vùng div nội dung chuẩn báo Việt bằng bộ đếm thẻ <div> cân bằng (không bị cắt cụt khi có div con)
        val vnDivOpenRegex = Regex(
            """(?is)<div[^>]*class=["'][^"']*(?:fck_detail|singular-content|detail-content|detail__content|article__body|article-content|content-detail|maincontent|entry-content|post-content|cms-body|wysiwyg-detail|nd-content|body-content|text-conent)[^"']*["'][^>]*>"""
        )
        var bestParas: List<String> = emptyList()
        for (m in vnDivOpenRegex.findAll(cleaned)) {
            val cand = extractBalancedDivFrom(cleaned, m.range.last + 1)
            val paras = extractCleanBlocks(cand, title, minParaLen = 12)
            if (paras.sumOf { it.length } > bestParas.sumOf { it.length } && paras.isNotEmpty()) {
                bestParas = paras
            }
        }

        if (bestParas.sumOf { it.length } < 400) {
            for (pat in VN_CONTENT_CONTAINER_PATTERNS) {
                for (m in pat.findAll(cleaned)) {
                    val cand = m.groupValues[1]
                    val paras = extractCleanBlocks(cand, title, minParaLen = 12)
                    if (paras.sumOf { it.length } > bestParas.sumOf { it.length } && paras.isNotEmpty()) {
                        bestParas = paras
                    }
                }
                if (bestParas.sumOf { it.length } >= 400) break
            }
        }

        if (bestParas.isEmpty()) {
            bestParas = extractCleanBlocks(cleaned, title, minParaLen = 28)
        }

        val merged = buildList {
            if (sapo.isNotBlank() && bestParas.none { it.contains(sapo.take(40), ignoreCase = true) }) {
                add(sapo)
            }
            addAll(bestParas)
        }

        // Bỏ dòng cuối nếu trùng hệt tên tác giả (tránh đọc lặp 2 lần khi TTS đọc "Tác giả: ...")
        val finalParas = if (author.isNotBlank() && merged.isNotEmpty() && merged.last().equals(author, ignoreCase = true)) {
            merged.dropLast(1)
        } else {
            merged
        }
        return finalParas.joinToString("\n\n").trim()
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
