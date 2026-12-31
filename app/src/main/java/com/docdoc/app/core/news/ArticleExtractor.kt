package com.docdoc.app

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.text.Normalizer

data class ExtractedArticle(
    val title: String,
    val text: String,
    val url: String,
    val protocol: String,
    val author: String = ""
)

/**
 * Bộ bóc tách nội dung bài báo / trang web thuần Android dùng Jsoup (HTML5 DOM thật)
 * kết hợp thuật toán chấm điểm kiểu Mozilla Readability (tương đương bản v5.4.18)
 * và tối ưu riêng cho báo điện tử Việt Nam:
 *  - Xóa sạch quảng cáo, tin liên quan, bình luận, menu, chân trang, figure/figcaption/table
 *    theo đúng cây DOM (không bị lỗi lồng thẻ div hoặc cắt cụt nội dung như regex).
 *  - Giữ đầy đủ: Tiêu đề + Sapo + tiêu đề phụ (h2/h3) + toàn bộ đoạn văn (p) + danh sách (li) + Tác giả.
 *  - Tự chuẩn hóa dấu câu kết đoạn (.) để TTS nghỉ hơi tự nhiên.
 */
class ArticleExtractor(private val http: CronetHttpClient) {

    private val NOISE_TAG_SELECTOR =
        "script, style, noscript, svg, nav, footer, aside, form, iframe, button, select, option, canvas, figure, figcaption, table, template, dialog"

    private val VN_CONTAINER_SELECTOR = listOf(
        "article.fck_detail",
        "article.detail-content",
        "article.singular-content",
        "article.article-content",
        "article.content-detail",
        "div.fck_detail",
        "div.singular-content",
        "div.detail-content",
        "div.detail__content",
        "div.article__body",
        "div.article-content",
        "div.content-detail",
        "div.maincontent",
        "div.entry-content",
        "div.post-content",
        "div.cms-body",
        "div.wysiwyg-detail",
        "div.nd-content",
        "div.body-content",
        "div.text-conent",
        "div#main-detail-body",
        "div.main-content",
        "div.article-body",
        "div.content-body",
        "div.news-content",
        "div.detail-cmain",
        "div.entry-body",
        "div.knc-content",
        "div.afcbc-body",
        "div.sp-detail-maincontent",
        "div[itemprop=articleBody]"
    ).joinToString(", ")

    private val SAPO_SELECTOR =
        "p.detail-sapo, h2.detail-sapo, div.detail-sapo, p.singular-sapo, h2.singular-sapo, div.singular-sapo, p.article-sapo, h2.article-sapo, p.cms-desc, h2.cms-desc, p.description, h2.description, p.sapo, h2.sapo, p.lead, div.sapo, div.article-lead"

    private val AUTHOR_SELECTOR =
        "p.author_mail, div.author_mail, span.author_mail, .author-name, .detail-author, .cms-author, .byline, .article-author, .author-info, a[rel=author]"

    // Word-boundary regex giống nguyên tắc UNLIKELY_CANDIDATES của Mozilla Readability
    // (tránh khớp nhầm chuỗi con như lead-, read-, head-, article-header)
    private val UNLIKELY_CANDIDATES_RE = Regex(
        """(?i)(?:^|[\s_-])(?:banner|advert|advertisement|ads|adbox|adsense|adzone|sponsor|sponsored|promo|promotion|related|tin-lien-quan|tinlienquan|box-tin|more-news|comment|comments|binh-luan|binhluan|share|social|toolbar|breadcrumb|breadcrumbs|tag-box|taglist|tags|copyright|popup|modal|newsletter|subscribe|subscription|cookie|cookies|menu|navbar|navigation|sidebar|footer|widget|tab-content|recommended|recommend|suggest|suggestion|most-read|xem-nhieu|read-more|also-read|author-box|bottom-detail|box-category|box-related|box-comment)(?:$|[\s_-])"""
    )

    private val OK_MAYBE_CANDIDATE_RE = Regex(
        """(?i)(?:and|article|body|column|content|main|shadow|fck_detail|detail|singular|sapo|lead|cms-body|wysiwyg|entry|post|story)"""
    )

    private val TAIL_NOISE_REGEX = Regex(
        """(?i)^(?:xem thêm|đọc thêm|tin liên quan|bài liên quan|tin cùng chuyên mục|mời bạn đọc|xem video|ảnh:|ảnh minh họa|video:|từ khóa:|tags?:|chia sẻ|theo dõi|đăng ký|bản quyền|mọi ý kiến|gửi bình luận|bình luận|liên hệ tòa soạn|nguồn:|>>|>>>).*"""
    )

