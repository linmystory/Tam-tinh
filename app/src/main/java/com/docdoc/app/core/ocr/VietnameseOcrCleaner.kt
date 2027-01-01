package com.docdoc.app

import java.text.Normalizer

/**
 * Bộ lọc hậu xử lý OCR tiếng Việt theo chiến lược **bảo thủ (High-Precision, Zero-False-Positive)**:
 * - CHỈ sửa những lỗi kỹ thuật chắc chắn 100% do máy quét / OCR sinh ra (vỡ Unicode, dấu chồng trùng,
 *   lỗi `rn` → `m`, chữ số `0`/`1` kẹp giữa chữ cái, chữ `O` kẹp giữa dãy số, chữ đơn giãn cách,
 *   khoảng trắng thừa trước dấu câu, dấu câu lặp lỗi, ký tự rác vô hình).
 * - TUYỆT ĐỐI KHÔNG tự sửa từ cổ, cách viết cũ (qui/quy, lí/lý, kỉ/kỷ, hoà/hòa, thuỷ/thủy...),
 *   tên riêng hay thuật ngữ Hán-Việt (Tử Vi, Kinh Dịch, Phong Thủy, Can Chi, 24 sơn...).
 * - Không dùng AI suy diễn/viết lại câu nên giữ nguyên văn 100% nghĩa gốc của sách.
 */
object VietnameseOcrCleaner {

    const val PREF_KEY_ENABLED = "ocr_safe_cleanup"

    private val ZERO_WIDTH_RE = Regex("[\\u200B-\\u200D\\u2060\\uFEFF]")
    private val SOFT_HYPHEN_BETWEEN_LETTERS_RE = Regex("""(\p{L})\u00AD(\p{L})""")
    private val MULTI_SPACE_RE = Regex("[ \\t\\f]+")
    private val SPACE_BEFORE_PUNCT_RE = Regex("""[ \t]+([,.;:!?\)\]])""")
    private val DUP_COMMA_RE = Regex(",{2,}")
    private val DUP_SEMI_RE = Regex(";{2,}")
    private val DUP_COLON_RE = Regex(":{2,}")
    private val DUP_TWO_DOTS_RE = Regex("""(?<!\.)\.\.(?!\.)""")
    private val COMMA_DOT_RE = Regex("""(?:,\.|\.,)""")
    private val EDGE_PIPE_RE = Regex("""^[|\s]+|[|\s]+$""")

    // Chữ cái tiếng Việt có dấu đặc trưng (dùng để nhận diện ngữ cảnh tiếng Việt chắc chắn)
    private val VIET_DIACRITIC_CHAR_RE = Regex(
        "[ăâđêôơưĂÂĐÊÔƠƯàáảãạằắẳẵặầấẩẫậèéẻẽẹềếểễệìíỉĩịòóỏõọồốổỗộờớởỡợùúủũụừứửữựỳýỷỹỵ" +
            "ÀÁẢÃẠẰẮẲẴẶẦẤẨẪẬÈÉẺẼẸỀẾỂỄỆÌÍỈĨỊÒÓỎÕỌỒỐỔỖỘỜỚỞỠỢÙÚỦŨỤỪỨỬỮỰỲÝỶỸỴ]"
    )

    // Cụm >= 3 chữ cái đơn tiếng Việt bị tách khoảng trắng do lỗi giãn chữ OCR (vd: "m ệ n h" -> "mệnh")
    private val SPACED_SINGLE_LETTERS_RE = Regex("""(?<![\p{L}\d])(\p{L}(?:[ ]\p{L}){2,})(?![\p{L}\d])""")

    // Dãy số có chữ 'O' kẹp giữa (vd: "2O26" -> "2026", "1O0" -> "100")
    private val DIGIT_O_DIGIT_RE = Regex("""(?<=\d)[Oo](?=\d)""")

    // Dấu thanh combining trong chuẩn NFD
    private val COMBINING_TONES = setOf('\u0300', '\u0301', '\u0303', '\u0309', '\u0323')

