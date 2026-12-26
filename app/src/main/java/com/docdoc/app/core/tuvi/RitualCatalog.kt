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
 * Danh mục 16 nghi lễ Văn khấn & 12 Quan Hành khiển (nạp nguyên văn 100% từ assets/rituals_verbatim.json).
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

    /** Chỉ dùng bản tiếng Việt khi chia sẻ hoặc sao chép. */
    fun formatShareText(ritual: RitualMeta): String =
        "${ritual.title}\n\n${ritual.viOnlyText.ifBlank { ritual.fullText }}"
}
