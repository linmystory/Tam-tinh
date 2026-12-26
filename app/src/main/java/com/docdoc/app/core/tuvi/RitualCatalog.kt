package com.docdoc.app

import android.content.Context
import org.json.JSONArray

data class HanhKhien(
    val quan: String,
    val hanhBinh: String,
    val phanQuan: String
)

data class RitualMeta(
    val id: String,
    val title: String,
    val fullText: String,
    val viOnlyText: String,
    val bowNote: String
)

/**
 * Danh mục 16 nghi lễ Văn khấn & 12 Quan Hành khiển (nạp nguyên văn từ assets/rituals_verbatim.json).
 * Theo Ngọc Hạp Ký, Văn khấn cổ truyền Việt Nam & Thọ Mai Gia Lễ.
 */
object RitualCatalog {
    val HANH_KHIEN: List<HanhKhien> = listOf(
        HanhKhien("Chu Vương Hành Khiển", "Thiên Ôn hành binh chi thần", "Lý Tào phán quan"),
        HanhKhien("Triệu Vương Hành Khiển", "Tam thập lục thương hành binh chi thần", "Khúc Tào phán quan"),
        HanhKhien("Ngụy Vương Hành Khiển", "Mộc Tinh hành binh chi thần", "Tiêu Tào phán quan"),
        HanhKhien("Trịnh Vương Hành Khiển", "Thạch Tinh hành binh chi thần", "Liễu Tào phán quan"),
        HanhKhien("Sở Vương Hành Khiển", "Hỏa Tinh hành binh chi thần", "Biểu Tào phán quan"),
        HanhKhien("Ngô Vương Hành Khiển", "Thiên Hao hành binh chi thần", "Hứa Tào phán quan"),
        HanhKhien("Tần Vương Hành Khiển", "Thiên Mao hành binh chi thần", "Ngọc Tào phán quan"),
        HanhKhien("Tống Vương Hành Khiển", "Ngũ Đạo hành binh chi thần", "Lâm Tào phán quan"),
        HanhKhien("Tề Vương Hành Khiển", "Ngũ Miếu hành binh chi thần", "Tống Tào phán quan"),
        HanhKhien("Lỗ Vương Hành Khiển", "Ngũ Nhạc hành binh chi thần", "Cự Tào phán quan"),
        HanhKhien("Việt Vương Hành Khiển", "Thiên Bá hành binh chi thần", "Thành Tào phán quan"),
        HanhKhien("Lưu Vương Hành Khiển", "Ngũ Ôn hành binh chi thần", "Nguyễn Tào phán quan")
    )

    private val SAMPLE_VI_DATE_RE = Regex(
        """Hôm nay là ngày \d+ tháng \d+ năm [^.(]+\(ngày [^,]+, tháng [^)]+\)\."""
    )
    private val SAMPLE_HV_DATE_RE = Regex(
        """Duy tuế thứ [^,]+, [^ ]+ [^ ]+ nguyệt, [^ ]+ [^ ]+ nhật \([^)]+\)\."""
    )
    private val SAMPLE_TAT_NIEN_RE = Regex(
        """chiều Tất niên ngày \d+ tháng Chạp năm [^.,]+\."""
    )

    @Volatile
    private var cachedRituals: List<RitualMeta>? = null

    fun hanhKhienForYear(year: Int): HanhKhien =
        HANH_KHIEN[LunarCalendar.chiIndex(year)]

