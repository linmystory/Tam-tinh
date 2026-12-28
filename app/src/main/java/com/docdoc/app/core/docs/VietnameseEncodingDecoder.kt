package com.docdoc.app

import org.mozilla.universalchardet.UniversalDetector
import java.nio.charset.Charset
import java.text.Normalizer

/**
 * Chế độ bảng mã khi đọc tài liệu tệp máy (TXT/MD/HTML/DOCX/EPUB/PDF).
 * AUTO tự động phân biệt Unicode hiện đại với VNI-Windows, TCVN3 (ABC), VISCII
 * và sử dụng UniversalDetector cho tệp .txt ngoại ngữ.
 */
enum class TextEncodingMode(val label: String) {
    AUTO("Tự động"),
    UNICODE("Unicode (UTF-8)"),
    VNI("VNI-Windows"),
    TCVN3("TCVN3 / ABC (.VnTime)"),
    VISCII("VISCII")
}

/**
 * Bộ chuẩn hóa bảng mã tiếng Việt hợp nhất dùng chung cho PDF, EPUB, DOCX, TXT và HTML.
 * Tất cả đầu ra đều được chuẩn hóa về Unicode NFC.
 */
object VietnameseEncodingDecoder {

    private val UNI_VI_CHECK = Regex("[ạ-ỹưđ]", RegexOption.IGNORE_CASE)
    private val VNI_PAT_CHECK = Regex("[aeouyôö][ùøûõïáàåãäâéèúüëê]|ñ|ö|[ìæóòî]", RegexOption.IGNORE_CASE)

    // Ký tự đặc trưng của TCVN3 (ABC / .VnTime) hiếm khi xuất hiện tự nhiên trong tiếng Việt Unicode
    private val TCVN3_MARKER_CHARS = setOf(
        '¨', '©', 'ª', '«', '¬', '\u00AD', '®', '§',
        '¡', '¢', '£', '¤', '¥', '¦',
        'µ', '¶', '·', '¸', '¹', '»', '¼', '½', '¾', 'Æ',
        'Ç', 'È', 'É', 'Ê', 'Ë', 'Ì', 'Î', 'Ï', 'Ñ', 'Ò',
        'Ó', 'Ô', 'Õ', 'Ö', '×', 'Ø', 'Ü', 'Þ', 'ß', 'ä',
        'å', 'æ', 'ç', 'è', 'é', 'ê', 'ë', 'ì', 'î', 'ï',
        'ñ', 'ò', 'ô', 'õ', 'ö', '÷', 'ø', 'ù', 'û', 'ü', 'þ'
    )

    // Ký tự đặc trưng của TCVN3 không trùng với chữ cái tiếng Việt Unicode thông thường
    private val TCVN3_STRONG_MARKERS = setOf(
        '¨', '©', 'ª', '«', '¬', '\u00AD', '®', '§',
        '¡', '¢', '£', '¤', '¥', '¦',
        'µ', '¶', '·', '¸', '¹', '»', '¼', '½', '¾', 'Æ',
        '×', 'Þ', 'ß', '÷', 'þ'
    )

    // Ký tự đặc trưng của VISCII (RFC 1456) — các mã điều khiển/ký hiệu Latin được dùng cho chữ Việt có dấu
    private val VISCII_STRONG_MARKERS = setOf(
        '\u0080', '\u0081', '\u0082', '\u0083', '\u0084', '\u0085', '\u0086', '\u0087',
        '\u0088', '\u0089', '\u008A', '\u008B', '\u008C', '\u008D', '\u008E', '\u008F',
        '\u0090', '\u0091', '\u0092', '\u0093', '\u0094', '\u0095', '\u0096', '\u0097',
        '\u0098', '\u0099', '\u009A', '\u009B', '\u009C', '\u009D', '\u009E', '\u009F',
        '\u00A1', '\u00A2', '\u00A3', '\u00A4', '\u00A5', '\u00A6', '\u00A7', '\u00A8',
        '\u00A9', '\u00AA', '\u00AB', '\u00AC', '\u00AE', '\u00AF', '\u00B0', '\u00B1',
        '\u00B2', '\u00B3', '\u00B4', '\u00B5', '\u00B6', '\u00B7', '\u00B8', '\u00B9',
        '\u00BA', '\u00BB', '\u00BC', '\u00BD', '\u00BE', '\u00BF',
        '\u00D0', '\u00D5', '\u00D6', '\u00D7', '\u00D8', '\u00DE', '\u00DF',
        '\u00F0', '\u00F5', '\u00F6', '\u00F7', '\u00F8', '\u00FE', '\u00FF'
    )

