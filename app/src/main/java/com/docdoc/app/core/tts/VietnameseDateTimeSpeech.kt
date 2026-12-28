package com.docdoc.app

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Chuẩn hóa CHỈ riêng định dạng ngày & giờ sang cách đọc tiếng Việt tự nhiên cho TTS/TalkBack.
 * Nguyên tắc an toàn:
 * - TUYỆT ĐỐI KHÔNG mở rộng từ viết tắt (giữ nguyên UBND, BTC, TNHH, TP.HCM...).
 * - KHÔNG đổi các dạng số mơ hồ như phân số/tỷ số "3/4" khi đứng một mình.
 * - Chỉ áp dụng cho chuỗi đưa vào giọng đọc, không thay đổi nội dung văn bản gốc hiển thị.
 */
object VietnameseDateTimeSpeech {

    private val FULL_DATE_RE = Regex(
        """(?<![\d/.-])(0?[1-9]|[12]\d|3[01])([/-])(0?[1-9]|1[0-2])\2((?:19|20)\d{2})(?![\d/.-])"""
    )
    private val CONTEXT_SHORT_DATE_RE = Regex(
        """\b(ngày|sáng|trưa|chiều|tối|đêm|hôm|mùng)\s+(0?[1-9]|[12]\d|3[01])/(0?[1-9]|1[0-2])(?![\d/])""",
        RegexOption.IGNORE_CASE
    )
    private val TIME_COLON_RE = Regex(
        """(?<![\d:])([01]?\d|2[0-3]):([0-5]\d)(?::([0-5]\d))?(?![\d:])"""
    )
    private val TIME_H_RE = Regex(
        """(?<!\d)([01]?\d|2[0-3])h([0-5]\d)?(?!\p{L}|\d)""",
        RegexOption.IGNORE_CASE
    )

    fun normalizeForSpeech(text: String): String {
        if (text.isBlank()) return text
        var out = text

        // 1. Ngày đầy đủ dd/mm/yyyy hoặc dd-mm-yyyy (tránh lặp "ngày ngày" và tránh đụng URL)
        out = FULL_DATE_RE.replace(out) { m ->
            val d = m.groupValues[1].toInt()
            val mo = m.groupValues[3].toInt()
            val y = m.groupValues[4]
            val before = out.substring(maxOf(0, m.range.first - 10), m.range.first).lowercase()
            if (before.endsWith("ngày ")) "$d tháng $mo năm $y" else "ngày $d tháng $mo năm $y"
        }

        // 2. Ngày ngắn dd/mm CHỈ khi có từ khóa ngữ cảnh (tránh đọc nhầm phân số 3/4)
        out = CONTEXT_SHORT_DATE_RE.replace(out) { m ->
            val kw = m.groupValues[1]
            val d = m.groupValues[2].toInt()
            val mo = m.groupValues[3].toInt()
            val prefix = if (kw.equals("ngày", ignoreCase = true)) "$kw " else "$kw ngày "
            "$prefix$d tháng $mo"
        }

        // 3. Giờ dạng HH:mm hoặc HH:mm:ss
        out = TIME_COLON_RE.replace(out) { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            val sec = m.groupValues[3].toIntOrNull()
            when {
                sec != null && sec > 0 -> "$h giờ $min phút $sec giây"
                min == 0 -> "$h giờ"
                else -> "$h giờ $min phút"
            }
        }

        // 4. Giờ dạng 21h07 hoặc 21h (không khớp với chữ cái liền sau như "21ha")
        out = TIME_H_RE.replace(out) { m ->
            val h = m.groupValues[1].toInt()
            val minStr = m.groupValues[2]
            if (minStr.isEmpty()) {
                "$h giờ"
            } else {
                val min = minStr.toInt()
                if (min == 0) "$h giờ" else "$h giờ $min phút"
            }
        }

        return out
    }

    /** Định dạng timestamp epoch millis (GMT+7) để hiển thị gọn trên thẻ báo (vd: "21:07, 28/12/2026"). */
    fun formatDisplayDateTime(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        val tz = TimeZone.getTimeZone("GMT+07:00")
        val sdf = SimpleDateFormat("HH:mm, dd/MM/yyyy", Locale.US).apply { timeZone = tz }
        return sdf.format(epochMs)
    }

    /** Định dạng timestamp epoch millis (GMT+7) cho TalkBack đọc trơn tru (vd: "21 giờ 7 phút, ngày 28 tháng 12 năm 2026"). */
    fun formatSpokenDateTime(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        val tz = TimeZone.getTimeZone("GMT+07:00")
        val cal = Calendar.getInstance(tz).apply { timeInMillis = epochMs }
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        val d = cal.get(Calendar.DAY_OF_MONTH)
        val mo = cal.get(Calendar.MONTH) + 1
        val y = cal.get(Calendar.YEAR)
        val timePart = if (min == 0) "$h giờ" else "$h giờ $min phút"
        return "$timePart, ngày $d tháng $mo năm $y"
    }
}
