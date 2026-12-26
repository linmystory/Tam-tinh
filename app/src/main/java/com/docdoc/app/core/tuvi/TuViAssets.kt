package com.docdoc.app

import android.content.Context
import org.json.JSONObject

/**
 * Nạp nguyên văn 100% kho dữ liệu Tử Vi, Xem tuổi & Lịch pháp cổ học
 * từ assets/tuvi_data.json và assets/tuvi_guide.json (xuất từ www/tuvi.js & www/tuvi_guide.js).
 */
object TuViAssets {
    @Volatile
    private var dataCache: JSONObject? = null

    @Volatile
    private var guideCache: JSONObject? = null

    fun loadData(context: Context): JSONObject? {
        dataCache?.let { return it }
        return try {
            val raw = context.assets.open("tuvi_data.json").bufferedReader(Charsets.UTF_8).readText()
            JSONObject(raw).also { dataCache = it }
        } catch (_: Throwable) {
            null
        }
    }

    fun loadGuide(context: Context): JSONObject? {
        guideCache?.let { return it }
        return try {
            val raw = context.assets.open("tuvi_guide.json").bufferedReader(Charsets.UTF_8).readText()
            JSONObject(raw).also { guideCache = it }
        } catch (_: Throwable) {
            null
        }
    }

    private fun formatGuideValue(v: Any?): String = when (v) {
        is String -> v
        is JSONObject -> buildString {
            val tone = v.optString("tone", "")
            val good = v.optString("good", "")
            val bad = v.optString("bad", "")
            val avoid = v.optString("avoid", "")
            if (tone.isNotBlank()) append("[$tone] ")
            if (good.isNotBlank()) append("Nên: $good. ")
            if (bad.isNotBlank()) append("Kỵ: $bad.")
            else if (avoid.isNotBlank()) append("Kỵ: $avoid.")
            if (isEmpty()) append(v.toString())
        }.trim()
        else -> v?.toString().orEmpty()
    }

    /** Lấy nguyên văn một mục đơn lẻ trong tuvi_guide.json (ví dụ TRUC_DETAIL["Kiến"]). */
    fun guideEntryText(context: Context, sectionKey: String, entryKey: String): String {
        val sec = loadGuide(context)?.optJSONObject(sectionKey) ?: return ""
        val v = sec.opt(entryKey) ?: return ""
        return formatGuideValue(v)
    }

    /** Trả về danh sách (tên mục, nội dung giải nghĩa nguyên văn) theo nhóm trong tuvi_guide.json. */
    fun guideSectionEntries(context: Context, sectionKey: String): List<Pair<String, String>> {
        val sec = loadGuide(context)?.optJSONObject(sectionKey) ?: return emptyList()
        val out = mutableListOf<Pair<String, String>>()
        val keys = sec.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val txt = formatGuideValue(sec.opt(k))
            if (txt.isNotBlank()) out.add(k to txt)
        }
        return out
    }

    /** Danh sách 30 Nạp Âm (60 hoa giáp). */
    fun napAmList(context: Context): List<Pair<String, String>> {
        val arr = loadData(context)?.optJSONArray("NAP_AM_30") ?: return emptyList()
        val out = mutableListOf<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONArray(i) ?: continue
            val name = item.optString(0, "")
            val elem = item.optString(1, "")
            if (name.isNotBlank()) out.add(name to elem)
        }
        return out
    }

    /** Tên Cung Phi Bát Trạch từ số Quái (1,2,3,4,6,7,8,9). */
    fun kuaName(context: Context, kua: Int): String =
        loadData(context)?.optJSONObject("KUA_NAME")?.optString(kua.toString(), "") ?: ""

    /** Sao Cửu Diệu chiếu mệnh theo tuổi mụ và giới tính. */
    fun saoCuuDieu(context: Context, tuoiMu: Int, isMale: Boolean): String {
        if (tuoiMu <= 0) return ""
        val key = if (isMale) "SAO_NAM" else "SAO_NU"
        val arr = loadData(context)?.optJSONArray(key) ?: return ""
        if (arr.length() == 0) return ""
        val idx = ((tuoiMu - 1) % 9 + 9) % 9
        return arr.optString(idx, "")
    }

    /** Kiểm tra quan hệ Địa Chi & Thiên Can giữa hai năm sinh từ tuvi_data.json. */
    fun describePairCompatibility(context: Context, yearA: Int, yearB: Int): List<String> {
        val data = loadData(context) ?: return emptyList()
        val canA = LunarCalendar.canIndex(yearA)
        val canB = LunarCalendar.canIndex(yearB)
        val chiA = LunarCalendar.chiIndex(yearA)
        val chiB = LunarCalendar.chiIndex(yearB)
        val out = mutableListOf<String>()

        // Thiên Can hợp (CAN_HOP)
        val canHop = data.optJSONObject("CAN_HOP")
        val canPartner = canHop?.optInt(canA.toString(), -1) ?: -1
        if (canPartner == canB) {
            out.add("Thiên Can: ${LunarCalendar.CAN[canA]} – ${LunarCalendar.CAN[canB]} Tương Hợp")
        } else {
            out.add("Thiên Can: ${LunarCalendar.CAN[canA]} – ${LunarCalendar.CAN[canB]} Bình hòa")
        }

        // Địa Chi: Cùng Chi / Lục Hợp / Tam Hợp / Lục Xung / Tứ Hành Xung / Lục Hại
        val chiNameA = LunarCalendar.CHI[chiA]
        val chiNameB = LunarCalendar.CHI[chiB]
        val lucHop = data.optJSONObject("LUC_HOP")
        val lucHai = data.optJSONObject("LUC_HAI")
        val diff = kotlin.math.abs(chiA - chiB)
        val tags = mutableListOf<String>()
        if (chiA == chiB) tags.add("Cùng Địa Chi")
        if ((lucHop?.optInt(chiA.toString(), -1) ?: -1) == chiB) tags.add("Lục Hợp (tốt)")
        if (diff == 4 || diff == 8) tags.add("Tam Hợp (tốt)")
        if (diff == 6) tags.add("Lục Xung (cần dung hòa)")
        if ((lucHai?.optInt(chiA.toString(), -1) ?: -1) == chiB) tags.add("Lục Hại (cần lưu ý)")
        if (tags.isEmpty()) tags.add("Bình hòa")
        out.add("Địa Chi ($chiNameA – $chiNameB): ${tags.joinToString(" · ")}")
        return out
    }
}