    // --- Bảng mã VNI-Windows -> Unicode ---
    private val VNI_MAP: Map<String, String> by lazy {
        val marks = mapOf(
            "a" to "ùá,øà,ûả,õã,ïạ,êă,éắ,èằ,úẳ,üẵ,ëặ,ââ,áấ,àầ,åẩ,ãẫ,äậ",
            "e" to "ùé,øè,ûẻ,õẽ,ïẹ,âê,áế,àề,åể,ãễ,äệ",
            "o" to "ùó,øò,ûỏ,õõ,ïọ,âô,áố,àồ,åổ,ãỗ,äộ",
            "u" to "ùú,øù,ûủ,õũ,ïụ",
            "y" to "ùý,øỳ,ûỷ,õỹ",
            "ô" to "ùớ,øờ,ûở,õỡ,ïợ",
            "ö" to "ùứ,øừ,ûử,õữ,ïự"
        )
        val map = linkedMapOf(
            "ô" to "ơ", "ö" to "ư", "í" to "í", "ì" to "ì",
            "æ" to "ỉ", "ó" to "ĩ", "ò" to "ị", "î" to "ỵ", "ñ" to "đ"
        )
        for ((base, spec) in marks) {
            for (pair in spec.split(",")) {
                if (pair.length >= 2) map[base + pair[0]] = pair[1].toString()
            }
        }
        for ((k, v) in map.toList()) {
            map[k.uppercase()] = v.uppercase()
            if (k.length >= 2) {
                map[k[0].uppercase() + k.substring(1)] = v.uppercase()
            }
        }
        map
    }

