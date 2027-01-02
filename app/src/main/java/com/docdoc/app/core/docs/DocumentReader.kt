package com.docdoc.app

import android.content.Context
import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.StringReader
import java.text.Normalizer
import java.util.zip.ZipFile

data class DocPart(
    val title: String,
    val text: String
)

/**
 * Bộ đọc tài liệu thuần Android (thay thế www/docs.js, không cần pdf.js hay jszip.js).
 * Hỗ trợ:
 * - TXT/MD/HTML: Unicode (UTF-8, UTF-16LE/BE BOM, windows-1258), VNI-Windows, TCVN3 (ABC), VISCII + UniversalDetector.
 * - DOCX (word/document.xml): nhận diện thuộc tính phông w:rFonts (VNI-*, .Vn*, VISCII) theo từng run.
 * - ePub (container.xml -> OPF -> nav.xhtml / toc.ncx -> spine -> XHTML): ưu tiên mục lục gốc & chuyển mã phông cũ.
 * - PDF (PdfRenderer.Page.getTextContents() + ML Kit OCR fallback): giải mã theo từng trang & tách chương thông minh.
 */
object DocumentReader {
    private const val MAX_PART_CHARS = 48_000
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val STYLE_SCRIPT_REGEX = Regex("(?is)<(script|style)[^>]*>.*?</\\1>")
    private val MULTI_SPACE_REGEX = Regex("[ \\t\\f\\r]+")
    private val MULTI_NEWLINE_REGEX = Regex("\\n{3,}")
    private val DRM_ALLOWED_REGEX = Regex("obfuscation|pdf/enc#RC")
    private val BLOCK_END_PUNCT = Regex("[.!?…:]$")

    fun splitParts(chapters: List<DocPart>): List<DocPart> {
        val result = mutableListOf<DocPart>()
        for (ch in chapters) {
            var remaining = ch.text.trim()
            if (remaining.isEmpty()) continue
            val chunks = mutableListOf<String>()
            while (remaining.length > MAX_PART_CHARS) {
                var cut = maxOf(
                    remaining.lastIndexOf('\n', MAX_PART_CHARS),
                    remaining.lastIndexOf(". ", MAX_PART_CHARS) + 1
                )
                if (cut < MAX_PART_CHARS / 2) cut = remaining.lastIndexOf(' ', MAX_PART_CHARS)
                if (cut < 1) cut = MAX_PART_CHARS
                chunks.add(remaining.substring(0, cut).trim())
                remaining = remaining.substring(cut).trim()
            }
            if (remaining.isNotEmpty()) chunks.add(remaining)
            chunks.forEachIndexed { i, t ->
                val title = if (chunks.size > 1) "${ch.title} (${i + 1})" else ch.title
                result.add(DocPart(title = title, text = Normalizer.normalize(t, Normalizer.Form.NFC)))
            }
        }
        return result
    }

    private val CHAPTER_HEAD_REGEX = Regex(
        """^(?:(?:chương|hồi|phần|quyển|tập|mục|bài|tiết|thiên|điều|chapter|part|book|volume)\s+(?:[0-9ivxlcdm]+|thứ\s+(?:nhất|nhì|hai|ba|tư|bốn|năm|sáu|bảy|tám|chín|mười)|một|hai|ba|bốn|tư|năm|sáu|bảy|tám|chín|mười|thượng|trung|hạ|đầu|cuối)(?:[\s:–—.-].*)?|(?:lời\s+nói\s+đầu|lời\s+mở\s+đầu|lời\s+tựa|lời\s+kính\s+thưa|lời\s+cảm\s+ơn|lời\s+bạt|bài\s+đọc\s+thêm|tổng\s+kết|mở\s+đầu|lời\s+kết|kết\s+luận|tài\s+liệu\s+tham\s+khảo|phụ\s+lục(?:\s+[a-z0-9ivx]+)?)(?:[\s:–—.-].*)?)$""",
        RegexOption.IGNORE_CASE
    )
    private val BARE_CHAPTER_HEAD_REGEX = Regex(
        """^(?:(?:chương|hồi|phần|quyển|tập|phụ\s+lục|chapter|part|book|volume)\s+(?:[0-9ivxlcdm]+|thứ\s+(?:nhất|nhì|hai|ba|tư|bốn|năm|sáu|bảy|tám|chín|mười)|một|hai|ba|bốn|tư|năm|sáu|bảy|tám|chín|mười|thượng|trung|hạ)|bài\s+đọc\s+thêm)$""",
        RegexOption.IGNORE_CASE
    )
    private val ROMAN_OR_NUM_HEAD_REGEX = Regex(
        """^(?:[IVXLCDM]{1,5}\.\s+[A-ZÀ-Ỹ][^.,;]{2,70}|\d{1,2}\.\s+[A-ZÀ-Ỹ][^\n]{3,65})$"""
    )
    private const val DOCX_HEAD_MARKER = "\u0001H\u0001"
    private val TOC_LINE_REGEX = Regex("""(?:\.\s*){3,}|…|\t\s*\d{1,4}\s*$|\s{3,}\d{1,4}\s*$""")

