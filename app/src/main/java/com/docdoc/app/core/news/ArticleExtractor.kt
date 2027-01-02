package com.docdoc.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.text.Normalizer

data class ExtractedArticle(
    val title: String,
    val text: String,
    val url: String,
    val protocol: String,
    val author: String = ""
)

data class SiteArticleRule(
    val content: List<String>,
    val sapo: List<String> = emptyList(),
    val author: List<String> = emptyList(),
    val remove: List<String> = emptyList()
)

/**
 * Bộ bóc tách nội dung bài báo / trang web thuần Android (kiến trúc lai 2 tầng):
 *  - Tầng 1 (ưu tiên, mô hình Miniflux): luật CSS theo từng tên miền từ article_rules.json
 *    (hỗ trợ cập nhật nóng từ GitHub Raw trang-thai/article_rules.json, lưu cache AppStore).
 *  - Tầng 2 (dự phòng & link ngoài): bỏ node ẩn kiểu readability-lxml 0.9 + bảo vệ khung bài
 *    trong pruneNoiseNodes + chấm điểm Mozilla Readability + fallback DOM nguyên bản + JSON-LD.
 *  - Giữ đầy đủ: Tiêu đề + Sapo + tiêu đề phụ (h2/h3) + đoạn văn (p) + danh sách (li) + Tác giả.
 *  - Tự chuẩn hóa dấu câu kết đoạn (.) để TTS nghỉ hơi tự nhiên.
 */