    private val VNI_REGEX: Regex by lazy {
        Regex(VNI_MAP.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) })
    }

    // --- Bảng mã TCVN3 (ABC / .VnTime) -> Unicode (TCVN 5712:1993) ---
    private val TCVN3_MAP: Map<Char, Char> = mapOf(
        // Chữ thường & dấu thanh
        'µ' to 'à', '¶' to 'ả', '·' to 'ã', '¸' to 'á', '¹' to 'ạ',
        '¨' to 'ă', '»' to 'ằ', '¼' to 'ẳ', '½' to 'ẵ', '¾' to 'ắ', 'Æ' to 'ặ',
        '©' to 'â', 'Ç' to 'ầ', 'È' to 'ẩ', 'É' to 'ẫ', 'Ê' to 'ấ', 'Ë' to 'ậ',
        '®' to 'đ',
        'Ì' to 'è', 'Î' to 'ẻ', 'Ï' to 'ẽ', 'Ð' to 'é', 'Ñ' to 'ẹ',
        'ª' to 'ê', 'Ò' to 'ề', 'Ó' to 'ể', 'Ô' to 'ễ', 'Õ' to 'ế', 'Ö' to 'ệ',
        '×' to 'ì', 'Ø' to 'ỉ', 'Ü' to 'ĩ', 'Ý' to 'í', 'Þ' to 'ị',
        'ß' to 'ò', 'á' to 'ỏ', 'â' to 'õ', 'ã' to 'ó', 'ä' to 'ọ',
        '«' to 'ô', 'å' to 'ồ', 'æ' to 'ổ', 'ç' to 'ỗ', 'è' to 'ố', 'é' to 'ộ',
        '¬' to 'ơ', 'ê' to 'ờ', 'ë' to 'ở', 'ì' to 'ỡ', 'í' to 'ớ', 'î' to 'ợ',
        'ï' to 'ù', 'ñ' to 'ủ', 'ò' to 'ũ', 'ó' to 'ú', 'ô' to 'ụ',
        '\u00AD' to 'ư', 'õ' to 'ừ', 'ö' to 'ử', '÷' to 'ữ', 'ø' to 'ứ', 'ù' to 'ự',
        'ú' to 'ỳ', 'û' to 'ỷ', 'ü' to 'ỹ', 'ý' to 'ý', 'þ' to 'ỵ',
        // Chữ hoa TCVN3
        '¡' to 'Ă', '¢' to 'Â', '£' to 'Ê', '¤' to 'Ô', '¥' to 'Ơ', '¦' to 'Ư', '§' to 'Đ'
    )

    // --- Bảng mã VISCII (RFC 1456) -> Unicode (chỉ các mã khác Latin-1) ---
    private val VISCII_MAP: Map<Char, Char> = mapOf(
        '\u0002' to 'Ẳ', '\u0005' to 'Ẵ', '\u0006' to 'Ẫ', '\u0014' to 'Ỷ',
        '\u0019' to 'Ỹ', '\u001E' to 'Ự',
        '\u0080' to 'Ạ', '\u0081' to 'Ắ', '\u0082' to 'Ằ', '\u0083' to 'Ặ',
        '\u0084' to 'Ấ', '\u0085' to 'Ầ', '\u0086' to 'Ẩ', '\u0087' to 'Ậ',
        '\u0088' to 'Ẽ', '\u0089' to 'Ẹ', '\u008A' to 'Ế', '\u008B' to 'Ề',
        '\u008C' to 'Ể', '\u008D' to 'Ễ', '\u008E' to 'Ệ', '\u008F' to 'Ố',
        '\u0090' to 'Ồ', '\u0091' to 'Ổ', '\u0092' to 'Ỗ', '\u0093' to 'Ộ',
        '\u0094' to 'Ợ', '\u0095' to 'Ớ', '\u0096' to 'Ờ', '\u0097' to 'Ở',
        '\u0098' to 'Ị', '\u0099' to 'Ỏ', '\u009A' to 'Ọ', '\u009B' to 'Ỉ',
        '\u009C' to 'Ủ', '\u009D' to 'Ũ', '\u009E' to 'Ụ', '\u009F' to 'Ỳ',
        '\u00A1' to 'ắ', '\u00A2' to 'ằ', '\u00A3' to 'ặ', '\u00A4' to 'ấ',
        '\u00A5' to 'ầ', '\u00A6' to 'ẩ', '\u00A7' to 'ậ', '\u00A8' to 'ẽ',
        '\u00A9' to 'ẹ', '\u00AA' to 'ế', '\u00AB' to 'ề', '\u00AC' to 'ể',
        '\u00AE' to 'ễ', '\u00AF' to 'ệ', '\u00B0' to 'ố', '\u00B1' to 'ồ',
        '\u00B2' to 'ổ', '\u00B3' to 'ỗ', '\u00B4' to 'Ỡ', '\u00B5' to 'ộ',
        '\u00B6' to 'ờ', '\u00B7' to 'ở', '\u00B8' to 'ị', '\u00B9' to 'Ự',
        '\u00BA' to 'Ớ', '\u00BB' to 'Ồ', '\u00BC' to 'Ổ', '\u00BD' to 'Ỡ',
        '\u00BE' to 'ớ', '\u00BF' to 'Ứ',
        '\u00C6' to 'ẳ', '\u00C7' to 'ẵ', '\u00D0' to 'Đ', '\u00D1' to 'ứ',
        '\u00D5' to 'ạ', '\u00D6' to 'ả', '\u00D7' to 'ừ', '\u00D8' to 'ử',
        '\u00DE' to 'ợ', '\u00DF' to 'ư',
        '\u00E3' to 'ă', '\u00EB' to 'ẻ', '\u00EF' to 'ỉ',
        '\u00F0' to 'đ', '\u00F1' to 'ự', '\u00F5' to 'õ', '\u00F6' to 'ỏ',
        '\u00F7' to 'ọ', '\u00F8' to 'ụ', '\u00FB' to 'ủ', '\u00FC' to 'ỷ',
        '\u00FE' to 'ỵ', '\u00FF' to 'ỹ'
    )

    fun isVniFont(fontName: String): Boolean {
        val f = fontName.trim().lowercase()
        return f.startsWith("vni-") || f.startsWith("vni ") || f.contains("vnitimes") || f.contains("vni-times")
    }

    fun isTcvn3Font(fontName: String): Boolean {
        val f = fontName.trim().lowercase()
        return f.startsWith(".vn") || f.startsWith("tcvn") || f.startsWith("abc")
    }

    fun isVisciiFont(fontName: String): Boolean {
        val f = fontName.trim().lowercase()
        return f.contains("viscii") || f.startsWith("viqr") || f.startsWith("vn") && f.contains("vis")
    }

    fun fontEncodingHint(fontName: String): TextEncodingMode? = when {
        fontName.isBlank() -> null
        isVniFont(fontName) -> TextEncodingMode.VNI
        isTcvn3Font(fontName) -> TextEncodingMode.TCVN3
        isVisciiFont(fontName) -> TextEncodingMode.VISCII
        else -> null
    }

    fun isVni(s: String): Boolean {
        if (s.isEmpty()) return false
        val uniCount = UNI_VI_CHECK.findAll(s).count()
        val vniCount = VNI_PAT_CHECK.findAll(s).count()
        if (vniCount >= 3 && vniCount > uniCount * 2) return true
        return uniCount < s.length / 500.0 && vniCount > s.length / 200.0
    }

    fun isTcvn3(s: String): Boolean {
        if (s.length < 4) return false
        val uniCount = UNI_VI_CHECK.findAll(s).count()
        var strongCount = 0
        var totalMarkers = 0
        for (ch in s) {
            if (ch in TCVN3_STRONG_MARKERS) strongCount++
            if (ch in TCVN3_MARKER_CHARS) totalMarkers++
        }
        // TCVN3 không chứa ký tự Unicode mở rộng [ạ-ỹưđ]
        if (uniCount > 0 && uniCount * 3 >= totalMarkers) return false
        if (strongCount >= 3 && totalMarkers > uniCount * 2) return true
        return strongCount >= 2 && s.length <= 120 && uniCount == 0
    }

    fun isViscii(s: String): Boolean {
        if (s.length < 4) return false
        val uniCount = UNI_VI_CHECK.findAll(s).count()
        if (uniCount > 0 && s.length > 40 && uniCount > s.length / 100) return false
        var visCount = 0
        for (ch in s) {
            if (ch in VISCII_STRONG_MARKERS) visCount++
        }
        // Tránh nhận nhầm VNI/TCVN3 là VISCII
        if (visCount >= 3 && !isVni(s) && !isTcvn3(s)) {
            return uniCount * 2 < visCount
        }
        return false
    }

    fun detectEncoding(s: String): TextEncodingMode {
        if (s.isEmpty()) return TextEncodingMode.UNICODE
        val uniCount = UNI_VI_CHECK.findAll(s).count()
        val vniCount = VNI_PAT_CHECK.findAll(s).count()
        var tcvnStrong = 0
        var tcvnAll = 0
        var visCount = 0
        for (ch in s) {
            if (ch in TCVN3_STRONG_MARKERS) tcvnStrong++
            if (ch in TCVN3_MARKER_CHARS) tcvnAll++
            if (ch in VISCII_STRONG_MARKERS) visCount++
        }

        // Nếu nhiều chữ Unicode tiếng Việt mở rộng -> chắc chắn Unicode
        if (uniCount >= 3 && uniCount * 2 >= maxOf(vniCount, tcvnStrong)) {
            return TextEncodingMode.UNICODE
        }
        if (isVni(s) && vniCount >= tcvnStrong) return TextEncodingMode.VNI
        if (isTcvn3(s) && tcvnStrong >= 2) return TextEncodingMode.TCVN3
        if (visCount >= 3 && visCount > uniCount * 2) return TextEncodingMode.VISCII
        return TextEncodingMode.UNICODE
    }

    fun fromVni(s: String): String =
        Normalizer.normalize(VNI_REGEX.replace(s) { m -> VNI_MAP[m.value] ?: m.value }, Normalizer.Form.NFC)

    fun fromTcvn3(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            sb.append(TCVN3_MAP[ch] ?: ch)
        }
        return Normalizer.normalize(sb.toString(), Normalizer.Form.NFC)
    }

    fun fromViscii(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            sb.append(VISCII_MAP[ch] ?: ch)
        }
        return Normalizer.normalize(sb.toString(), Normalizer.Form.NFC)
    }

    fun decode(raw: String, mode: TextEncodingMode = TextEncodingMode.AUTO): String {
        if (raw.isEmpty()) return ""
        val chosen = if (mode == TextEncodingMode.AUTO) detectEncoding(raw) else mode
        return when (chosen) {
            TextEncodingMode.VNI -> fromVni(raw)
            TextEncodingMode.TCVN3 -> fromTcvn3(raw)
            TextEncodingMode.VISCII -> fromViscii(raw)
            TextEncodingMode.UNICODE, TextEncodingMode.AUTO -> Normalizer.normalize(raw, Normalizer.Form.NFC)
        }
    }

    /**
     * Giải mã mảng byte từ tệp TXT/MD/HTML thành chuỗi Unicode NFC:
     * 1) Hỗ trợ BOM UTF-16LE/BE và UTF-8.
     * 2) Nếu người dùng chọn bảng mã cụ thể -> giải mã trực tiếp.
     * 3) Tự động kiểm tra UTF-8 hợp lệ -> kiểm tra VNI/TCVN3/VISCII trên ISO-8859-1/windows-1252
     *    trước khi fallback sang windows-1258 hoặc UniversalDetector (cho tệp ngoại ngữ).
     */
    fun decodeBytes(bytes: ByteArray, mode: TextEncodingMode = TextEncodingMode.AUTO): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) {
                return Normalizer.normalize(String(bytes, Charsets.UTF_16LE).removePrefix("\uFEFF"), Normalizer.Form.NFC)
            }
            if (b0 == 0xFE && b1 == 0xFF) {
                return Normalizer.normalize(String(bytes, Charsets.UTF_16BE).removePrefix("\uFEFF"), Normalizer.Form.NFC)
            }
        }
        if (mode == TextEncodingMode.VNI || mode == TextEncodingMode.TCVN3 || mode == TextEncodingMode.VISCII) {
            val latin = String(bytes, Charsets.ISO_8859_1).removePrefix("\uFEFF")
            return decode(latin, mode)
        }
        if (mode == TextEncodingMode.UNICODE) {
            return Normalizer.normalize(String(bytes, Charsets.UTF_8).removePrefix("\uFEFF"), Normalizer.Form.NFC)
        }

        // AUTO
        val utf8 = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        val bad = utf8.count { it == '\uFFFD' }
        if (bad == 0 || (utf8.isNotEmpty() && bad <= utf8.length / 500)) {
            return decode(utf8, TextEncodingMode.AUTO)
        }

        // Dữ liệu không phải UTF-8 chuẩn: kiểm tra phông Việt 1-byte trước windows-1258
        val iso = String(bytes, Charsets.ISO_8859_1).removePrefix("\uFEFF")
        val detectedIso = detectEncoding(iso)
        if (detectedIso != TextEncodingMode.UNICODE) {
            return decode(iso, detectedIso)
        }

        val win1252 = try {
            String(bytes, Charset.forName("windows-1252")).removePrefix("\uFEFF")
        } catch (_: Throwable) {
            iso
        }
        val detectedWin = detectEncoding(win1252)
        if (detectedWin != TextEncodingMode.UNICODE) {
            return decode(win1252, detectedWin)
        }

        // Thử UniversalDetector cho tệp .txt ngoại ngữ (Nhật, Trung, Hàn, Nga, Pháp...)
        try {
            val detector = UniversalDetector(null)
            val chunk = minOf(bytes.size, 65536)
            detector.handleData(bytes, 0, chunk)
            detector.dataEnd()
            val csName = detector.detectedCharset
            if (!csName.isNullOrBlank() && !csName.equals("WINDOWS-1252", true)) {
                val decoded = String(bytes, Charset.forName(csName)).removePrefix("\uFEFF")
                if (decoded.count { it == '\uFFFD' } < bad) {
                    return Normalizer.normalize(decoded, Normalizer.Form.NFC)
                }
            }
        } catch (_: Throwable) {}

        // Fallback cuối sang windows-1258
        return try {
            val win1258 = String(bytes, Charset.forName("windows-1258")).removePrefix("\uFEFF")
            Normalizer.normalize(win1258, Normalizer.Form.NFC)
        } catch (_: Throwable) {
            Normalizer.normalize(utf8, Normalizer.Form.NFC)
        }
    }
}