    // Danh sách từ tiếng Anh phổ biến chứa "rn" để không bao giờ sửa nhầm khi tài liệu lẫn tiếng Anh
    private val ENGLISH_RN_SKIP = setOf(
        "adorn", "barn", "born", "burn", "churn", "concern", "corn", "corner",
        "darn", "discern", "earn", "eastern", "eternal", "fern", "foreign",
        "govern", "horn", "intern", "internal", "journal", "kernel", "lantern",
        "learn", "modern", "morning", "mourn", "northern", "ornament", "pattern",
        "return", "scorn", "southern", "spurn", "stern", "sworn", "tavern",
        "thorn", "torn", "turn", "urn", "warn", "warning", "western", "worn",
        "yarn", "yearn"
    )

    // Danh sách trắng bảo vệ thuật ngữ cổ / Hán-Việt / Tử Vi / Kinh Dịch / Phong Thủy & cách viết cũ
    private val PROTECTED_TOKENS: Set<String> = setOf(
        // Thiên can & Địa chi
        "giáp", "ất", "bính", "đinh", "mậu", "kỷ", "kỉ", "canh", "tân", "nhâm", "quý", "quí",
        "tý", "tí", "sửu", "dần", "mão", "mẹo", "thìn", "tỵ", "tị", "ngọ", "mùi", "thân", "dậu", "tuất", "hợi",
        // Bát quái, Kinh Dịch & 24 sơn Phong Thủy
        "càn", "kiền", "khôn", "chấn", "tốn", "khảm", "ly", "cấn", "đoài",
        "nhâm", "quý", "giáp", "ất", "bính", "đinh", "canh", "tân",
        "tiểu", "đại", "súc", "quái", "hào", "thoán", "tượng", "quẻ", "biến", "ứng", "thế",
        "kiện", "thuận", "truân", "mông", "nhu", "tụng", "sư", "tỷ", "tỉ", "lý", "lí",
        "thái", "bĩ", "đồng", "hữu", "khiêm", "dự", "tùy", "tuỳ", "cổ", "lâm", "quan",
        "phệ", "hạp", "bí", "bác", "phục", "vọng", "di", "quá", "hàm", "hằng", "độn",
        "tráng", "tấn", "tấn", "minh", "di", "khuê", "kiển", "giải", "tổn", "ích", "quải",
        "cấu", "tụy", "tuỵ", "thăng", "khốn", "tỉnh", "cách", "đỉnh", "tiệm", "muội",
        "phong", "lữ", "hoán", "tiết", "phu", "tế", "vị",
        // Tử Vi & cách viết cổ
        "mệnh", "phúc", "đức", "điền", "trạch", "quan", "lộc", "nô", "bộc", "thiên", "di",
        "tật", "ách", "tài", "bạch", "tử", "tức", "phu", "thê", "huynh", "đệ",
        "liêm", "trinh", "cự", "môn", "phá", "quân", "thất", "sát", "tham", "lang",
        "vũ", "khúc", "lương", "tướng", "cơ", "đồng", "âm", "dương", "phủ", "tả", "phụ",
        "hữu", "bật", "văn", "xương", "khúc", "khôi", "việt", "lộc", "tồn", "kình", "đà",
        "hoả", "hỏa", "linh", "không", "kiếp", "hóa", "hoá", "quyền", "khoa", "kỵ", "kị",
        "triệt", "tuần", "tang", "môn", "bạch", "hổ", "điếu", "khách", "tuế", "kiến",
        "thủy", "thuỷ", "hòa", "hoà", "qui", "quy", "hủy", "huỷ", "tụy", "tuỵ"
    )

    /**
     * Làm sạch bảo thủ một đoạn/trang văn bản OCR tiếng Việt.
     * Chỉ sửa những lỗi kỹ thuật chắc chắn, không đổi cấu trúc dòng.
     */
    fun cleanText(raw: String): String {
        if (raw.isBlank()) return ""
        return raw.split('\n').joinToString("\n") { line -> cleanLine(line) }.trim()
    }

