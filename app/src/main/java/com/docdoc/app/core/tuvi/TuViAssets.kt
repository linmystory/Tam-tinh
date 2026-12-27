package com.docdoc.app

import android.content.Context
import org.json.JSONObject

/**
 * Nạp nguyên văn 100% kho dữ liệu Tử Vi, Xem tuổi & Lịch pháp cổ học
 * từ assets/tuvi_data.json và assets/tuvi_guide.json (xuất từ www/tuvi.js & www/tuvi_guide.js).
 */

data class TuViPalaceChartItem(
    val chiIdx: Int,
    val chi: String,
    val name: String,
    val isMenh: Boolean,
    val isThan: Boolean,
    val mainStars: List<String>,
    val subStars: List<String>,
    val trangSinh: String,
    val daiVan: String
)

data class TuViChartResult(
    val cuc: Int,
    val cucName: String,
    val yinYangGender: String,
    val menhLabel: String,
    val thanLabel: String,
    val chuMenh: String,
    val chuThan: String,
    val tieuVanLabel: String,
    val hoaSummary: List<String>,
    val palacesOrdered: List<TuViPalaceChartItem>,
    val schoolNote: String
)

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

    private fun norm12(n: Int): Int = ((n % 12) + 12) % 12

    private fun calcTuViPos(cuc: Int, day: Int): Int {
        var x = 0
        while ((day + x) % cuc != 0) x++
        val q = (day + x) / cuc
        var pos = norm12(2 + q - 1)
        if (x > 0) pos = if (x % 2 == 1) norm12(pos - x) else norm12(pos + x)
        return pos
    }

    /** Trả về (4 hướng tốt, 4 hướng xấu) theo Cung Phi Bát Trạch. */
    fun batTrachDirs(context: Context, kua: Int): Pair<List<String>, List<String>> {
        val dirNames = listOf("Bắc", "Đông Bắc", "Đông", "Đông Nam", "Nam", "Tây Nam", "Tây", "Tây Bắc")
        val goodStars = setOf("Sinh Khí", "Thiên Y", "Diên Niên", "Phục Vị")
        val arr = loadData(context)?.optJSONObject("BAT_TRACH_TABLE")?.optJSONArray(kua.toString())
            ?: return emptyList<String>() to emptyList()
        val good = mutableListOf<String>()
        val bad = mutableListOf<String>()
        for (i in 0 until minOf(8, arr.length())) {
            val star = arr.optString(i)
            val entry = "${dirNames[i]} ($star)"
            if (star in goodStars) good.add(entry) else bad.add(entry)
        }
        return good to bad
    }

    /** Chấm điểm Hợp tuổi tham khảo (X/10) theo 4 tầng cổ điển: Nạp Âm, Thiên Can, Địa Chi, Cung Phi Bát Trạch. */
    fun scorePairCompatibility(
        context: Context,
        yearA: Int,
        yearB: Int,
        isMaleA: Boolean,
        isMaleB: Boolean
    ): Pair<Int, List<String>> {
        var score = 5
        val notes = mutableListOf<String>()
        val elemA = LunarCalendar.napAmOfYear(yearA).second
        val elemB = LunarCalendar.napAmOfYear(yearB).second
        val sinhPairs = setOf(
            "Kim" to "Thủy", "Thủy" to "Mộc", "Mộc" to "Hỏa", "Hỏa" to "Thổ", "Thổ" to "Kim"
        )
        val khacPairs = setOf(
            "Kim" to "Mộc", "Mộc" to "Thổ", "Thổ" to "Thủy", "Thủy" to "Hỏa", "Hỏa" to "Kim"
        )
        when {
            elemA == elemB -> { score += 1; notes.add("Ngũ hành: Đồng hành $elemA (+1)") }
            (elemA to elemB) in sinhPairs || (elemB to elemA) in sinhPairs -> { score += 2; notes.add("Ngũ hành: Tương sinh $elemA – $elemB (+2)") }
            (elemA to elemB) in khacPairs || (elemB to elemA) in khacPairs -> { score -= 1; notes.add("Ngũ hành: Tương khắc $elemA – $elemB (-1)") }
            else -> notes.add("Ngũ hành: Bình hòa $elemA – $elemB")
        }

        val canA = LunarCalendar.canIndex(yearA)
        val canB = LunarCalendar.canIndex(yearB)
        if ((canA - canB + 10) % 10 == 5) {
            score += 1
            notes.add("Thiên Can: ${LunarCalendar.CAN[canA]} – ${LunarCalendar.CAN[canB]} tương hợp (+1)")
        } else {
            notes.add("Thiên Can: ${LunarCalendar.CAN[canA]} – ${LunarCalendar.CAN[canB]} bình thường")
        }

        val chiA = LunarCalendar.chiIndex(yearA)
        val chiB = LunarCalendar.chiIndex(yearB)
        val tamHop = listOf(setOf(8, 0, 4), setOf(2, 6, 10), setOf(5, 9, 1), setOf(11, 3, 7))
        val lucHop = setOf(0 to 1, 2 to 11, 3 to 10, 4 to 9, 5 to 8, 6 to 7)
        val xung = setOf(0 to 6, 1 to 7, 2 to 8, 3 to 9, 4 to 10, 5 to 11)
        when {
            (chiA to chiB) in lucHop || (chiB to chiA) in lucHop -> { score += 2; notes.add("Địa Chi: Lục hợp (+2)") }
            tamHop.any { chiA in it && chiB in it } -> { score += 2; notes.add("Địa Chi: Tam hợp (+2)") }
            (chiA to chiB) in xung || (chiB to chiA) in xung -> { score -= 2; notes.add("Địa Chi: Tứ hành xung (-2)") }
            else -> notes.add("Địa Chi: ${LunarCalendar.CHI[chiA]} – ${LunarCalendar.CHI[chiB]} bình hòa")
        }

        val kuaA = LunarCalendar.kuaNumber(yearA, isMaleA)
        val kuaB = LunarCalendar.kuaNumber(yearB, isMaleB)
        val dongTu = setOf(1, 3, 4, 9)
        val sameGroup = (kuaA in dongTu) == (kuaB in dongTu)
        if (sameGroup) {
            score += 1
            notes.add("Cung Phi Bát Trạch: Cùng nhóm trạch (+1)")
        } else {
            score -= 1
            notes.add("Cung Phi Bát Trạch: Khác nhóm Đông/Tây Tứ Trạch (-1)")
        }

        val finalScore = score.coerceIn(1, 10)
        val verdict = when {
            finalScore >= 8 -> "Rất hợp"
            finalScore >= 6 -> "Khá hợp"
            finalScore >= 4 -> "Trung bình"
            else -> "Nên cân nhắc / hóa giải"
        }
        notes.add(0, "Điểm tham khảo: $finalScore/10 — $verdict")
        return finalScore to notes
    }

    /** Lập lá số Tử Vi đầy đủ 12 cung, 14 chính tinh, phụ tinh, Tứ Hóa, Tràng Sinh, Đại/Tiểu vận, Chủ Mệnh/Chủ Thân. */
    fun buildChart(
        context: Context,
        birthLunar: LunarDate,
        birthYearCanIdx: Int,
        birthYearChiIdx: Int,
        birthHourChiIdx: Int,
        isMale: Boolean,
        targetYear: Int
    ): TuViChartResult? {
        val data = loadData(context) ?: return null
        val palaceNamesArr = data.optJSONArray("PALACE_NAMES") ?: return null
        val cucTable = data.optJSONArray("CUC_TABLE") ?: return null
        val cucInfoObj = data.optJSONObject("CUC_INFO") ?: return null
        val locArr = data.optJSONArray("LOC_TON_POS") ?: return null
        val khoiArr = data.optJSONArray("KHOI_POS") ?: return null
        val vietArr = data.optJSONArray("VIET_POS") ?: return null
        val tuHoaArr = data.optJSONArray("TU_HOA") ?: return null

        val menhPos = norm12(2 + (birthLunar.month - 1) - birthHourChiIdx)
        val thanPos = norm12(2 + (birthLunar.month - 1) + birthHourChiIdx)
        val cuc = cucTable.optJSONArray(birthYearCanIdx % 5)?.optInt(menhPos / 2, 2) ?: 2
        val cucName = cucInfoObj.optString(cuc.toString(), "$cuc Cục")
        val isYangYear = birthYearCanIdx % 2 == 0
        val yinYangGender = "${if (isYangYear) "Dương" else "Âm"} ${if (isMale) "Nam" else "Nữ"}"

        val names = Array(12) { "" }
        val mains = Array(12) { mutableListOf<String>() }
        val subs = Array(12) { mutableListOf<String>() }
        val trangSinhs = Array(12) { "" }
        val daiVans = Array(12) { "" }

        for (i in 0 until 12) {
            names[norm12(menhPos + i)] = palaceNamesArr.optString(i)
        }

        fun addMain(p: Int, s: String) = mains[norm12(p)].add(s)
        fun addSub(p: Int, s: String) = subs[norm12(p)].add(s)

        val tuVi = calcTuViPos(cuc, birthLunar.day)
        addMain(tuVi, "Tử Vi")
        addMain(tuVi - 1, "Thiên Cơ")
        addMain(tuVi - 3, "Thái Dương")
        addMain(tuVi - 4, "Vũ Khúc")
        addMain(tuVi - 5, "Thiên Đồng")
        addMain(tuVi - 8, "Liêm Trinh")

        val thienPhu = norm12(4 - tuVi)
        addMain(thienPhu, "Thiên Phủ")
        addMain(thienPhu + 1, "Thái Âm")
        addMain(thienPhu + 2, "Tham Lang")
        addMain(thienPhu + 3, "Cự Môn")
        addMain(thienPhu + 4, "Thiên Tướng")
        addMain(thienPhu + 5, "Thiên Lương")
        addMain(thienPhu + 6, "Thất Sát")
        addMain(thienPhu + 10, "Phá Quân")

        addSub(4 + (birthLunar.month - 1), "Tả Phụ")
        addSub(10 - (birthLunar.month - 1), "Hữu Bật")
        addSub(10 - birthHourChiIdx, "Văn Xương")
        addSub(4 + birthHourChiIdx, "Văn Khúc")
        addSub(khoiArr.optInt(birthYearCanIdx), "Thiên Khôi")
        addSub(vietArr.optInt(birthYearCanIdx), "Thiên Việt")
        val loc = locArr.optInt(birthYearCanIdx)
        addSub(loc, "Lộc Tồn")
        addSub(loc + 1, "Kình Dương")
        addSub(loc - 1, "Đà La")
        addSub(11 - birthHourChiIdx, "Địa Không")
        addSub(11 + birthHourChiIdx, "Địa Kiếp")

        val hoaLabels = listOf("Hóa Lộc", "Hóa Quyền", "Hóa Khoa", "Hóa Kỵ")
        val hoaRow = tuHoaArr.optJSONArray(birthYearCanIdx)
        val hoaSummary = mutableListOf<String>()
        if (hoaRow != null) {
            for (i in 0 until minOf(4, hoaRow.length())) {
                val starName = hoaRow.optString(i)
                val target = (0 until 12).firstOrNull { starName in mains[it] || starName in subs[it] }
                if (target != null) {
                    subs[target].add("${hoaLabels[i]} ($starName)")
                    hoaSummary.add("${hoaLabels[i]}: $starName tại ${names[target]} (${LunarCalendar.CHI[target]})")
                }
            }
        }

        val tsNames = listOf(
            "Tràng Sinh", "Mộc Dục", "Quan Đới", "Lâm Quan", "Đế Vượng", "Suy",
            "Bệnh", "Tử", "Mộ", "Tuyệt", "Thai", "Dưỡng"
        )
        val tsStart = when (cuc) {
            3 -> 11
            4 -> 5
            6 -> 2
            else -> 8
        }
        val dir = if ((isYangYear && isMale) || (!isYangYear && !isMale)) 1 else -1
        for (i in 0 until 12) {
            trangSinhs[norm12(tsStart + dir * i)] = tsNames[i]
            val startAge = cuc + i * 10
            daiVans[norm12(menhPos + dir * i)] = "$startAge–${startAge + 9} tuổi"
        }

        val chuMenhList = listOf("Tham Lang", "Cự Môn", "Lộc Tồn", "Văn Khúc", "Liêm Trinh", "Vũ Khúc", "Phá Quân", "Vũ Khúc", "Liêm Trinh", "Văn Khúc", "Lộc Tồn", "Cự Môn")
        val chuThanList = listOf("Linh Tinh", "Thiên Tướng", "Thiên Lương", "Thiên Đồng", "Văn Xương", "Thiên Cơ", "Hỏa Tinh", "Thiên Tướng", "Thiên Lương", "Thiên Đồng", "Văn Xương", "Thiên Cơ")
        val chuMenh = chuMenhList[norm12(birthYearChiIdx)]
        val chuThan = chuThanList[norm12(birthYearChiIdx)]

        val tvStart = when (norm12(birthYearChiIdx)) {
            8, 0, 4 -> 10
            5, 9, 1 -> 7
            11, 3, 7 -> 1
            else -> 4
        }
        val tvDir = if (isMale) 1 else -1
        val tm = (targetYear - birthLunar.year + 1).coerceAtLeast(1)
        val tvPos = norm12(tvStart + tvDir * (tm - 1))
        val tieuVanLabel = "Tiểu vận năm $targetYear ($tm tuổi mụ): cung ${names[tvPos]} (${LunarCalendar.CHI[tvPos]})"

        val ordered = (0 until 12).map { i ->
            val p = norm12(menhPos + i)
            TuViPalaceChartItem(
                chiIdx = p,
                chi = LunarCalendar.CHI[p],
                name = names[p],
                isMenh = p == menhPos,
                isThan = p == thanPos,
                mainStars = mains[p].toList(),
                subStars = subs[p].toList(),
                trangSinh = trangSinhs[p],
                daiVan = daiVans[p]
            )
        }

        return TuViChartResult(
            cuc = cuc,
            cucName = cucName,
            yinYangGender = yinYangGender,
            menhLabel = "${names[menhPos]} (${LunarCalendar.CHI[menhPos]})",
            thanLabel = "${names[thanPos]} (${LunarCalendar.CHI[thanPos]})",
            chuMenh = chuMenh,
            chuThan = chuThan,
            tieuVanLabel = tieuVanLabel,
            hoaSummary = hoaSummary,
            palacesOrdered = ordered,
            schoolNote = data.optString("_ghiChuHocThuat")
        )
    }
}