    fun isChapterHeading(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.startsWith(DOCX_HEAD_MARKER)) return trimmed.removePrefix(DOCX_HEAD_MARKER).trim().length in 2..120
        val clean = trimmed.trimStart('•', '-', '–', '—', '*', '▪', '·', ' ')
        if (clean.length !in 3..120) return false
        if (TOC_LINE_REGEX.containsMatchIn(clean)) return false
        if (CHAPTER_HEAD_REGEX.matches(clean)) return true
        // Đề mục La Mã / số đầu dòng chỉ nhận khi không kết thúc bằng dấu câu giữa đoạn
        if (ROMAN_OR_NUM_HEAD_REGEX.matches(clean) && !clean.endsWith(",") && !clean.endsWith(";")) {
            return true
        }
        return false
    }

    /**
     * Nối các dòng bị ngắt cứng giữa câu từ PDF/OCR để giọng đọc TTS trôi chảy hơn.
     * Bổ sung quy tắc ngắt câu tự nhiên từ docs.js: dòng ngắn (<= 6 từ) không dấu câu đứng trước
     * một dòng ngắn khác (<= 8 từ, như bảng biểu/thơ/nhãn) thì tự thêm dấu chấm để TTS nghỉ nhịp.
     */
    fun reflowPdfParagraphs(text: String): String {
        val lines = cleanWhitespace(text).split('\n')
        if (lines.size <= 1) return Normalizer.normalize(cleanWhitespace(text), Normalizer.Form.NFC)
        val out = StringBuilder()
        var prev = ""
        fun wordCount(s: String): Int = s.trim().split(' ').count { it.isNotEmpty() }
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) {
                if (prev.isNotEmpty()) {
                    out.append(prev).append("\n\n")
                    prev = ""
                }
                continue
            }
            if (isChapterHeading(line)) {
                if (prev.isNotEmpty()) {
                    out.append(prev).append("\n\n")
                    prev = ""
                }
                out.append(line).append("\n\n")
                continue
            }
            if (prev.isEmpty()) {
                prev = line
            } else {
                val endsSentence = BLOCK_END_PUNCT.containsMatchIn(prev)
                val nextLooksBullet = line.startsWith("-") || line.startsWith("•") || line.startsWith("–")
                val shortStandalone = !endsSentence && !isChapterHeading(prev) && !isAllCapsSubtitle(prev) &&
                    wordCount(prev) <= 6 && wordCount(line) <= 8
                if (endsSentence || nextLooksBullet || prev.length < 28) {
                    val flushed = if (shortStandalone) "$prev." else prev
                    out.append(flushed).append('\n')
                    prev = line
                } else {
                    prev = "$prev $line"
                }
            }
        }
        if (prev.isNotEmpty()) out.append(prev)
        return Normalizer.normalize(cleanWhitespace(out.toString()), Normalizer.Form.NFC)
    }

    private fun isAllCapsSubtitle(line: String): Boolean {
        val clean = line.trim()
        if (clean.length !in 2..70) return false
        if (TOC_LINE_REGEX.containsMatchIn(clean)) return false
        if (BLOCK_END_PUNCT.containsMatchIn(clean) && !clean.endsWith(":")) return false
        val letters = clean.filter { it.isLetter() }
        if (letters.length < 2) return false
        return letters.all { it.isUpperCase() }
    }

    fun splitByHeadings(fallbackTitle: String, text: String): List<DocPart> {
        val normalized = cleanWhitespace(text)
        if (normalized.isEmpty()) return emptyList()
        val lines = normalized.split('\n')
        val chapters = mutableListOf<Pair<String, StringBuilder>>()
        var currentTitle = fallbackTitle.ifBlank { "Mở đầu" }
        var currentBuf = StringBuilder()
        var foundHeading = false

        var i = 0
        while (i < lines.size) {
            val rawLine = lines[i]
            val line = rawLine.trim()
            if (isChapterHeading(line)) {
                foundHeading = true
                if (currentBuf.isNotBlank()) {
                    chapters.add(currentTitle to currentBuf)
                }
                var mergedTitle = line
                if (BARE_CHAPTER_HEAD_REGEX.matches(line)) {
                    val subParts = mutableListOf<String>()
                    var j = i + 1
                    var skippedBlank = 0
                    while (j < lines.size && subParts.size < 2) {
                        val nextTrim = lines[j].trim()
                        if (nextTrim.isEmpty()) {
                            if (subParts.isNotEmpty() || skippedBlank >= 1) break
                            skippedBlank++
                            j++
                            continue
                        }
                        if (isAllCapsSubtitle(nextTrim) && !isChapterHeading(nextTrim)) {
                            subParts.add(nextTrim)
                            j++
                            i = j - 1
                        } else {
                            break
                        }
                    }
                    if (subParts.isNotEmpty()) {
                        mergedTitle = "$line — ${subParts.joinToString(" ")}"
                    }
                }
                currentTitle = mergedTitle
                currentBuf = StringBuilder()
            } else {
                if (currentBuf.isNotEmpty()) currentBuf.append('\n')
                currentBuf.append(rawLine)
            }
            i++
        }
        if (currentBuf.isNotBlank()) {
            chapters.add(currentTitle to currentBuf)
        }
        val docParts = if (foundHeading && chapters.size >= 2) {
            chapters
                .map { (t, sb) ->
                    DocPart(
                        t.replace(DOCX_HEAD_MARKER, "").trim(),
                        sb.toString().replace(DOCX_HEAD_MARKER, "").trim()
                    )
                }
                .filter { it.text.length >= 20 }
        } else {
            listOf(DocPart(fallbackTitle.ifBlank { "Tài liệu" }, normalized.replace(DOCX_HEAD_MARKER, "").trim()))
        }
        val finalParts = splitParts(docParts)
        // Chỉ đặt tên "Phần 1, Phần 2..." khi sách thực sự KHÔNG có tiêu đề chương nào (!foundHeading)
        if (!foundHeading && finalParts.size > 1) {
            return finalParts.mapIndexed { idx, p -> DocPart("Phần ${idx + 1}", p.text) }
        }
        return finalParts
    }

    fun readPlainText(
        title: String,
        raw: String,
        encodingMode: TextEncodingMode = TextEncodingMode.AUTO
    ): List<DocPart> {
        val decoded = VietnameseEncodingDecoder.decode(raw, encodingMode)
        return splitByHeadings(title, decoded)
    }

    fun readHtmlFile(
        title: String,
        raw: String,
        encodingMode: TextEncodingMode = TextEncodingMode.AUTO
    ): List<DocPart> {
        val decoded = VietnameseEncodingDecoder.decode(stripHtml(raw), encodingMode)
        return splitByHeadings(title, decoded)
    }

    fun decodeSmartText(
        bytes: ByteArray,
        encodingMode: TextEncodingMode = TextEncodingMode.AUTO
    ): String = VietnameseEncodingDecoder.decodeBytes(bytes, encodingMode)

    suspend fun readEpub(
        file: File,
        encodingMode: TextEncodingMode = TextEncodingMode.AUTO
    ): List<DocPart> = withContext(Dispatchers.IO) {
        ZipFile(file).use { zip ->
            val encEntry = zip.getEntry("META-INF/encryption.xml")
            if (encEntry != null) {
                val encXml = zip.getInputStream(encEntry).bufferedReader(Charsets.UTF_8).readText()
                val algos = parseAttributeValues(encXml, "EncryptionMethod", "Algorithm")
                if (algos.any { !DRM_ALLOWED_REGEX.containsMatchIn(it) }) {
                    throw IllegalStateException("Sách có khóa DRM, không đọc được.")
                }
            }
            val containerEntry = zip.getEntry("META-INF/container.xml")
                ?: throw IllegalStateException("Tệp ePub bị lỗi (thiếu META-INF/container.xml).")
            val containerXml = zip.getInputStream(containerEntry).bufferedReader(Charsets.UTF_8).readText()
            val opfPath = parseAttributeValues(containerXml, "rootfile", "full-path").firstOrNull()
                ?: throw IllegalStateException("Tệp ePub bị lỗi (thiếu đường dẫn OPF).")
            val opfEntry = zip.getEntry(opfPath)
                ?: throw IllegalStateException("ePub thiếu tệp: $opfPath")
            val opfDir = opfPath.substringBeforeLast('/', "")
            val opfXml = zip.getInputStream(opfEntry).bufferedReader(Charsets.UTF_8).readText()

            val manifest = parseManifestItems(opfXml)
            val spineIds = parseAttributeValues(opfXml, "itemref", "idref")
            val tocTitles = parseEpubTocTitles(zip, opfDir, manifest)
            val chapters = mutableListOf<DocPart>()

            spineIds.forEachIndexed { idx, idRef ->
                val item = manifest[idRef] ?: return@forEachIndexed
                val fullPath = resolveZipPath(opfDir, item.href)
                val entry = zip.getEntry(fullPath)
                    ?: zip.getEntry(java.net.URLDecoder.decode(fullPath, "UTF-8"))
                    ?: return@forEachIndexed
                val htmlBytes = zip.getInputStream(entry).use { it.readBytes() }
                val html = VietnameseEncodingDecoder.decodeBytes(htmlBytes, encodingMode)
                val text = VietnameseEncodingDecoder.decode(stripHtmlWithSentenceBreaks(html), encodingMode)
                if (text.length >= 20) {
                    val tocHeading = tocTitles[fullPath]
                        ?: tocTitles[java.net.URLDecoder.decode(fullPath, "UTF-8")]
                        ?: ""
                    val rawHeading = tocHeading
                        .ifBlank { extractHtmlTitle(html) }
                        .ifBlank { "Phần ${idx + 1}" }
                    val heading = VietnameseEncodingDecoder.decode(rawHeading, encodingMode)
                    if (text.length > 6_000) {
                        val sub = splitByHeadings(heading, text)
                        val hasRealSubHeadings = sub.size >= 2 && sub.any { !it.title.startsWith("Phần ") }
                        if (hasRealSubHeadings) {
                            chapters.addAll(sub)
                        } else {
                            chapters.add(DocPart(heading, text))
                        }
                    } else {
                        chapters.add(DocPart(heading, text))
                    }
                }
            }
            splitParts(chapters)
        }
    }

    suspend fun readDocx(
        file: File,
        encodingMode: TextEncodingMode = TextEncodingMode.AUTO
    ): List<DocPart> = withContext(Dispatchers.IO) {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry("word/document.xml")
                ?: throw IllegalStateException("Tệp DOCX thiếu word/document.xml.")
            val xml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
            val text = extractDocxText(xml, encodingMode)
            splitByHeadings(file.nameWithoutExtension, text)
        }
    }

    suspend fun readPdfWithOcr(
        context: Context,
        uri: Uri,
        displayName: String = "",
        encodingMode: TextEncodingMode = TextEncodingMode.AUTO,
        onProgress: (String) -> Unit = {}
    ): List<DocPart> {
        val coord = OcrCoordinator(context)
        try {
            val res = coord.runUri(uri, onProgress)
            val cleanBase = displayName.substringBeforeLast('.').trim()
            val title = cleanBase.ifBlank {
                when {
                    res.ocrPages == 0 -> "Tài liệu PDF"
                    res.textLayerPages == 0 -> "Tài liệu PDF (OCR)"
                    else -> "Tài liệu PDF (văn bản + OCR)"
                }
            }
            // Với PDF lớn (>= 40 trang, ví dụ sách 500–1000 trang): tách chương dạng luồng (streaming)
            // từng trang để giữ ĐÚNG tên chương gốc của sách mà không nhân bản chuỗi gây tràn RAM (OOM).
            // Chỉ khi cả quyển thực sự không có đủ >= 2 tiêu đề chương mới chia cụm dự phòng "Phần 1, Phần 2...".
            if (res.pageTexts.size >= 40) {
                val streamed = splitPdfPagesByHeadings(res.pageTexts, title, encodingMode)
                if (streamed.isNotEmpty()) {
                    DiagLogger.logNative(context, "Docs", "Streamed large PDF (${res.pageTexts.size} pages) into ${streamed.size} parts/chapters cleanly")
                    return streamed
                }
            }
            val rawFixed = if (res.pageTexts.isNotEmpty()) {
                val sampleText = res.text.ifBlank {
                    res.pageTexts.asSequence().filter { it.isNotBlank() }.take(10).joinToString("\n\n").take(16_000)
                }
                val wholeDetected = if (encodingMode == TextEncodingMode.AUTO) {
                    VietnameseEncodingDecoder.detectEncoding(sampleText)
                } else {
                    encodingMode
                }
                res.pageTexts
                    .map { p ->
                        val pageMode = if (encodingMode != TextEncodingMode.AUTO) {
                            encodingMode
                        } else if (wholeDetected != TextEncodingMode.UNICODE) {
                            wholeDetected
                        } else {
                            VietnameseEncodingDecoder.detectEncoding(p)
                        }
                        VietnameseEncodingDecoder.decode(p, pageMode)
                    }
                    .filter { it.isNotBlank() }
                    .joinToString("\n\n")
            } else {
                VietnameseEncodingDecoder.decode(res.text, encodingMode)
            }
            val reflowed = reflowPdfParagraphs(rawFixed)
            val byHeadings = splitByHeadings(title, reflowed)
            // Nếu PDF nhiều trang không có từ khóa Chương/Phần rõ ràng, chia gọn theo cụm ~10 trang để dễ chọn nghe
            if (byHeadings.size == 1 && res.pageTexts.size >= 12) {
                val pagesPerChunk = 10
                val grouped = mutableListOf<DocPart>()
                var pIdx = 0
                var partNum = 1
                while (pIdx < res.pageTexts.size) {
                    val end = (pIdx + pagesPerChunk).coerceAtMost(res.pageTexts.size)
                    val chunkRaw = res.pageTexts.subList(pIdx, end).filter { it.isNotBlank() }.joinToString("\n\n")
                    val chunkFixed = VietnameseEncodingDecoder.decode(chunkRaw, encodingMode)
                    val chunkText = reflowPdfParagraphs(chunkFixed)
                    if (chunkText.isNotBlank()) {
                        grouped.add(DocPart("Phần $partNum", chunkText))
                        partNum++
                    }
                    pIdx = end
                }
                if (grouped.isNotEmpty()) return splitParts(grouped)
            }
            return byHeadings
        } finally {
            coord.close()
        }
    }

    /**
     * Tách chương dạng luồng (streaming) từng trang cho PDF lớn (>= 40 trang).
     * Duyệt từng trang một để nhận diện tiêu đề chương thật (kể cả tiêu đề 2 dòng IN HOA như
     * "CHƯƠNG 1" + "NHẬP MÔN") mà không nối cả quyển vào một chuỗi lớn gây OutOfMemoryError.
     */
    private fun splitPdfPagesByHeadings(
        pageTexts: List<String>,
        fallbackTitle: String,
        encodingMode: TextEncodingMode
    ): List<DocPart> {
        val sampleText = pageTexts.asSequence()
            .filter { it.isNotBlank() }
            .take(15)
            .joinToString("\n\n")
            .take(16_000)
        val wholeDetected = if (encodingMode == TextEncodingMode.AUTO) {
            VietnameseEncodingDecoder.detectEncoding(sampleText)
        } else {
            encodingMode
        }

        val chapters = mutableListOf<DocPart>()
        var currentTitle = fallbackTitle.ifBlank { "Mở đầu" }
        var currentBuf = StringBuilder()
        var foundHeading = false

        for (rawPage in pageTexts) {
            if (rawPage.isBlank()) continue
            val pageMode = if (encodingMode != TextEncodingMode.AUTO) {
                encodingMode
            } else if (wholeDetected != TextEncodingMode.UNICODE) {
                wholeDetected
            } else {
                VietnameseEncodingDecoder.detectEncoding(rawPage)
            }
            val decoded = VietnameseEncodingDecoder.decode(rawPage, pageMode)
            if (decoded.isBlank()) continue
            val pageLines = reflowPdfParagraphs(decoded).split('\n')
            var i = 0
            while (i < pageLines.size) {
                val rawLine = pageLines[i]
                val line = rawLine.trim()
                if (isChapterHeading(line)) {
                    foundHeading = true
                    val flushed = currentBuf.toString().trim()
                    if (flushed.length >= 20) {
                        chapters.add(DocPart(currentTitle.replace(DOCX_HEAD_MARKER, "").trim(), flushed))
                    }
                    val cleanHeadLine = line.trimStart('•', '-', '–', '—', '*', '▪', '·', ' ')
                    var mergedTitle = cleanHeadLine
                    if (BARE_CHAPTER_HEAD_REGEX.matches(cleanHeadLine)) {
                        val subParts = mutableListOf<String>()
                        var j = i + 1
                        var skippedBlank = 0
                        while (j < pageLines.size && subParts.size < 2) {
                            val nextTrim = pageLines[j].trim()
                            if (nextTrim.isEmpty()) {
                                if (subParts.isNotEmpty() || skippedBlank >= 1) break
                                skippedBlank++
                                j++
                                continue
                            }
                            if (isAllCapsSubtitle(nextTrim) && !isChapterHeading(nextTrim)) {
                                subParts.add(nextTrim)
                                j++
                                i = j - 1
                            } else {
                                break
                            }
                        }
                        if (subParts.isNotEmpty()) {
                            mergedTitle = "$line — ${subParts.joinToString(" ")}"
                        }
                    }
                    currentTitle = mergedTitle
                    currentBuf = StringBuilder()
                } else if (line.isNotEmpty() || currentBuf.isNotEmpty()) {
                    if (currentBuf.isNotEmpty()) currentBuf.append('\n')
                    currentBuf.append(rawLine)
                }
                i++
            }
            if (currentBuf.isNotEmpty()) currentBuf.append("\n\n")
        }
        val lastFlushed = currentBuf.toString().trim()
        if (lastFlushed.length >= 20) {
            chapters.add(DocPart(currentTitle.replace(DOCX_HEAD_MARKER, "").trim(), lastFlushed))
        }

        if (foundHeading && chapters.size >= 2) {
            return splitParts(chapters)
        }

        // Dự phòng khi cả quyển thực sự KHÔNG có đủ >= 2 tiêu đề chương: chia cụm 10 trang sạch (không ghi "tr.")
        val pagesPerChunk = 10
        val grouped = mutableListOf<DocPart>()
        var pIdx = 0
        var partNum = 1
        val totalP = pageTexts.size
        while (pIdx < totalP) {
            val end = (pIdx + pagesPerChunk).coerceAtMost(totalP)
            val sbChunk = StringBuilder()
            for (k in pIdx until end) {
                val p = pageTexts[k]
                if (p.isBlank()) continue
                val pageMode = if (encodingMode != TextEncodingMode.AUTO) {
                    encodingMode
                } else if (wholeDetected != TextEncodingMode.UNICODE) {
                    wholeDetected
                } else {
                    VietnameseEncodingDecoder.detectEncoding(p)
                }
                val dec = VietnameseEncodingDecoder.decode(p, pageMode)
                if (dec.isNotBlank()) {
                    if (sbChunk.isNotEmpty()) sbChunk.append("\n\n")
                    sbChunk.append(dec)
                }
            }
            val chunkText = reflowPdfParagraphs(sbChunk.toString())
            if (chunkText.isNotBlank()) {
                grouped.add(DocPart(title = "Phần $partNum", text = chunkText))
                partNum++
            }
            pIdx = end
        }
        return splitParts(grouped)
    }

    /**
     * Đọc nội dung word/document.xml có xét thuộc tính phông w:rFonts (w:ascii / w:hAnsi)
     * để giải mã chính xác từng run văn bản dùng phông cũ VNI-*, .Vn* (TCVN3), VISCII
     * mà không làm hỏng các đoạn Unicode hiện đại.
     */
    private fun extractDocxText(xml: String, encodingMode: TextEncodingMode): String {
        val sb = StringBuilder()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))
        var event = parser.eventType
        var inText = false
        var inRun = false
        var runFont = ""
        var inHeadingPara = false
        val runBuf = StringBuilder()
        var usedFontHint = false

        fun flushRun() {
            if (runBuf.isNotEmpty()) {
                val chunk = runBuf.toString()
                val hint = if (encodingMode == TextEncodingMode.AUTO) {
                    VietnameseEncodingDecoder.fontEncodingHint(runFont)
                } else {
                    encodingMode
                }
                if (hint != null && hint != TextEncodingMode.UNICODE) {
                    usedFontHint = true
                    sb.append(VietnameseEncodingDecoder.decode(chunk, hint))
                } else {
                    sb.append(chunk)
                }
                runBuf.setLength(0)
            }
        }

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "pStyle" -> {
                            val styleVal = (parser.getAttributeValue(null, "val") ?: "").lowercase()
                            if (styleVal.startsWith("heading1") || styleVal.startsWith("heading2") ||
                                styleVal.startsWith("heading 1") || styleVal.startsWith("heading 2") ||
                                styleVal == "title"
                            ) {
                                inHeadingPara = true
                                sb.append(DOCX_HEAD_MARKER)
                            }
                        }
                        "r" -> {
                            inRun = true
                            runFont = ""
                        }
                        "rFonts" -> {
                            if (inRun) {
                                val f = parser.getAttributeValue(null, "ascii")
                                    ?: parser.getAttributeValue(null, "hAnsi")
                                    ?: parser.getAttributeValue(null, "cs")
                                    ?: ""
                                if (f.isNotBlank()) runFont = f
                            }
                        }
                        "t" -> inText = true
                        "tab" -> if (inRun) runBuf.append('\t') else sb.append('\t')
                        "br", "cr" -> if (inRun) runBuf.append('\n') else sb.append('\n')
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inText) {
                        if (inRun) runBuf.append(parser.text) else sb.append(parser.text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "t" -> inText = false
                        "r" -> {
                            flushRun()
                            inRun = false
                            runFont = ""
                        }
                        "p" -> {
                            flushRun()
                            inHeadingPara = false
                            sb.append('\n')
                        }
                    }
                }
            }
            event = parser.next()
        }
        flushRun()
        val combined = cleanWhitespace(sb.toString())
        return if (!usedFontHint || encodingMode != TextEncodingMode.AUTO) {
            VietnameseEncodingDecoder.decode(combined, encodingMode)
        } else {
            Normalizer.normalize(combined, Normalizer.Form.NFC)
        }
    }

    private data class ManifestItem(val href: String, val mediaType: String, val properties: String)

    private fun parseAttributeValues(xml: String, tagLocalName: String, attrName: String): List<String> {
        val out = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == tagLocalName) {
                val v = parser.getAttributeValue(null, attrName)
                if (!v.isNullOrBlank()) out.add(v)
            }
            event = parser.next()
        }
        return out
    }

    private fun parseManifestItems(opfXml: String): Map<String, ManifestItem> {
        val map = mutableMapOf<String, ManifestItem>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(opfXml))
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "item") {
                val id = parser.getAttributeValue(null, "id")
                val href = parser.getAttributeValue(null, "href")
                val mt = parser.getAttributeValue(null, "media-type").orEmpty()
                val props = parser.getAttributeValue(null, "properties").orEmpty()
                if (!id.isNullOrBlank() && !href.isNullOrBlank()) {
                    map[id] = ManifestItem(href, mt, props)
                }
            }
            event = parser.next()
        }
        return map
    }

    /**
     * Đọc tên chương gốc từ EPUB 3 (`nav.xhtml`) hoặc EPUB 2 (`toc.ncx`).
     * Trả về map: đường_dẫn_trong_zip -> tên_chương.
     */
    private fun parseEpubTocTitles(
        zip: ZipFile,
        opfDir: String,
        manifest: Map<String, ManifestItem>
    ): Map<String, String> {
        val result = linkedMapOf<String, String>()

        // 1. Ưu tiên EPUB 3 nav.xhtml (properties chứa "nav")
        val navItem = manifest.values.firstOrNull { it.properties.contains("nav") }
        if (navItem != null) {
            val navPath = resolveZipPath(opfDir, navItem.href)
            val navDir = navPath.substringBeforeLast('/', "")
            val navEntry = zip.getEntry(navPath)
            if (navEntry != null) {
                try {
                    val navHtml = zip.getInputStream(navEntry).bufferedReader(Charsets.UTF_8).readText()
                    val linkRe = Regex("""(?is)<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""")
                    for (m in linkRe.findAll(navHtml)) {
                        val href = resolveZipPath(navDir, m.groupValues[1])
                        val label = stripHtml(m.groupValues[2]).replace('\n', ' ').trim().take(100)
                        if (href.isNotBlank() && label.isNotBlank() && href !in result) {
                            result[href] = label
                        }
                    }
                } catch (_: Throwable) {}
            }
        }
        if (result.isNotEmpty()) return result

        // 2. Fallback EPUB 2 toc.ncx
        val ncxItem = manifest.values.firstOrNull {
            it.mediaType.contains("dtbncx") || it.href.endsWith(".ncx", ignoreCase = true)
        }
        if (ncxItem != null) {
            val ncxPath = resolveZipPath(opfDir, ncxItem.href)
            val ncxDir = ncxPath.substringBeforeLast('/', "")
            val ncxEntry = zip.getEntry(ncxPath)
            if (ncxEntry != null) {
                try {
                    val ncxXml = zip.getInputStream(ncxEntry).bufferedReader(Charsets.UTF_8).readText()
                    val parser = Xml.newPullParser()
                    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    parser.setInput(StringReader(ncxXml))
                    var event = parser.eventType
                    var inNavLabel = false
                    var inText = false
                    var currentLabel = ""
                    while (event != XmlPullParser.END_DOCUMENT) {
                        when (event) {
                            XmlPullParser.START_TAG -> when (parser.name) {
                                "navLabel" -> inNavLabel = true
                                "text" -> if (inNavLabel) inText = true
                                "content" -> {
                                    val src = parser.getAttributeValue(null, "src").orEmpty()
                                    if (src.isNotBlank() && currentLabel.isNotBlank()) {
                                        val full = resolveZipPath(ncxDir, src)
                                        if (full !in result) result[full] = currentLabel.take(100)
                                    }
                                    currentLabel = ""
                                }
                            }
                            XmlPullParser.TEXT -> if (inText) currentLabel += parser.text
                            XmlPullParser.END_TAG -> when (parser.name) {
                                "text" -> inText = false
                                "navLabel" -> {
                                    inNavLabel = false
                                    currentLabel = currentLabel.trim()
                                }
                            }
                        }
                        event = parser.next()
                    }
                } catch (_: Throwable) {}
            }
        }
        return result
    }

    private fun extractHtmlTitle(html: String): String {
        val m = Regex("(?is)<(?:h1|h2|title)[^>]*>(.*?)</(?:h1|h2|title)>").find(html) ?: return ""
        return stripHtml(m.groupValues[1]).lineSequence().firstOrNull()?.trim().orEmpty().take(80)
    }

    fun stripHtml(html: String): String {
        val noScript = STYLE_SCRIPT_REGEX.replace(html, "")
        val withBreaks = noScript
            .replace(Regex("(?i)</?(p|div|br|li|h[1-6]|tr)[^>]*>"), "\n")
        val noTags = HTML_TAG_REGEX.replace(withBreaks, " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
        return cleanWhitespace(noTags)
    }

    private fun stripHtmlWithSentenceBreaks(html: String): String {
        val raw = stripHtml(html)
        if (raw.isEmpty()) return raw
        return raw.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n") { line ->
                if (BLOCK_END_PUNCT.containsMatchIn(line)) line else "$line."
            }
    }

    private fun cleanWhitespace(text: String): String {
        val lines = text.replace("\r\n", "\n")
            .split('\n')
            .map { MULTI_SPACE_REGEX.replace(it, " ").trim() }
        return MULTI_NEWLINE_REGEX.replace(lines.joinToString("\n"), "\n\n").trim()
    }

    private fun resolveZipPath(baseDir: String, rawHref: String): String {
        val clean = rawHref.substringBefore('#').substringBefore('?')
        val decoded = try {
            java.net.URLDecoder.decode(clean, "UTF-8")
        } catch (_: Throwable) {
            clean
        }
        val combined = if (baseDir.isEmpty() || decoded.startsWith("/")) {
            decoded.trimStart('/')
        } else {
            "$baseDir/$decoded"
        }
        val parts = ArrayDeque<String>()
        for (seg in combined.split('/')) {
            when {
                seg.isEmpty() || seg == "." -> {}
                seg == ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(seg)
            }
        }
        return parts.joinToString("/")
    }
}