    /**
     * Làm sạch bảo thủ một dòng văn bản OCR.
     */
    fun cleanLine(rawLine: String): String {
        if (rawLine.isBlank()) return ""

        // 1. Gỡ ký tự rác vô hình, ký tự lỗi font (\uFFFD), Private Use Area
        var s = rawLine
            .replace(ZERO_WIDTH_RE, "")
            .replace(SOFT_HYPHEN_BETWEEN_LETTERS_RE, "$1$2")
            .replace("\u00AD", "")
            .replace("\uFFFD", "")
            .filter { ch ->
                val c = ch.code
                !(c in 0xE000..0xF8FF) && (c >= 0x20 || ch == '\t')
            }

        // 2. Xử lý dấu thanh combining bị chồng lặp trước khi chuẩn hóa NFC
        s = dedupeCombiningMarks(s)
        s = Normalizer.normalize(s, Normalizer.Form.NFC)

        // 3. Bỏ dấu gạch đứng rác ở đầu/cuối dòng do viền khung bảng/lề scan
        s = EDGE_PIPE_RE.replace(s, "")

        // 4. Thu gọn khoảng trắng ngang
        s = s.replace(MULTI_SPACE_RE, " ").trim()
        if (s.isEmpty()) return ""

        // 5. Ghép lại từ bị giãn từng chữ cái đơn (chỉ khi >= 3 chữ cái đơn liền nhau)
        s = SPACED_SINGLE_LETTERS_RE.replace(s) { m ->
            val rawGroup = m.groupValues[1]
            val parts = rawGroup.split(' ')
            // Bỏ qua nếu toàn chữ in hoa giống viết tắt hoặc số La Mã (vd: "I I I", "A B C")
            val hasLower = parts.any { ch -> ch.length == 1 && ch[0].isLowerCase() }
            val hasVietDiacritic = VIET_DIACRITIC_CHAR_RE.containsMatchIn(rawGroup)
            // Phải có ít nhất 1 phụ âm đơn (tránh ghép nhầm cụm từ đơn nguyên âm như "a e ở")
            val hasConsonant = parts.any { ch ->
                ch.length == 1 && ch[0].lowercaseChar() in "bcdđghklmnpqrstvx"
            }
            if ((hasLower || hasVietDiacritic) && hasConsonant) parts.joinToString("") else rawGroup
        }

        // 6. Sửa nhầm 'O'/'o' kẹp giữa các chữ số (vd: "2O26" -> "2026")
        s = DIGIT_O_DIGIT_RE.replace(s, "0")

        // 7. Sửa lỗi kỹ thuật bên trong từng token (bảo vệ tuyệt đối Whitelist & từ cổ)
        val hasLineVietContext = VIET_DIACRITIC_CHAR_RE.containsMatchIn(s)
        s = s.split(' ').joinToString(" ") { token ->
            cleanToken(token, hasLineVietContext)
        }

        // 8. Sửa khoảng trắng thừa trước dấu câu & dấu câu lặp lỗi (giữ nguyên dấu "..." ba chấm)
        s = s.replace(SPACE_BEFORE_PUNCT_RE, "$1")
            .replace(DUP_COMMA_RE, ",")
            .replace(DUP_SEMI_RE, ";")
            .replace(DUP_COLON_RE, ":")
            .replace(COMMA_DOT_RE, ".")
            .replace(DUP_TWO_DOTS_RE, ".")
            .replace(MULTI_SPACE_RE, " ")
            .trim()

        return s
    }

    private fun dedupeCombiningMarks(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        var lastCharHadTone = false
        var prevMark = '\u0000'
        for (ch in decomposed) {
            val isCombining = Character.getType(ch) == Character.NON_SPACING_MARK.toInt()
            if (!isCombining) {
                sb.append(ch)
                lastCharHadTone = false
                prevMark = '\u0000'
            } else if (ch == prevMark) {
                // Bỏ qua dấu combining giống hệt lặp ngay liên tiếp
                continue
            } else if (ch in COMBINING_TONES) {
                if (!lastCharHadTone) {
                    sb.append(ch)
                    lastCharHadTone = true
                    prevMark = ch
                }
                // Nếu đã có 1 dấu thanh trên cùng 1 nguyên âm -> bỏ dấu thanh thừa thứ 2
            } else {
                sb.append(ch)
                prevMark = ch
            }
        }
        return sb.toString()
    }