    private val SHORT_AGENCY_NOISE_RE = Regex(
        """(?i)^(?:pv|ttxvn|ctv|theo\s+[^\n]{2,50}|nguồn\s*:\s*[^\n]{2,60})\.?$"""
    )

    private val ENDS_WITH_PUNCT_RE = Regex("""[.!?…:]$""")
    private val INLINE_URL_RE = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

    private val JSON_LD_AUTHOR_OBJ_RE = Regex(
        "(?is)\"author\"\\s*:\\s*(?:\\[\\s*)?\\{\\s*[^{}]*?\"name\"\\s*:\\s*\"([^\"]{2,80})\""
    )
    private val JSON_LD_AUTHOR_STR_RE = Regex(
        "(?is)\"author\"\\s*:\\s*\"([^\"]{2,80})\""
    )

    suspend fun fetchAndExtract(url: String, fallbackTitle: String = ""): ExtractedArticle {
        val res = http.fetch(url)
        if (res.status != 200) {
            DiagLogger.event("news", "Extract HTTP ${res.status} url=$url")
            throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        }
        val doc = Jsoup.parse(res.data, res.url)
        val title = extractTitleFromDoc(doc).ifBlank { fallbackTitle.trim() }
        val author = extractAuthorFromDoc(doc, res.data)
        val jsonLdBody = extractJsonLdArticleBody(res.data)
        val domBody = extractBodyFromDoc(doc, title, author)
        val useJsonLd = (domBody.length < 300 && jsonLdBody.length > domBody.length + 120) ||
            (jsonLdBody.length > (domBody.length * 1.4).toInt() && jsonLdBody.length > domBody.length + 200)
        val text = if (useJsonLd) jsonLdBody else domBody
        DiagLogger.event(
            "news",
            "Extracted len=${text.length} author=${author.isNotBlank()} (${res.protocol}) url=$url"
        )
        return ExtractedArticle(
            title = Normalizer.normalize(title, Normalizer.Form.NFC),
            text = Normalizer.normalize(text, Normalizer.Form.NFC),
            url = res.url,
            protocol = res.protocol,
            author = Normalizer.normalize(author, Normalizer.Form.NFC)
        )
    }

    fun extractTitle(html: String): String = extractTitleFromDoc(Jsoup.parse(html))

    private fun extractTitleFromDoc(doc: Document): String {
        val h1 = doc.selectFirst("article h1, main h1, h1.detail-title, h1.title-detail, h1.singular-title, h1")
            ?.text()?.trim().orEmpty()
        if (h1.isNotBlank()) return h1.lineSequence().firstOrNull()?.trim().orEmpty()
        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()
        if (ogTitle.isNotBlank()) return ogTitle
        return doc.title().trim().lineSequence().firstOrNull()?.trim().orEmpty()
    }

    fun extractAuthor(html: String): String = extractAuthorFromDoc(Jsoup.parse(html), html)

    /** Bóc tách tên tác giả từ JSON-LD, thẻ meta, khối tác giả chuẩn báo Việt, hoặc dòng chữ đậm căn phải. */
    private fun extractAuthorFromDoc(doc: Document, rawHtml: String): String {
        fun cleanCandidate(raw: String): String {
            val txt = raw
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
        doc.select("script[type=application/ld+json]").forEach { script ->
            val json = script.data()
            JSON_LD_AUTHOR_OBJ_RE.find(json)?.groupValues?.get(1)?.let {
                val c = cleanCandidate(it)
                if (c.isNotEmpty()) return c
            }
            JSON_LD_AUTHOR_STR_RE.find(json)?.groupValues?.get(1)?.let {
                val c = cleanCandidate(it)
                if (c.isNotEmpty()) return c
            }
        }
        JSON_LD_AUTHOR_OBJ_RE.find(rawHtml)?.groupValues?.get(1)?.let {
            val c = cleanCandidate(it)
            if (c.isNotEmpty()) return c
        }

        // 2. Meta author
        doc.selectFirst("meta[name=author], meta[property=article:author]")?.attr("content")?.let {
            val c = cleanCandidate(it)
            if (c.isNotEmpty()) return c
        }

        // 3. Khối tác giả HTML
        for (el in doc.select(AUTHOR_SELECTOR)) {
            val c = cleanCandidate(el.text())
            if (c.isNotEmpty()) return c
        }

        // 4. Dòng chữ đậm căn phải cuối bài (phổ biến trên báo Việt như VnExpress/CafeF)
        val rightAligned = doc.select("p[style*=right] strong, p[style*=right] b, p[align=right] strong, p[align=right] b")
        rightAligned.lastOrNull()?.text()?.let {
            val c = cleanCandidate(it)
            if (c.isNotEmpty() && c.length <= 45) return c
        }
        return ""
    }

    private val JSON_LD_BODY_RE = Regex(
        "(?is)\"articleBody\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\]){80,})\""
    )

    private fun extractJsonLdArticleBody(rawHtml: String): String {
        val m = JSON_LD_BODY_RE.find(rawHtml) ?: return ""
        val decoded = m.groupValues[1]
            .replace("\\n", "\n")
            .replace("\\r", "")
            .replace("\\t", " ")
            .replace("\\\"", "\"")
            .replace("\\/", "/")
            .replace("\\\\", "\\")
        return org.jsoup.parser.Parser.unescapeEntities(decoded, false)
            .split(Regex("\n+"))
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.length >= 20 && !TAIL_NOISE_REGEX.matches(it) && !SHORT_AGENCY_NOISE_RE.matches(it) }
            .joinToString("\n\n") { ensureEndPunctuation(it) }
            .trim()
    }