class ArticleExtractor(
    private val http: CronetHttpClient,
    context: Context? = null,
    private val store: AppStore? = null
) {
    private val appCtx = context?.applicationContext

    @Volatile
    private var siteRules: Map<String, SiteArticleRule> = loadCachedOrAssetRules()

    private val NOISE_TAG_SELECTOR =
        "script, style, noscript, svg, nav, footer, aside, form, iframe, button, select, option, canvas, figure, figcaption, table, template, dialog"

    private val HIDDEN_NODE_SELECTOR =
        "[hidden], [style*=display:none], [style*=display: none], [style*=visibility:hidden], [style*=visibility: hidden]"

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
    private val JSON_LD_BODY_RE = Regex(
        "(?is)\"articleBody\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\]){80,})\""
    )

    /** Cập nhật luật CSS bóc tách bài báo từ GitHub Raw (không cần build lại APK). */
    suspend fun refreshRules(remoteJsonUrl: String): Boolean = withContext(Dispatchers.IO) {
        if (!remoteJsonUrl.startsWith("https://", ignoreCase = true)) return@withContext false
        val res = try {
            http.fetch(remoteJsonUrl, bypassCache = true)
        } catch (t: Throwable) {
            appCtx?.let { DiagEventTracker.error(it, "article_rules_sync", t) }
            return@withContext false
        }
        if (res.status != 200) {
            appCtx?.let { DiagEventTracker.event(it, "article_rules_sync", "HTTP ${res.status} from $remoteJsonUrl") }
            return@withContext false
        }
        val parsed = parseRulesJson(res.data)
        if (parsed.isEmpty()) return@withContext false
        store?.putString(KEY_ARTICLE_RULES_JSON, res.data)
        siteRules = parsed
        appCtx?.let { DiagEventTracker.event(it, "article_rules_sync", "Updated ${parsed.size} site rules") }
        true
    }

    suspend fun fetchAndExtract(url: String, fallbackTitle: String = ""): ExtractedArticle {
        val res = http.fetch(url, bypassCache = true)
        if (res.status != 200) {
            DiagLogger.event("news", "Extract HTTP ${res.status} url=$url")
            throw IllegalStateException(CronetHttpClient.friendlyHttpError(res.status))
        }
        val first = extractFromHtml(res.data, res.url, res.protocol, fallbackTitle, url)

        // Lưới an toàn v5.6.4 cho cả 21 đầu báo (và link ngoài): nếu HTML thô bị ngắn (< 700 ký tự hoặc <= 2 đoạn)
        // và chưa qua WebView, mở WebView ẩn (chặn ảnh/video/font/quảng cáo), chờ DOM ổn định rồi
        // chạy song song cả luật báo Việt trên DOM thật lẫn Mozilla Readability.js gốc — chọn bản tốt nhất.
        val firstParaCount = first.text.split(Regex("\n\n+")).count { it.isNotBlank() }
        if ((first.text.length < 700 || firstParaCount <= 2) && res.protocol != "webview") {
            val wvRes = try {
                http.fetchViaWebViewWithReadability(url, timeoutMs = 15_000L)
            } catch (t: Throwable) {
                DiagLogger.event("news", "WebView Readability rescue failed host=${normalizeHost(res.url)} err=${t.message}")
                null
            }
            if (wvRes != null && wvRes.html.isNotBlank()) {
                val fromDom = extractFromHtml(wvRes.html, wvRes.url, "webview", fallbackTitle, url)
                val fromReadability = buildFromMozillaReadability(wvRes, fallbackTitle, fromDom, first)
                val bestWv = if (fromReadability != null && fromReadability.text.length >= fromDom.text.length) {
                    fromReadability
                } else {
                    fromDom
                }
                val bestAuthor = bestWv.author.ifBlank { fromDom.author }.ifBlank { first.author }
                DiagLogger.event(
                    "news",
                    "Rescue host=${normalizeHost(wvRes.url)} first=${first.text.length} dom=${fromDom.text.length} rd=${fromReadability?.text?.length ?: 0} picked=${bestWv.protocol} len=${bestWv.text.length}"
                )
                if (bestWv.text.length > first.text.length + 80) {
                    return bestWv.copy(author = bestAuthor)
                }
            }
        }
        return first
    }

    private fun buildFromMozillaReadability(
        wvRes: WebViewReadabilityResult,
        fallbackTitle: String,
        domRef: ExtractedArticle,
        firstRef: ExtractedArticle
    ): ExtractedArticle? {
        val title = wvRes.title.ifBlank { domRef.title }.ifBlank { firstRef.title }.ifBlank { fallbackTitle.trim() }
        val author = wvRes.byline
            .replace(Regex("""\s+"""), " ")
            .replace(Regex("""^(?:tác giả|bài|thực hiện)\s*:\s*""", RegexOption.IGNORE_CASE), "")
            .trim()
            .trim('-', '–', '—', '.', ',', ':')
            .takeIf { it.length in 2..75 && !it.contains("http://", ignoreCase = true) && !it.contains("https://", ignoreCase = true) && !it.contains("@") }
            .orEmpty()
            .ifBlank { domRef.author }
            .ifBlank { firstRef.author }

        val fromHtmlBlocks = if (wvRes.contentHtml.isNotBlank()) {
            val doc = Jsoup.parseBodyFragment(wvRes.contentHtml, wvRes.url)
            doc.select(NOISE_TAG_SELECTOR).remove()
            doc.select(HIDDEN_NODE_SELECTOR).remove()
            extractCleanBlocks(doc.body(), title, minParaLen = 12)
        } else {
            emptyList()
        }
        val htmlText = finalizeBlocks("", fromHtmlBlocks, title, author)
        val plainText = if (wvRes.textContent.isNotBlank()) {
            wvRes.textContent
                .split(Regex("\n+"))
                .map { it.replace(Regex("\\s+"), " ").trim() }
                .filter { it.length >= 20 && !TAIL_NOISE_REGEX.matches(it) && !SHORT_AGENCY_NOISE_RE.matches(it) }
                .distinct()
                .joinToString("\n\n") { ensureEndPunctuation(it) }
                .trim()
        } else {
            ""
        }
        val bestText = if (plainText.length > htmlText.length + 120) plainText else htmlText
        if (bestText.length < 150) return null
        return ExtractedArticle(
            title = Normalizer.normalize(title, Normalizer.Form.NFC),
            text = Normalizer.normalize(bestText, Normalizer.Form.NFC),
            url = wvRes.url,
            protocol = "readability",
            author = Normalizer.normalize(author, Normalizer.Form.NFC)
        )
    }

    private fun extractFromHtml(
        html: String,
        finalUrl: String,
        protocol: String,
        fallbackTitle: String,
        requestedUrl: String
    ): ExtractedArticle {
        val doc = Jsoup.parse(html, finalUrl)
        val host = normalizeHost(finalUrl)
        val matchedRule = findRuleForHost(host)

        val title = extractTitleFromDoc(doc).ifBlank { fallbackTitle.trim() }
        val author = extractAuthorFromDoc(doc, html, matchedRule)
        val jsonLdBody = extractJsonLdArticleBody(html)

        // Tầng 1: luật CSS theo từng tên miền (kiểu Miniflux)
        val ruleBody = if (matchedRule != null) {
            extractBySiteRule(Jsoup.parse(html, finalUrl), matchedRule, title, author)
        } else {
            ""
        }

        // Tầng 2: Readability thuần Kotlin (chỉ bỏ qua khi Tầng 1 đã lấy đủ dài & rõ ràng)
        val domBody = if (ruleBody.length >= 600) {
            ""
        } else {
            extractBodyFromDoc(doc, title, author)
        }
        val rawFallbackBody = if (ruleBody.length < 600 && domBody.length < 600 && jsonLdBody.length < 600) {
            extractUnprunedFallback(Jsoup.parse(html, finalUrl), title, author)
        } else {
            ""
        }

        val bestGenericDom = if (rawFallbackBody.length > domBody.length + 120) rawFallbackBody else domBody
        val useRule = ruleBody.length >= 250 && (ruleBody.length >= (bestGenericDom.length * 0.75).toInt() || bestGenericDom.length < 300)
        val baseDom = if (useRule) ruleBody else bestGenericDom
        val useJsonLd = (baseDom.length < 300 && jsonLdBody.length > baseDom.length + 120) ||
            (jsonLdBody.length > (baseDom.length * 1.4).toInt() && jsonLdBody.length > baseDom.length + 200)
        val text = if (useJsonLd) jsonLdBody else baseDom
        val mode = when {
            useJsonLd -> "ld"
            useRule -> "rule"
            rawFallbackBody.length > domBody.length + 120 -> "raw"
            else -> "dom"
        }

        DiagLogger.event(
            "news",
            "Extracted len=${text.length} (rule=${ruleBody.length}, dom=${domBody.length}, raw=${rawFallbackBody.length}, ld=${jsonLdBody.length}, mode=$mode) host=$host author=${author.isNotBlank()} ($protocol) url=$requestedUrl"
        )
        return ExtractedArticle(
            title = Normalizer.normalize(title, Normalizer.Form.NFC),
            text = Normalizer.normalize(text, Normalizer.Form.NFC),
            url = finalUrl,
            protocol = protocol,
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

    fun extractAuthor(html: String): String = extractAuthorFromDoc(Jsoup.parse(html), html, null)

    /** Bóc tách tên tác giả từ JSON-LD, thẻ meta, rule của báo, khối tác giả chuẩn, hoặc chữ đậm căn phải. */
    private fun extractAuthorFromDoc(doc: Document, rawHtml: String, rule: SiteArticleRule?): String {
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

        // 3. Rule tác giả riêng của báo (nếu có)
        if (rule != null && rule.author.isNotEmpty()) {
            val sel = rule.author.joinToString(", ")
            for (el in doc.select(sel)) {
                val c = cleanCandidate(el.text())
                if (c.isNotEmpty()) return c
            }
        }

        // 4. Khối tác giả HTML chung
        for (el in doc.select(AUTHOR_SELECTOR)) {
            val c = cleanCandidate(el.text())
            if (c.isNotEmpty()) return c
        }

        // 5. Dòng chữ đậm căn phải cuối bài (phổ biến trên báo Việt như VnExpress/CafeF)
        val rightAligned = doc.select("p[style*=right] strong, p[style*=right] b, p[align=right] strong, p[align=right] b")
        rightAligned.lastOrNull()?.text()?.let {
            val c = cleanCandidate(it)
            if (c.isNotEmpty() && c.length <= 45) return c
        }
        return ""
    }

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

    fun extractBody(html: String, title: String = "", author: String = "", url: String = ""): String {
        val rule = if (url.isNotBlank()) findRuleForHost(normalizeHost(url)) else null
        val jsonLdBody = extractJsonLdArticleBody(html)
        val ruleBody = if (rule != null) extractBySiteRule(Jsoup.parse(html, url), rule, title, author) else ""
        val domBody = if (ruleBody.length >= 600) "" else extractBodyFromDoc(Jsoup.parse(html, url), title, author)
        val rawFallback = if (ruleBody.length < 600 && domBody.length < 600 && jsonLdBody.length < 600) {
            extractUnprunedFallback(Jsoup.parse(html, url), title, author)
        } else {
            ""
        }
        val bestGenericDom = if (rawFallback.length > domBody.length + 120) rawFallback else domBody
        val useRule = ruleBody.length >= 250 && (ruleBody.length >= (bestGenericDom.length * 0.75).toInt() || bestGenericDom.length < 300)
        val baseDom = if (useRule) ruleBody else bestGenericDom
        val useJsonLd = (baseDom.length < 300 && jsonLdBody.length > baseDom.length + 120) ||
            (jsonLdBody.length > (baseDom.length * 1.4).toInt() && jsonLdBody.length > baseDom.length + 200)
        return if (useJsonLd) jsonLdBody else baseDom
    }

    /** Tầng 1 (Miniflux): chọn đúng khung bài bằng CSS selector của từng báo, chỉ xoá remove-selector riêng. */
    private fun extractBySiteRule(doc: Document, rule: SiteArticleRule, title: String, author: String): String {
        if (rule.content.isEmpty()) return ""
        val sapo = extractSapo(doc, title, rule.sapo)
        doc.select(NOISE_TAG_SELECTOR).remove()
        doc.select(HIDDEN_NODE_SELECTOR).remove()

        var bestBlocks: List<String> = emptyList()
        var bestLen = 0
        for (selector in rule.content) {
            val matches = try {
                doc.select(selector)
            } catch (_: Throwable) {
                continue
            }
            if (matches.isEmpty()) continue
            val combined = ArrayList<String>()
            for (el in matches) {
                val copy = el.clone()
                if (rule.remove.isNotEmpty()) {
                    try {
                        copy.select(rule.remove.joinToString(", ")).remove()
                    } catch (_: Throwable) {}
                }
                combined.addAll(extractCleanBlocks(copy, title, minParaLen = 12))
            }
            val uniqueBlocks = combined.distinct()
            val len = uniqueBlocks.sumOf { it.length }
            if (len > bestLen) {
                bestLen = len
                bestBlocks = uniqueBlocks
            }
        }
        if (bestBlocks.isEmpty()) return ""
        return finalizeBlocks(sapo, bestBlocks, title, author)
    }

    private fun extractBodyFromDoc(doc: Document, title: String, author: String): String {
        val sapo = extractSapo(doc, title)

        // Xóa thẻ rác & node ẩn thật sự trước khi chấm điểm DOM (readability-lxml 0.9)
        doc.select(NOISE_TAG_SELECTOR).remove()
        doc.select(HIDDEN_NODE_SELECTOR).remove()

        // Xóa các khối rác lồng nhau theo ranh giới từ (luôn bảo vệ vùng nội dung chính)
        pruneNoiseNodes(doc.body())

        var bestBlocks: List<String> = emptyList()
        var bestLen = 0
        for (el in doc.select(VN_CONTAINER_SELECTOR)) {
            val blocks = extractCleanBlocks(el, title, minParaLen = 12)
            val len = blocks.sumOf { it.length }
            if (len > bestLen) {
                bestLen = len
                bestBlocks = blocks
            }
        }

        for (el in doc.select("article, main, [role=main]")) {
            val blocks = extractCleanBlocks(el, title, minParaLen = 12)
            val len = blocks.sumOf { it.length }
            if (len > bestLen) {
                bestLen = len
                bestBlocks = blocks
            }
        }

        val scored = scoreReadabilityContainer(doc.body())
        if (scored != null) {
            val blocks = extractCleanBlocks(scored, title, minParaLen = 12)
            val len = blocks.sumOf { it.length }
            if (len > bestLen) {
                bestBlocks = blocks
                bestLen = len
            }
        }

        if (bestBlocks.isEmpty()) {
            bestBlocks = extractCleanBlocks(doc.body(), title, minParaLen = 28)
        }

        return finalizeBlocks(sapo, bestBlocks, title, author)
    }

    private fun finalizeBlocks(sapo: String, bodyBlocks: List<String>, title: String, author: String): String {
        val merged = buildList {
            if (sapo.isNotBlank() && bodyBlocks.none { it.contains(sapo.take(40), ignoreCase = true) }) {
                add(ensureEndPunctuation(sapo))
            }
            addAll(bodyBlocks)
        }
        val normTitle = normalizeForCompare(title)
        val normAuthor = normalizeForCompare(author)
        return merged
            .dropWhile { normTitle.isNotEmpty() && normalizeForCompare(it) == normTitle }
            .let { list ->
                if (normAuthor.isNotEmpty() && list.isNotEmpty() && normalizeForCompare(list.last()) == normAuthor) {
                    list.dropLast(1)
                } else {
                    list
                }
            }
            .distinct()
            .joinToString("\n\n")
            .trim()
    }

    private fun extractSapo(doc: Document, title: String, customSelectors: List<String> = emptyList()): String {
        val sel = if (customSelectors.isNotEmpty()) {
            (customSelectors + SAPO_SELECTOR).joinToString(", ")
        } else {
            SAPO_SELECTOR
        }
        val el = try {
            doc.selectFirst(sel)
        } catch (_: Throwable) {
            doc.selectFirst(SAPO_SELECTOR)
        } ?: return ""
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
            // Tuyệt đối KHÔNG xóa thẻ bao ngoài đang chứa vùng nội dung bài viết thật
            if (el.selectFirst(VN_CONTAINER_SELECTOR) != null || el.selectFirst("article, main, [role=main]") != null) {
                continue
            }
            val realParaCount = el.select("p").count { it.text().trim().length >= 60 && linkDensity(it) < 0.35 }
            if (realParaCount >= 3) continue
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
                val textLen = el.text().length
                if (textLen >= 250 && linkDensity(el) < 0.35) continue
                toRemove.add(el)
            }
        }
        for (el in toRemove) {
            if (el.parent() != null) el.remove()
        }
    }

    /** Lượt dự phòng không chạy pruneNoiseNodes (chỉ bỏ script/style/nav/footer/aside/form/iframe/node ẩn). */
    private fun extractUnprunedFallback(doc: Document, title: String, author: String): String {
        val sapo = extractSapo(doc, title)
        doc.select("script, style, noscript, svg, nav, footer, aside, form, iframe, button, select, option, canvas, template, dialog").remove()
        doc.select(HIDDEN_NODE_SELECTOR).remove()
        var bestBlocks: List<String> = emptyList()
        var bestLen = 0
        for (el in doc.select(VN_CONTAINER_SELECTOR)) {
            val blocks = extractCleanBlocks(el, title, minParaLen = 12)
            val len = blocks.sumOf { it.length }
            if (len > bestLen) {
                bestLen = len
                bestBlocks = blocks
            }
        }
        for (el in doc.select("article, main, [role=main]")) {
            val blocks = extractCleanBlocks(el, title, minParaLen = 12)
            val len = blocks.sumOf { it.length }
            if (len > bestLen) {
                bestLen = len
                bestBlocks = blocks
            }
        }
        val scored = scoreReadabilityContainer(doc.body())
        if (scored != null) {
            val blocks = extractCleanBlocks(scored, title, minParaLen = 12)
            if (blocks.sumOf { it.length } > bestLen) {
                bestBlocks = blocks
            }
        }
        if (bestBlocks.isEmpty()) {
            bestBlocks = extractCleanBlocks(doc.body(), title, minParaLen = 28)
        }
        return finalizeBlocks(sapo, bestBlocks, title, author)
    }

    private fun scoreReadabilityContainer(root: Element): Element? {
        val scores = HashMap<Element, Double>()
        for (p in root.select("p, li, pre")) {
            val txt = p.text().replace(Regex("""\s+"""), " ").trim()
            if (txt.length < 25) continue
            if (linkDensity(p) >= 0.70) continue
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
            if (el.selectFirst("p, li") != null) continue
            if (linkDensity(el) >= 0.85) continue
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
        // Dự phòng cho các báo đặt đoạn văn trực tiếp trong <div> hoặc ngăn bằng <br>
        if (out.sumOf { it.length } < 250) {
            val minDivLen = maxOf(minParaLen, 20)
            for (div in scope.select("div")) {
                if (div.selectFirst("div, p, li, h2, h3, article, section") != null) continue
                if (linkDensity(div) >= 0.70) continue
                val parts = div.html()
                    .split(Regex("(?i)<br\\s*/?>"))
                    .map { Jsoup.parse(it).text().replace(Regex("""\s+"""), " ").trim() }
                    .filter { it.length >= minDivLen }
                for (pText in parts) {
                    if (TAIL_NOISE_REGEX.matches(pText)) continue
                    if (SHORT_AGENCY_NOISE_RE.matches(pText)) continue
                    val cleaned = if (pText.contains("http://", ignoreCase = true) || pText.contains("https://", ignoreCase = true)) {
                        pText.replace(INLINE_URL_RE, "").replace(Regex("""\s+"""), " ").trim()
                    } else {
                        pText
                    }
                    if (cleaned.length < minDivLen) continue
                    if (normTitle.isNotEmpty() && normalizeForCompare(cleaned) == normTitle) continue
                    out.add(ensureEndPunctuation(cleaned))
                }
            }
        }
        return out.distinct()
    }

    private fun normalizeHost(url: String): String {
        return try {
            val h = URI(url).host?.lowercase().orEmpty()
            if (h.startsWith("www.")) h.substring(4) else h
        } catch (_: Throwable) {
            ""
        }
    }

    private fun findRuleForHost(host: String): SiteArticleRule? {
        if (host.isEmpty()) return null
        siteRules[host]?.let { return it }
        val parts = host.split('.')
        for (i in 1 until parts.size - 1) {
            val parent = parts.subList(i, parts.size).joinToString(".")
            siteRules[parent]?.let { return it }
        }
        return null
    }

    private fun loadCachedOrAssetRules(): Map<String, SiteArticleRule> {
        val cached = store?.getString(KEY_ARTICLE_RULES_JSON, "").orEmpty()
        if (cached.isNotBlank()) {
            val parsed = parseRulesJson(cached)
            if (parsed.isNotEmpty()) return parsed
        }
        val ctx = appCtx ?: return emptyMap()
        return try {
            val assetText = ctx.assets.open("article_rules.json").bufferedReader(Charsets.UTF_8).readText()
            parseRulesJson(assetText)
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun parseRulesJson(raw: String): Map<String, SiteArticleRule> = try {
        val root = JSONObject(raw.trim())
        val rulesObj = root.optJSONObject("rules") ?: return emptyMap()
        val out = LinkedHashMap<String, SiteArticleRule>()
        val keys = rulesObj.keys()
        while (keys.hasNext()) {
            val host = keys.next().trim().lowercase()
            val obj = rulesObj.optJSONObject(host) ?: continue
            val content = jsonStringList(obj.optJSONArray("content"))
            if (content.isEmpty()) continue
            out[host] = SiteArticleRule(
                content = content,
                sapo = jsonStringList(obj.optJSONArray("sapo")),
                author = jsonStringList(obj.optJSONArray("author")),
                remove = jsonStringList(obj.optJSONArray("remove"))
            )
        }
        out
    } catch (_: Throwable) {
        emptyMap()
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) out.add(s)
        }
        return out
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

    companion object {
        private const val KEY_ARTICLE_RULES_JSON = "cached_article_rules_json"
    }
}
