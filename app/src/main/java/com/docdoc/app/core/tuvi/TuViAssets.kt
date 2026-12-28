package com.docdoc.app

import android.content.Context
import org.json.JSONObject

/**
 * Nạp nguyên văn kho dữ liệu Tử Vi, Xem tuổi & Lịch pháp cổ học
 * từ assets/tuvi_data.json và assets/tuvi_guide.json.
 * Hỗ trợ tách bạch hoàn toàn hai hệ chuẩn: Tân Biên (Vân Đằng Thái Thứ Lang) và Toàn Thư (Vũ Tài Lục dịch).
 */

enum class TuViSchool(val id: String, val shortLabel: String, val fullLabel: String) {
    TAN_BIEN(
        id = "tan_bien",
        shortLabel = "Tân Biên",
        fullLabel = "Tử Vi Đẩu Số Tân Biên (Vân Đằng Thái Thứ Lang, 1956)"
    ),
    TOAN_THU(
        id = "toan_thu",
        shortLabel = "Toàn Thư (Vũ Tài Lục)",
        fullLabel = "Tử Vi Đẩu Số Toàn Thư (Hi Di Trần Đoàn — Vũ Tài Lục dịch, 1972–1973)"
    )
}

data class TuViPalaceChartItem(
    val chiIdx: Int,
    val chi: String,
    val name: String,
    val isMenh: Boolean,
    val isThan: Boolean,
    val mainStars: List<String>,
    val subStars: List<String>,
    val bangTinhStars: List<String> = emptyList(),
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
    val luuNienHoaSummary: List<String>,
    val tuanLabel: String,
    val trietLabel: String,
    val cachCucList: List<String>,
    val palacesOrdered: List<TuViPalaceChartItem>,
    val schoolLabel: String,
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

        val canHop = data.optJSONObject("CAN_HOP")
        val canPartner = canHop?.optInt(canA.toString(), -1) ?: -1
        if (canPartner == canB) {
            out.add("Thiên Can: ${LunarCalendar.CAN[canA]} – ${LunarCalendar.CAN[canB]} Tương Hợp")
        } else if ((canA to canB) in setOf(0 to 6, 1 to 7, 2 to 8, 3 to 9) || (canB to canA) in setOf(0 to 6, 1 to 7, 2 to 8, 3 to 9)) {
            out.add("Thiên Can: ${LunarCalendar.CAN[canA]} – ${LunarCalendar.CAN[canB]} Tương Xung (cần dung hòa)")
        } else {
            out.add("Thiên Can: ${LunarCalendar.CAN[canA]} – ${LunarCalendar.CAN[canB]} Bình hòa")
        }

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

    private fun brightnessFullName(code: String): String = when (code) {
        "M" -> "Miếu"
        "V" -> "Vượng"
        "Đ" -> "Đắc"
        "B" -> "Bình"
        "H" -> "Hãm"
        else -> ""
    }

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
        val canDiff = kotlin.math.abs(canA - canB)
        val canXung = setOf(0 to 6, 1 to 7, 2 to 8, 3 to 9)
        when {
            canDiff == 5 -> {
                score += 1
                notes.add("Thiên Can: ${LunarCalendar.CAN[canA]} – ${LunarCalendar.CAN[canB]} tương hợp (+1)")
            }
            (canA to canB) in canXung || (canB to canA) in canXung -> {
                score -= 1
                notes.add("Thiên Can: ${LunarCalendar.CAN[canA]} – ${LunarCalendar.CAN[canB]} tương xung (-1)")
            }
            else -> notes.add("Thiên Can: ${LunarCalendar.CAN[canA]} – ${LunarCalendar.CAN[canB]} bình thường")
        }

        val chiA = LunarCalendar.chiIndex(yearA)
        val chiB = LunarCalendar.chiIndex(yearB)
        val tamHop = listOf(setOf(8, 0, 4), setOf(2, 6, 10), setOf(5, 9, 1), setOf(11, 3, 7))
        val lucHop = setOf(0 to 1, 2 to 11, 3 to 10, 4 to 9, 5 to 8, 6 to 7)
        val xung = setOf(0 to 6, 1 to 7, 2 to 8, 3 to 9, 4 to 10, 5 to 11)
        val lucHai = setOf(0 to 7, 1 to 6, 2 to 5, 3 to 4, 8 to 11, 9 to 10)
        when {
            (chiA to chiB) in lucHop || (chiB to chiA) in lucHop -> { score += 2; notes.add("Địa Chi: ${LunarCalendar.CHI[chiA]} – ${LunarCalendar.CHI[chiB]} Lục hợp (+2)") }
            tamHop.any { chiA in it && chiB in it } -> { score += 2; notes.add("Địa Chi: ${LunarCalendar.CHI[chiA]} – ${LunarCalendar.CHI[chiB]} Tam hợp (+2)") }
            (chiA to chiB) in xung || (chiB to chiA) in xung -> { score -= 2; notes.add("Địa Chi: ${LunarCalendar.CHI[chiA]} – ${LunarCalendar.CHI[chiB]} Lục Xung (-2)") }
            (chiA to chiB) in lucHai || (chiB to chiA) in lucHai -> { score -= 1; notes.add("Địa Chi: ${LunarCalendar.CHI[chiA]} – ${LunarCalendar.CHI[chiB]} Lục Hại (-1)") }
            else -> notes.add("Địa Chi: ${LunarCalendar.CHI[chiA]} – ${LunarCalendar.CHI[chiB]} bình hòa")
        }

        val kuaA = LunarCalendar.kuaNumber(yearA, isMaleA)
        val kuaB = LunarCalendar.kuaNumber(yearB, isMaleB)
        val kuaToDirIdx = mapOf(1 to 0, 8 to 1, 3 to 2, 4 to 3, 9 to 4, 2 to 5, 7 to 6, 6 to 7)
        val duTinh = kuaToDirIdx[kuaB]?.let { dirIdx ->
            loadData(context)?.optJSONObject("BAT_TRACH_TABLE")
                ?.optJSONArray(kuaA.toString())?.optString(dirIdx, "")
        }.orEmpty()
        val dongTu = setOf(1, 3, 4, 9)
        val sameGroup = (kuaA in dongTu) == (kuaB in dongTu)
        val duTinhDetail = if (duTinh.isNotEmpty()) guideEntryText(context, "DU_TINH_COMPAT_DETAIL", duTinh) else ""
        if (sameGroup) {
            score += 1
            val label = if (duTinh.isNotEmpty()) " — Du Tinh: $duTinh" else ""
            notes.add("Cung Phi Bát Trạch: Cùng nhóm trạch (+1)$label" + if (duTinhDetail.isNotEmpty()) " · $duTinhDetail" else "")
        } else {
            score -= 1
            val label = if (duTinh.isNotEmpty()) " — Du Tinh: $duTinh" else ""
            notes.add("Cung Phi Bát Trạch: Khác nhóm Đông/Tây Tứ Trạch (-1)$label" + if (duTinhDetail.isNotEmpty()) " · $duTinhDetail" else "")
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

    /**
     * Lập lá số Tử Vi đầy đủ 12 cung, 14 chính tinh (kèm Miếu/Vượng/Đắc/Bình/Hãm),
     * Lục Cát, Lục Sát (gồm Hỏa Tinh – Linh Tinh), Tuần Không – Triệt Lộ,
     * Vòng Thái Tuế, Vòng Bác Sĩ, Vòng Tràng Sinh, Thiên Mã, Đào Hoa, Hồng Loan, Thiên Hỷ,
     * Cô Thần, Quả Tú, Khốc, Hư, Long Trì, Phượng Các, Thiên/Nguyệt Đức, Tam Thai, Bát Tọa,
     * Ân Quang, Thiên Quý, Tứ Hóa bản mệnh & Tứ Hóa Lưu Niên, Cách cục nổi bật.
     */
    fun buildChart(
        context: Context,
        birthLunar: LunarDate,
        birthYearCanIdx: Int,
        birthYearChiIdx: Int,
        birthHourChiIdx: Int,
        isMale: Boolean,
        targetYear: Int,
        school: TuViSchool = TuViSchool.TAN_BIEN
    ): TuViChartResult? {
        val data = loadData(context) ?: return null
        val palaceNamesArr = data.optJSONArray("PALACE_NAMES") ?: return null
        val cucTable = data.optJSONArray("CUC_TABLE") ?: return null
        val cucInfoObj = data.optJSONObject("CUC_INFO") ?: return null
        val locArr = data.optJSONArray("LOC_TON_POS") ?: return null
        val thienQuanArr = data.optJSONArray("THIEN_QUAN_POS")
        val thienPhucArr = data.optJSONArray("THIEN_PHUC_POS")
        val thienTruArr = data.optJSONArray("THIEN_TRU_POS")
        val luuHaArr = data.optJSONArray("LUU_HA_POS")
        val brightnessObj = data.optJSONObject("MAIN_STAR_BRIGHTNESS")

        // Tách bạch hoàn toàn bảng Khôi/Việt và Tứ Hóa theo từng trường phái — không pha trộn
        val schoolObj = data.optJSONObject("SCHOOLS")?.optJSONObject(school.id)
        val khoiArr = schoolObj?.optJSONArray("KHOI_POS") ?: data.optJSONArray("KHOI_POS") ?: return null
        val vietArr = schoolObj?.optJSONArray("VIET_POS") ?: data.optJSONArray("VIET_POS") ?: return null
        val tuHoaArr = schoolObj?.optJSONArray("TU_HOA") ?: data.optJSONArray("TU_HOA") ?: return null
        val schoolLabel = schoolObj?.optString("label", school.fullLabel) ?: school.fullLabel
        val schoolNote = schoolObj?.optString("note", data.optString("_ghiChuHocThuat"))
            ?: data.optString("_ghiChuHocThuat")

        val menhPos = norm12(2 + (birthLunar.month - 1) - birthHourChiIdx)
        val thanPos = norm12(2 + (birthLunar.month - 1) + birthHourChiIdx)
        val cuc = cucTable.optJSONArray(birthYearCanIdx % 5)?.optInt(menhPos / 2, 2) ?: 2
        val cucName = cucInfoObj.optString(cuc.toString(), "$cuc Cục")
        val isYangYear = birthYearCanIdx % 2 == 0
        val yinYangGender = "${if (isYangYear) "Dương" else "Âm"} ${if (isMale) "Nam" else "Nữ"}"
        val dir = if ((isYangYear && isMale) || (!isYangYear && !isMale)) 1 else -1

        val names = Array(12) { "" }
        val mainsRaw = Array(12) { mutableListOf<String>() }
        val mainsDisplay = Array(12) { mutableListOf<String>() }
        val subs = Array(12) { mutableListOf<String>() }
        val bangs = Array(12) { mutableListOf<String>() }
        val trangSinhs = Array(12) { "" }
        val daiVans = Array(12) { "" }

        for (i in 0 until 12) {
            names[norm12(menhPos + i)] = palaceNamesArr.optString(i)
        }

        fun addMain(p: Int, s: String) {
            val pos = norm12(p)
            mainsRaw[pos].add(s)
            val bCode = brightnessObj?.optJSONArray(s)?.optString(pos, "").orEmpty()
            val bName = brightnessFullName(bCode)
            mainsDisplay[pos].add(if (bName.isNotEmpty()) "$s ($bName)" else s)
        }

        fun addSub(p: Int, s: String) = subs[norm12(p)].add(s)
        fun addBang(p: Int, s: String) = bangs[norm12(p)].add(s)

        // 14 chính tinh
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

        // Lục Cát & Văn tinh
        val taPhu = norm12(4 + (birthLunar.month - 1))
        val huuBat = norm12(10 - (birthLunar.month - 1))
        val vanXuong = norm12(10 - birthHourChiIdx)
        val vanKhuc = norm12(4 + birthHourChiIdx)
        addSub(taPhu, "Tả Phụ")
        addSub(huuBat, "Hữu Bật")
        addSub(vanXuong, "Văn Xương")
        addSub(vanKhuc, "Văn Khúc")
        addSub(khoiArr.optInt(birthYearCanIdx), "Thiên Khôi")
        addSub(vietArr.optInt(birthYearCanIdx), "Thiên Việt")

        // Tam Thai / Bát Tọa & Ân Quang / Thiên Quý
        addSub(taPhu + (birthLunar.day - 1), "Tam Thai")
        addSub(huuBat - (birthLunar.day - 1), "Bát Tọa")
        addSub(vanXuong + (birthLunar.day - 2), "Ân Quang")
        addSub(vanKhuc - (birthLunar.day - 2), "Thiên Quý")

        // Lộc Tồn & Lục Sát (Kình, Đà, Không, Kiếp, Hỏa, Linh)
        val loc = locArr.optInt(birthYearCanIdx)
        addSub(loc, "Lộc Tồn")
        addSub(loc + 1, "Kình Dương")
        addSub(loc - 1, "Đà La")
        addSub(11 - birthHourChiIdx, "Địa Không")
        addSub(11 + birthHourChiIdx, "Địa Kiếp")

        val hoaLinhStart = when (norm12(birthYearChiIdx)) {
            2, 6, 10 -> 1 to 3   // Dần, Ngọ, Tuất: Sửu, Mão
            8, 0, 4 -> 2 to 10   // Thân, Tý, Thìn: Dần, Tuất
            5, 9, 1 -> 3 to 10   // Tỵ, Dậu, Sửu: Mão, Tuất
            else -> 9 to 10      // Hợi, Mão, Mùi: Dậu, Tuất
        }
        addSub(hoaLinhStart.first + dir * birthHourChiIdx, "Hỏa Tinh")
        addSub(hoaLinhStart.second - dir * birthHourChiIdx, "Linh Tinh")

        // Tuần Không & Triệt Lộ
        val tuanA = norm12(birthYearChiIdx - birthYearCanIdx - 2)
        val tuanB = norm12(tuanA + 1)
        addSub(tuanA, "Tuần Không")
        addSub(tuanB, "Tuần Không")
        val tuanLabel = "${LunarCalendar.CHI[tuanA]} (${names[tuanA]}) – ${LunarCalendar.CHI[tuanB]} (${names[tuanB]})"

        val trietA = norm12(8 - (birthYearCanIdx % 5) * 2)
        val trietB = norm12(trietA + 1)
        addSub(trietA, "Triệt Lộ")
        addSub(trietB, "Triệt Lộ")
        val trietLabel = "${LunarCalendar.CHI[trietA]} (${names[trietA]}) – ${LunarCalendar.CHI[trietB]} (${names[trietB]})"

        // Vòng Thái Tuế (12 sao, luôn đi thuận từ chi năm sinh)
        val ttNames = listOf(
            "Thái Tuế", "Thiếu Dương", "Tang Môn", "Thiếu Âm",
            "Quan Phù", "Tử Phù", "Tuế Phá", "Long Đức",
            "Bạch Hổ", "Phúc Đức", "Điếu Khách", "Trực Phù"
        )
        for (i in ttNames.indices) {
            addBang(birthYearChiIdx + i, ttNames[i])
        }

        // Vòng Bác Sĩ (12 sao theo Lộc Tồn; Dương Nam/Âm Nữ thuận, Âm Nam/Dương Nữ nghịch)
        val bsNames = listOf(
            "Bác Sĩ", "Lực Sĩ", "Thanh Long", "Tiểu Hao",
            "Tướng Quân", "Tấu Thư", "Phi Liêm", "Hỷ Thần",
            "Bệnh Phù", "Đại Hao", "Phục Binh", "Quan Phủ"
        )
        for (i in bsNames.indices) {
            addBang(loc + dir * i, bsNames[i])
        }

        // Thiên Mã & Đào Hoa (theo tam hợp năm sinh)
        val (thienMaPos, daoHoaPos) = when (norm12(birthYearChiIdx)) {
            8, 0, 4 -> 2 to 9   // Thân, Tý, Thìn -> Mã Dần, Đào Dậu
            2, 6, 10 -> 8 to 3  // Dần, Ngọ, Tuất -> Mã Thân, Đào Mão
            5, 9, 1 -> 11 to 6  // Tỵ, Dậu, Sửu -> Mã Hợi, Đào Ngọ
            else -> 5 to 0      // Hợi, Mão, Mùi -> Mã Tỵ, Đào Tý
        }
        addSub(thienMaPos, "Thiên Mã")
        addSub(daoHoaPos, "Đào Hoa")

        // Hồng Loan / Thiên Hỷ
        val hongLoanPos = norm12(3 - birthYearChiIdx)
        addSub(hongLoanPos, "Hồng Loan")
        addSub(hongLoanPos + 6, "Thiên Hỷ")

        // Cô Thần / Quả Tú (theo tam hội phương)
        val (coThanPos, quaTuPos) = when (norm12(birthYearChiIdx)) {
            2, 3, 4 -> 5 to 1   // Dần, Mão, Thìn
            5, 6, 7 -> 8 to 4   // Tỵ, Ngọ, Mùi
            8, 9, 10 -> 11 to 7 // Thân, Dậu, Tuất
            else -> 2 to 10     // Hợi, Tý, Sửu
        }
        addBang(coThanPos, "Cô Thần")
        addBang(quaTuPos, "Quả Tú")

        // Khốc / Hư, Long Trì / Phượng Các, Thiên Đức / Nguyệt Đức
        addBang(6 - birthYearChiIdx, "Thiên Khốc")
        addBang(6 + birthYearChiIdx, "Thiên Hư")
        addBang(4 + birthYearChiIdx, "Long Trì")
        addBang(10 - birthYearChiIdx, "Phượng Các")
        addBang(9 + birthYearChiIdx, "Thiên Đức")
        addBang(5 + birthYearChiIdx, "Nguyệt Đức")

        // Quốc Ấn, Đường Phù, Lưu Niên Văn Tinh (theo Lộc Tồn)
        addBang(loc + 8, "Quốc Ấn")
        addBang(loc - 7, "Đường Phù")
        addBang(loc + 3, "Lưu Niên Văn Tinh")

        // Thiên Quan, Thiên Phúc, Thiên Trù, Lưu Hà (theo Can năm — bảng nguyên bản Tân Biên)
        thienQuanArr?.optInt(birthYearCanIdx, -1)?.takeIf { it >= 0 }?.let { addBang(it, "Thiên Quan") }
        thienPhucArr?.optInt(birthYearCanIdx, -1)?.takeIf { it >= 0 }?.let { addBang(it, "Thiên Phúc") }
        thienTruArr?.optInt(birthYearCanIdx, -1)?.takeIf { it >= 0 }?.let { addBang(it, "Thiên Trù") }
        luuHaArr?.optInt(birthYearCanIdx, -1)?.takeIf { it >= 0 }?.let { addBang(it, "Lưu Hà") }

        // Thiên Không, Giải Thần, Hoa Cái, Kiếp Sát, Phá Toái (theo Chi năm)
        addBang(birthYearChiIdx + 1, "Thiên Không")
        addBang(10 - birthYearChiIdx, "Giải Thần")
        val (hoaCaiPos, kiepSatPos) = when (norm12(birthYearChiIdx)) {
            8, 0, 4 -> 4 to 5   // Thân, Tý, Thìn -> Hoa Cái Thìn, Kiếp Sát Tỵ
            2, 6, 10 -> 10 to 11 // Dần, Ngọ, Tuất -> Hoa Cái Tuất, Kiếp Sát Hợi
            5, 9, 1 -> 1 to 2   // Tỵ, Dậu, Sửu -> Hoa Cái Sửu, Kiếp Sát Dần
            else -> 7 to 8      // Hợi, Mão, Mùi -> Hoa Cái Mùi, Kiếp Sát Thân
        }
        addBang(hoaCaiPos, "Hoa Cái")
        addBang(kiepSatPos, "Kiếp Sát")
        val phaToaiPos = when (norm12(birthYearChiIdx)) {
            0, 6, 3, 9 -> 5     // Tý, Ngọ, Mão, Dậu -> Tỵ
            2, 8, 5, 11 -> 9    // Dần, Thân, Tỵ, Hợi -> Dậu
            else -> 1           // Thìn, Tuất, Sửu, Mùi -> Sửu
        }
        addBang(phaToaiPos, "Phá Toái")

        // Thiên Hình, Thiên Diêu, Thiên Y, Thiên Giải, Địa Giải (theo tháng sinh âm lịch)
        val mOff = birthLunar.month - 1
        addBang(9 + mOff, "Thiên Hình")
        addBang(1 + mOff, "Thiên Diêu")
        addBang(1 + mOff, "Thiên Y")
        addBang(8 + mOff, "Thiên Giải")
        addBang(7 + mOff, "Địa Giải")

        // Thai Phụ, Phong Cáo (theo giờ sinh); Đầu Quân (theo Chi năm, tháng, giờ)
        addBang(6 + birthHourChiIdx, "Thai Phụ")
        addBang(2 + birthHourChiIdx, "Phong Cáo")
        addBang(birthYearChiIdx - mOff + birthHourChiIdx, "Đầu Quân")

        // Thiên Tài (từ Mệnh), Thiên Thọ (từ Thân)
        addBang(menhPos + birthYearChiIdx, "Thiên Tài")
        addBang(thanPos + birthYearChiIdx, "Thiên Thọ")

        // Cố định: Thiên Thương (Nô Bộc), Thiên Sứ (Tật Ách), Thiên La (Thìn), Địa Võng (Tuất)
        addBang(menhPos + 5, "Thiên Thương")
        addBang(menhPos + 7, "Thiên Sứ")
        addBang(4, "Thiên La")
        addBang(10, "Địa Võng")

        // Tứ Hóa Bản mệnh (theo trường phái đã chọn)
        val hoaLabels = listOf("Hóa Lộc", "Hóa Quyền", "Hóa Khoa", "Hóa Kỵ")
        val hoaRow = tuHoaArr.optJSONArray(birthYearCanIdx)
        val hoaSummary = mutableListOf<String>()
        if (hoaRow != null) {
            for (i in 0 until minOf(4, hoaRow.length())) {
                val starName = hoaRow.optString(i)
                val target = (0 until 12).firstOrNull { starName in mainsRaw[it] || starName in subs[it] || starName in bangs[it] }
                if (target != null) {
                    subs[target].add("${hoaLabels[i]} ($starName)")
                    hoaSummary.add("${hoaLabels[i]}: $starName tại ${names[target]} (${LunarCalendar.CHI[target]})")
                }
            }
        }

        // Tứ Hóa Lưu Niên theo can của targetYear (cùng trường phái)
        val lnCanIdx = LunarCalendar.canIndex(targetYear)
        val lnCanName = LunarCalendar.CAN[lnCanIdx]
        val lnHoaRow = tuHoaArr.optJSONArray(lnCanIdx)
        val luuNienHoaSummary = mutableListOf<String>()
        if (lnHoaRow != null) {
            for (i in 0 until minOf(4, lnHoaRow.length())) {
                val starName = lnHoaRow.optString(i)
                val target = (0 until 12).firstOrNull { starName in mainsRaw[it] || starName in subs[it] || starName in bangs[it] }
                if (target != null) {
                    luuNienHoaSummary.add("Lưu ${hoaLabels[i]} ($lnCanName): $starName tại ${names[target]} (${LunarCalendar.CHI[target]})")
                }
            }
        }

        // Vòng Tràng Sinh & Đại Vận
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

        // Tự động nhận diện Cách cục nổi bật theo tam phương tứ chính cung Mệnh
        val menhTamHop = setOf(menhPos, norm12(menhPos + 4), norm12(menhPos + 8), norm12(menhPos + 6))
        val tpMainStars = menhTamHop.flatMap { mainsRaw[it] }.toSet()
        val cachCucList = buildList {
            if (mainsRaw[menhPos].isEmpty()) add("Vô Chính Diệu")
            if (listOf("Tử Vi", "Thiên Phủ", "Vũ Khúc", "Thiên Tướng").count { it in tpMainStars } >= 3) {
                add("Tử Phủ Vũ Tướng")
            }
            if (listOf("Thất Sát", "Phá Quân", "Tham Lang").count { it in tpMainStars } >= 2) {
                add("Sát Phá Lang")
            }
            if (listOf("Thiên Cơ", "Thái Âm", "Thiên Đồng", "Thiên Lương").count { it in tpMainStars } >= 3) {
                add("Cơ Nguyệt Đồng Lương")
            }
            if ("Cự Môn" in tpMainStars && "Thái Dương" in tpMainStars) add("Cự Nhật")
            if ("Thái Dương" in tpMainStars && "Thái Âm" in tpMainStars) add("Nhật Nguyệt")
            if ("Thiên Phủ" in tpMainStars && "Thiên Tướng" in tpMainStars) add("Phủ Tướng Triều Viên")
        }

        val ordered = (0 until 12).map { i ->
            val p = norm12(menhPos + i)
            TuViPalaceChartItem(
                chiIdx = p,
                chi = LunarCalendar.CHI[p],
                name = names[p],
                isMenh = p == menhPos,
                isThan = p == thanPos,
                mainStars = mainsDisplay[p].toList(),
                subStars = subs[p].toList(),
                bangTinhStars = bangs[p].toList(),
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
            luuNienHoaSummary = luuNienHoaSummary,
            tuanLabel = tuanLabel,
            trietLabel = trietLabel,
            cachCucList = cachCucList,
            palacesOrdered = ordered,
            schoolLabel = schoolLabel,
            schoolNote = schoolNote
        )
    }
}