    fun extractBody(html: String, title: String = "", author: String = ""): String {
        val jsonLdBody = extractJsonLdArticleBody(html)
        val domBody = extractBodyFromDoc(Jsoup.parse(html), title, author)
        val useJsonLd = (domBody.length < 300 && jsonLdBody.length > domBody.length + 120) ||
            (jsonLdBody.length > (domBody.length * 1.4).toInt() && jsonLdBody.length > domBody.length + 200)
        return if (useJsonLd) jsonLdBody else domBody
    }

    private fun extractBodyFromDoc(doc: Document, title: String, author: String): String {
        val sapo = extractSapo(doc, title)

        // Xóa thẻ rác trước khi chấm điểm DOM (giống v5.4.18)
        doc.select(NOISE_TAG_SELECTOR).remove()

        // Xóa các khối rác lồng nhau theo ranh giới từ (an toàn tuyệt đối, không xóa nhầm nội dung chính)
        pruneNoiseNodes(doc.body())

        // 1. Ưu tiên vùng nội dung chuẩn của báo Việt
        var bestContainer: Element? = null
        var bestBlocks: List<String> = emptyList()
        var bestLen = 0
        for (el in doc.select(VN_CONTAINER_SELECTOR)) {
            val blocks = extractCleanBlocks(el, title, minParaLen = 12)
            val len = blocks.sumOf { it.length }
            if (len > bestLen) {
                bestLen = len
                bestContainer = el
                bestBlocks = blocks
            }
        }

        // 2. Fallback: <article> hoặc <main>
        if (bestLen < 250) {
            for (el in doc.select("article, main, [role=main]")) {
                val blocks = extractCleanBlocks(el, title, minParaLen = 12)
                val len = blocks.sumOf { it.length }
                if (len > bestLen) {
                    bestLen = len
                    bestContainer = el
                    bestBlocks = blocks
                }
            }
        }

        // 3. Fallback Readability-style DOM scoring: chấm điểm mọi phần tử cha có nhiều đoạn văn dài, ít liên kết
        if (bestLen < 250) {
            val scored = scoreReadabilityContainer(doc.body())
            if (scored != null) {
                val blocks = extractCleanBlocks(scored, title, minParaLen = 20)
                if (blocks.sumOf { it.length } > bestLen) {
                    bestContainer = scored
                    bestBlocks = blocks
                    bestLen = blocks.sumOf { it.length }
                }
            }
        }

        // 4. Fallback cuối cùng: lấy toàn bộ các khối sạch trên body
        if (bestBlocks.isEmpty()) {
            bestBlocks = extractCleanBlocks(doc.body(), title, minParaLen = 28)
        }

        val merged = buildList {
            if (sapo.isNotBlank() && bestBlocks.none { it.contains(sapo.take(40), ignoreCase = true) }) {
                add(ensureEndPunctuation(sapo))
            }
            addAll(bestBlocks)
        }

        val normTitle = normalizeForCompare(title)
        val normAuthor = normalizeForCompare(author)

        val cleaned = merged
            .dropWhile { normTitle.isNotEmpty() && normalizeForCompare(it) == normTitle }
            .let { list ->
                if (normAuthor.isNotEmpty() && list.isNotEmpty() && normalizeForCompare(list.last()) == normAuthor) {
                    list.dropLast(1)
                } else {
                    list
                }
            }
            .distinct()

        return cleaned.joinToString("\n\n").trim()
    }