    private fun cleanToken(token: String, hasLineVietContext: Boolean): String {
        if (token.isEmpty()) return token
        // Không bao giờ đụng vào URL, email, đường dẫn
        if (token.contains("://") || token.contains('@') || token.startsWith("www.", ignoreCase = true)) {
            return token
        }

        // Tách dấu câu ở đầu và cuối token để xử lý phần lõi chính xác
        var start = 0
        var end = token.length
        while (start < end && isEdgePunct(token[start])) start++
        while (end > start && isEdgePunct(token[end - 1])) end--
        if (start >= end) return token

        val prefix = token.substring(0, start)
        var core = token.substring(start, end)
        val suffix = token.substring(end)

        // Nếu nằm trong danh sách trắng bảo vệ thuật ngữ cổ/Hán-Việt -> giữ nguyên tuyệt đối
        if (core.lowercase() in PROTECTED_TOKENS) {
            return token
        }

        // Đếm số chữ cái và chữ số trong core
        val letterCount = core.count { it.isLetter() }
        val digitCount = core.count { it.isDigit() }
        val hasVietDiacritic = VIET_DIACRITIC_CHAR_RE.containsMatchIn(core)

        // 7a. Chỉ sửa khi token rõ ràng là 1 từ (nhiều chữ cái, <= 1 chữ số kẹp giữa 2 chữ cái)
        if (letterCount >= 2 && digitCount == 1) {
            val sb = StringBuilder(core)
            for (i in 1 until core.length - 1) {
                val ch = core[i]
                val prev = core[i - 1]
                val next = core[i + 1]
                if (prev.isLetter() && next.isLetter()) {
                    if (ch == '0') {
                        val isUpperCtx = prev.isUpperCase() && next.isUpperCase()
                        sb.setCharAt(i, if (isUpperCtx) 'O' else 'o')
                    } else if (ch == '1' && hasVietDiacritic) {
                        val isUpperCtx = prev.isUpperCase() && next.isUpperCase()
                        sb.setCharAt(i, if (isUpperCtx) 'I' else 'i')
                    }
                }
            }
            core = sb.toString()
        }

        // 7b. Dấu '|' kẹp giữa 2 chữ cái trong từ -> 'l' (trường hợp rất phổ biến khi scan)
        if (letterCount >= 2 && core.contains('|')) {
            val sb = StringBuilder(core)
            for (i in 1 until core.length - 1) {
                if (core[i] == '|' && core[i - 1].isLetter() && core[i + 1].isLetter()) {
                    val isUpperCtx = core[i - 1].isUpperCase() && core[i + 1].isUpperCase()
                    sb.setCharAt(i, if (isUpperCtx) 'L' else 'l')
                }
            }
            core = sb.toString()
        }

        // 7c. Lỗi 'rn' -> 'm' (tiếng Việt & Hán-Việt không bao giờ có 'rn' liền nhau).
        // Chỉ áp dụng khi: bản thân từ có dấu tiếng Việt HOẶC câu đang trong ngữ cảnh tiếng Việt
        // VÀ từ không nằm trong danh sách từ tiếng Anh phổ biến chứa 'rn'.
        if (core.contains("rn", ignoreCase = true) && core.lowercase() !in ENGLISH_RN_SKIP) {
            if (hasVietDiacritic || hasLineVietContext) {
                core = core
                    .replace("RN", "M")
                    .replace("Rn", "M")
                    .replace("rn", "m")
            }
        }

        return "$prefix$core$suffix"
    }

    private fun isEdgePunct(ch: Char): Boolean =
        ch in ",.;:!?\"'“”‘’()[]{}«»…–—-|"
}
