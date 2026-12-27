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
 * Hỗ trợ: TXT/MD/HTML, DOCX (word/document.xml), ePub (container.xml -> OPF -> spine -> XHTML),
 * và PDF scan (chuyển qua OcrCoordinator).
 */
object DocumentReader {
    private const val MAX_PART_CHARS = 48_000
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val STYLE_SCRIPT_REGEX = Regex("(?is)<(script|style)[^>]*>.*?</\\1>")
    private val MULTI_SPACE_REGEX = Regex("[ \\t\\f\\r]+")
    private val MULTI_NEWLINE_REGEX = Regex("\\n{3,}")
    private val DRM_ALLOWED_REGEX = Regex("obfuscation|pdf/enc#RC")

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
        "^(?:chương|hồi|phần|quyển|tập|mục|bài|chapter|part|book|volume)\\s+[0-9ivxlcdm]+(?:[\\s:–—.-].*)?$",
        RegexOption.IGNORE_CASE
    )

    fun splitByHeadings(fallbackTitle: String, text: String): List<DocPart> {
        val normalized = cleanWhitespace(text)
        if (normalized.isEmpty()) return emptyList()
        val chapters = mutableListOf<Pair<String, StringBuilder>>()
        var currentTitle = fallbackTitle.ifBlank { "Mở đầu" }
        var currentBuf = StringBuilder()
        var foundHeading = false

        for (rawLine in normalized.split('\n')) {
            val line = rawLine.trim()
            val isHeading = line.length in 3..85 &&
                !line.contains("...") &&
                CHAPTER_HEAD_REGEX.matches(line)
            if (isHeading) {
                foundHeading = true
                if (currentBuf.isNotBlank()) {
                    chapters.add(currentTitle to currentBuf)
                }
                currentTitle = line
                currentBuf = StringBuilder()
            } else {
                if (currentBuf.isNotEmpty()) currentBuf.append('\n')
                currentBuf.append(rawLine)
            }
        }
        if (currentBuf.isNotBlank()) {
            chapters.add(currentTitle to currentBuf)
        }
        val docParts = if (foundHeading && chapters.size >= 2) {
            chapters.map { (t, sb) -> DocPart(t, sb.toString().trim()) }
        } else {
            listOf(DocPart(fallbackTitle.ifBlank { "Tài liệu" }, normalized))
        }
        return splitParts(docParts)
    }

    fun readPlainText(title: String, raw: String): List<DocPart> =
        splitByHeadings(title, raw)

    fun readHtmlFile(title: String, raw: String): List<DocPart> =
        splitByHeadings(title, stripHtml(raw))

    fun decodeSmartText(bytes: ByteArray): String {
        val utf8 = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        val bad = utf8.count { it == '\uFFFD' }
        if (utf8.isNotEmpty() && bad > utf8.length / 500) {
            try {
                return String(bytes, java.nio.charset.Charset.forName("windows-1258")).removePrefix("\uFEFF")
            } catch (_: Throwable) {
                // Giữ bản UTF-8 nếu thiết bị không có bảng mã windows-1258
            }
        }
        return utf8
    }

    suspend fun readEpub(file: File): List<DocPart> = withContext(Dispatchers.IO) {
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

            val manifest = parseManifest(opfXml)
            val spineIds = parseAttributeValues(opfXml, "itemref", "idref")
            val chapters = mutableListOf<DocPart>()

            spineIds.forEachIndexed { idx, idRef ->
                val rawHref = manifest[idRef] ?: return@forEachIndexed
                val fullPath = resolveZipPath(opfDir, rawHref)
                val entry = zip.getEntry(fullPath)
                    ?: zip.getEntry(java.net.URLDecoder.decode(fullPath, "UTF-8"))
                    ?: return@forEachIndexed
                val html = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
                val text = stripHtml(html)
                if (text.length >= 20) {
                    val heading = extractHtmlTitle(html).ifBlank { "Phần ${idx + 1}" }
                    chapters.add(DocPart(heading, text))
                }
            }
            splitParts(chapters)
        }
    }

    suspend fun readDocx(file: File): List<DocPart> = withContext(Dispatchers.IO) {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry("word/document.xml")
                ?: throw IllegalStateException("Tệp DOCX thiếu word/document.xml.")
            val xml = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
            val text = extractDocxText(xml)
            splitByHeadings(file.nameWithoutExtension, text)
        }
    }

    suspend fun readPdfWithOcr(
        context: Context,
        uri: Uri,
        onProgress: (String) -> Unit = {}
    ): List<DocPart> {
        val coord = OcrCoordinator(context)
        try {
            val res = coord.runUri(uri, onProgress)
            return splitByHeadings("Tài liệu PDF (OCR)", res.text)
        } finally {
            coord.close()
        }
    }

    private fun extractDocxText(xml: String): String {
        val sb = StringBuilder()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(xml))
        var event = parser.eventType
        var inText = false
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "t" -> inText = true
                        "tab" -> sb.append('\t')
                        "br", "cr" -> sb.append('\n')
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inText) sb.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "t" -> inText = false
                        "p" -> sb.append('\n')
                    }
                }
            }
            event = parser.next()
        }
        return cleanWhitespace(sb.toString())
    }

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

    private fun parseManifest(opfXml: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(StringReader(opfXml))
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "item") {
                val id = parser.getAttributeValue(null, "id")
                val href = parser.getAttributeValue(null, "href")
                if (!id.isNullOrBlank() && !href.isNullOrBlank()) map[id] = href
            }
            event = parser.next()
        }
        return map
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