    private fun extractSapo(doc: Document, title: String): String {
        val el = doc.selectFirst(SAPO_SELECTOR) ?: return ""
        val txt = el.text().replace(Regex("""\s+"""), " ").trim()
        if (txt.length < 20 || txt.length > 500) return ""
        if (title.isNotBlank() && normalizeForCompare(txt) == normalizeForCompare(title)) return ""
        if (TAIL_NOISE_REGEX.matches(txt)) return ""
        return txt
    }

    private fun pruneNoiseNodes(root: Element) {
        val toRemove = ArrayList<Element>()
        for (el in root.allElements) {
            if (el === root || el.tagName() == "body" || el.tagName() == "html") continue
            val role = el.attr("role").lowercase()
            val ariaHidden = el.attr("aria-hidden").equals("true", ignoreCase = true)
            if (ariaHidden || role == "navigation" || role == "banner" || role == "contentinfo" || role == "complementary") {
                toRemove.add(el)
                continue
            }
            val matchStr = "${el.className()} ${el.id()}".trim()
            if (matchStr.isNotEmpty() &&
                UNLIKELY_CANDIDATES_RE.containsMatchIn(matchStr) &&
                !OK_MAYBE_CANDIDATE_RE.containsMatchIn(matchStr)
            ) {
                // Không xóa nhầm thẻ bao ngoài chứa nội dung bài viết thật (nhiều chữ, ít link)
                val textLen = el.text().length
                if (textLen >= 250 && linkDensity(el) < 0.35) continue
                toRemove.add(el)
            }
        }
        for (el in toRemove) {
            if (el.parent() != null) el.remove()
        }
    }

    private fun scoreReadabilityContainer(root: Element): Element? {
        val scores = HashMap<Element, Double>()
        for (p in root.select("p, li, pre")) {
            val txt = p.text().replace(Regex("""\s+"""), " ").trim()
            if (txt.length < 25) continue
            if (linkDensity(p) >= 0.45) continue
            val commas = txt.count { it == ',' || it == ';' }
            val pts = 1.0 + commas + (txt.length / 100.0).coerceAtMost(3.0)
            p.parent()?.let { parent ->
                scores[parent] = (scores[parent] ?: 0.0) + pts
                parent.parent()?.let { grand ->
                    scores[grand] = (scores[grand] ?: 0.0) + pts * 0.5
                }
            }
        }
        return scores.entries
            .map { (el, rawScore) ->
                val adjusted = rawScore * (1.0 - linkDensity(el).coerceIn(0.0, 0.9))
                el to adjusted
            }
            .maxByOrNull { it.second }
            ?.first
    }

    private fun linkDensity(el: Element): Double {
        val totalLen = el.text().replace(Regex("""\s+"""), " ").trim().length
        if (totalLen == 0) return 1.0
        val linkLen = el.select("a").sumOf { it.text().replace(Regex("""\s+"""), " ").trim().length }
        return linkLen.toDouble() / totalLen.toDouble()
    }

    private fun extractCleanBlocks(scope: Element, title: String, minParaLen: Int): List<String> {
        val normTitle = normalizeForCompare(title)
        val out = ArrayList<String>()
        for (el in scope.select("h2, h3, p, li")) {
            // Bỏ thẻ cha nếu chứa phần tử con p/li (giống v5.4.18)
            if (el.selectFirst("p, li") != null) continue
            if (linkDensity(el) >= 0.45) continue
            val rawText = el.text().replace(Regex("""\s+"""), " ").trim()
            val tag = el.tagName().lowercase()
            val minLen = when (tag) {
                "h2", "h3" -> 6
                "li" -> 10
                else -> minParaLen
            }
            if (rawText.length < minLen) continue
            if (TAIL_NOISE_REGEX.matches(rawText)) continue
            if (SHORT_AGENCY_NOISE_RE.matches(rawText)) continue
            val cleanedText = if (rawText.contains("http://", ignoreCase = true) || rawText.contains("https://", ignoreCase = true)) {
                rawText.replace(INLINE_URL_RE, "").replace(Regex("""\s+"""), " ").trim()
            } else {
                rawText
            }
            if (cleanedText.length < minLen) continue
            if (normTitle.isNotEmpty() && normalizeForCompare(cleanedText) == normTitle) continue
            out.add(ensureEndPunctuation(cleanedText))
        }
        return out.distinct()
    }

    private fun ensureEndPunctuation(text: String): String {
        val t = text.trim()
        if (t.isEmpty()) return ""
        return if (ENDS_WITH_PUNCT_RE.containsMatchIn(t)) t else "$t."
    }

    private fun normalizeForCompare(s: String): String {
        return s.replace(Regex("""\s+"""), " ")
            .trim()
            .trimEnd('.', '!', '?', '…', ':', ';')
            .lowercase()
    }
}