    fun loadAll(context: Context): List<RitualMeta> {
        cachedRituals?.let { return it }
        val loaded = try {
            val raw = context.assets.open("rituals_verbatim.json").bufferedReader(Charsets.UTF_8).readText()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    val title = o.optString("label", id).trim()
                    val full = o.optString("full", "").trim()
                    val viOnly = o.optString("viOnly", full).trim()
                    val bowNote = o.optString("bowNote", "").trim()
                    if (id.isNotEmpty() && full.isNotEmpty()) {
                        add(RitualMeta(id, title, full, viOnly, bowNote))
                    }
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
        if (loaded.isNotEmpty()) cachedRituals = loaded
        return loaded
    }

    /** Làm sạch tiêu đề khi chia sẻ bản tiếng Việt (bỏ ghi chú Hán-Việt nếu có). */
    fun cleanShareTitle(title: String): String {
        val cleaned = title
            .replace(Regex("""\s*[—–-]\s*Hán[–-]Việt\s*&\s*tiếng Việt""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\(Hán[–-]Việt\s*&\s*tiếng Việt\)""", RegexOption.IGNORE_CASE), "")
            .trim()
        return cleaned.ifBlank { title.trim() }
    }

    /** Ghép ngày âm lịch/Can Chi và thông tin gia chủ (nếu nhập) vào nội dung văn khấn. */
    fun applyPersonalization(
        rawText: String,
        day: Int,
        month: Int,
        year: Int,
        hostName: String = "",
        address: String = "",
        ancestorName: String = ""
    ): String {
        val safeDay = day.coerceIn(1, LunarCalendar.maxDaysInMonth(month, year))
        val info = LunarCalendar.evaluateDay(safeDay, month, year)
        val l = info.lunar
        val yearCc = info.yearCanChi
        val monthCc = info.monthCanChi
        val dayCc = info.dayCanChi
        val leapTxt = if (l.isLeap) " nhuận" else ""
        val hk = hanhKhienForYear(l.year)

        val viDateLine = "Hôm nay là ngày ${l.day} tháng ${l.month}$leapTxt năm $yearCc (ngày $dayCc, tháng $monthCc)."
        val hvDateLine = "Duy tuế thứ $yearCc, $monthCc nguyệt, $dayCc nhật (${l.day}/${l.month}$leapTxt ÂL)."

        val hostParts = buildList {
            if (hostName.isNotBlank()) add("Tín chủ con là: ${hostName.trim()}")
            if (address.isNotBlank()) add("ngụ tại: ${address.trim()}")
        }
        val hostLine = if (hostParts.isNotEmpty()) {
            "${hostParts.joinToString(", ")}, thành tâm kính lễ."
        } else {
            "Tín chủ chúng con thành tâm kính lễ."
        }

        var out = rawText
            .replace(SAMPLE_VI_DATE_RE, viDateLine)
            .replace(SAMPLE_HV_DATE_RE, hvDateLine)
            .replace(SAMPLE_TAT_NIEN_RE, "chiều Tất niên ngày ${l.day} tháng Chạp năm $yearCc.")
            .replace("Tín chủ chúng con thành tâm kính lễ.", hostLine)
            .replace(
                "Tần Vương Hành Khiển, Thiên Mao hành binh chi thần, Ngọc Tào phán quan",
                "${hk.quan}, ${hk.hanhBinh}, ${hk.phanQuan}"
            )

        if (ancestorName.isNotBlank()) {
            out = out.replace(
                "hiển khảo, hiển tỷ, hương linh gia tiên được phối hưởng",
                "hương linh ${ancestorName.trim()} cùng chư vị gia tiên được phối hưởng"
            )
        }
        return out
    }

    /** Chỉ xuất bản văn khấn tiếng Việt trang trọng (không chữ Hán/Hán-Việt, không hướng dẫn lạy/vái). */
    fun formatShareText(
        ritual: RitualMeta,
        day: Int? = null,
        month: Int? = null,
        year: Int? = null,
        hostName: String = "",
        address: String = "",
        ancestorName: String = ""
    ): String {
        val shareTitle = cleanShareTitle(ritual.title)
        val baseVi = ritual.viOnlyText.ifBlank { ritual.fullText }
        if (day == null || month == null || year == null) {
            return "$shareTitle\n\n$baseVi"
        }
        val safeDay = day.coerceIn(1, LunarCalendar.maxDaysInMonth(month, year))
        val info = LunarCalendar.evaluateDay(safeDay, month, year)
        val l = info.lunar
        val leapTxt = if (l.isLeap) " nhuận" else ""
        val dd = safeDay.toString().padStart(2, '0')
        val mm = month.toString().padStart(2, '0')
        val header = "$shareTitle\n($dd/$mm/$year · ${l.day}/${l.month}$leapTxt/${l.year} ÂL — Năm ${info.yearCanChi}, tháng ${info.monthCanChi}, ngày ${info.dayCanChi})"
        val body = applyPersonalization(baseVi, safeDay, month, year, hostName, address, ancestorName)
        return "$header\n\n$body"
    }
}
