package com.docdoc.app

import android.content.Context
import org.json.JSONObject
import java.time.YearMonth

/**
 * Dữ liệu chuẩn trích lập từ Khâm định Hiệp kỷ biện phương thư (Tập 1 & 2, NXB Mũi Cà Mau 1998)
 * nạp từ assets/hiep_ky_almanac.json, tách bạch rõ ràng giữa hệ thống chính thống Hiệp kỷ
 * và các ngày kỵ dân gian / Ngọc Hạp Ký (theo tinh thần Quyển 36 - Biện ngụy).
 */
data class HiepKyThanSatMeta(
    val name: String,
    val type: String,   // "cat" | "hung"
    val source: String, // "Hiệp kỷ chính thống" | "Dân gian / Ngọc Hạp Ký"
    val desc: String
)

data class HiepKyDungSuRule(
    val id: String,
    val label: String,
    val nghi: List<String>,
    val ki: List<String>,
    val note: String
)

data class HiepKyHyThanInfo(
    val direction: String,
    val hour: String,
    val source: String
)

data class HiepKyAlmanacData(
    val metaTitle: String,
    val metaNote: String,
    val hyThanByCan: Map<String, HiepKyHyThanInfo>,
    val cheSatRules: List<String>,
    val bienNguyNotes: Map<String, String>,
    val thanSatMeta: Map<String, HiepKyThanSatMeta>,
    val dungSuRules: List<HiepKyDungSuRule>
)

object HiepKyAssets {
    @Volatile
    private var cached: HiepKyAlmanacData? = null

    fun load(context: Context): HiepKyAlmanacData {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val jsonText = context.assets.open("hiep_ky_almanac.json")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            val parsed = parse(jsonText)
            cached = parsed
            return parsed
        }
    }

    fun parse(jsonText: String): HiepKyAlmanacData {
        val root = JSONObject(jsonText)
        val metaObj = root.optJSONObject("meta") ?: JSONObject()
        val metaTitle = metaObj.optString("title", "Khâm định Hiệp kỷ biện phương thư")
        val metaNote = metaObj.optString("note", "")

        val hyMap = linkedMapOf<String, HiepKyHyThanInfo>()
        val hyObj = root.optJSONObject("hy_than_by_can")
        if (hyObj != null) {
            val keys = hyObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = hyObj.optJSONObject(k) ?: continue
                hyMap[k] = HiepKyHyThanInfo(
                    direction = o.optString("direction", ""),
                    hour = o.optString("hour", ""),
                    source = o.optString("source", "")
                )
            }
        }

        val cheSat = mutableListOf<String>()
        val cheArr = root.optJSONArray("che_sat_rules")
        if (cheArr != null) {
            for (i in 0 until cheArr.length()) {
                val s = cheArr.optString(i, "")
                if (s.isNotBlank()) cheSat.add(s)
            }
        }

        val bnMap = linkedMapOf<String, String>()
        val bnObj = root.optJSONObject("bien_nguy_notes")
        if (bnObj != null) {
            val keys = bnObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                bnMap[k] = bnObj.optString(k, "")
            }
        }

        val tsMap = linkedMapOf<String, HiepKyThanSatMeta>()
        val tsObj = root.optJSONObject("than_sat_meta")
        if (tsObj != null) {
            val keys = tsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = tsObj.optJSONObject(k) ?: continue
                tsMap[k] = HiepKyThanSatMeta(
                    name = k,
                    type = o.optString("type", "hung"),
                    source = o.optString("source", "Hiệp kỷ chính thống"),
                    desc = o.optString("desc", "")
                )
            }
        }

        val dsList = mutableListOf<HiepKyDungSuRule>()
        val dsArr = root.optJSONArray("dung_su")
        if (dsArr != null) {
            for (i in 0 until dsArr.length()) {
                val o = dsArr.optJSONObject(i) ?: continue
                val nghi = mutableListOf<String>()
                o.optJSONArray("nghi")?.let { a ->
                    for (j in 0 until a.length()) {
                        val s = a.optString(j, "")
                        if (s.isNotBlank()) nghi.add(s)
                    }
                }
                val ki = mutableListOf<String>()
                o.optJSONArray("ki")?.let { a ->
                    for (j in 0 until a.length()) {
                        val s = a.optString(j, "")
                        if (s.isNotBlank()) ki.add(s)
                    }
                }
                dsList.add(
                    HiepKyDungSuRule(
                        id = o.optString("id", ""),
                        label = o.optString("label", ""),
                        nghi = nghi,
                        ki = ki,
                        note = o.optString("note", "")
                    )
                )
            }
        }

        return HiepKyAlmanacData(
            metaTitle = metaTitle,
            metaNote = metaNote,
            hyThanByCan = hyMap,
            cheSatRules = cheSat,
            bienNguyNotes = bnMap,
            thanSatMeta = tsMap,
            dungSuRules = dsList
        )
    }
}

data class DungSuEvaluation(
    val rule: HiepKyDungSuRule,
    val level: String, // "CAT" | "TRUNG" | "HUNG"
    val levelLabel: String,
    val matchedNghi: List<String>,
    val matchedKi: List<String>,
    val matchedDirectMajorKi: List<String>,
    val cheSatNote: String?,
    val ageRelationLine: String?,
    val hyThan: HiepKyHyThanInfo?,
    val score: Int
)

private val MAJOR_CHE_SAT_STARS = setOf(
    "Thiên Đức", "Nguyệt Đức", "Thiên Đức Hợp", "Nguyệt Đức Hợp", "Thiên Xá"
)

private val DIRECT_MAJOR_KI = setOf(
    "Nguyệt Phá", "Thổ Phủ", "Vãng Vong", "Huyết Kỵ"
)

private val CHI_LUC_HOP = mapOf(
    0 to 1, 1 to 0,   // Tý - Sửu
    2 to 11, 11 to 2, // Dần - Hợi
    3 to 10, 10 to 3, // Mão - Tuất
    4 to 9, 9 to 4,   // Thìn - Dậu
    5 to 8, 8 to 5,   // Tỵ - Thân
    6 to 7, 7 to 6    // Ngọ - Mùi
)

private val MAJOR_LIFE_TASK_IDS = setOf(
    "cuoi_hoi", "ket_moi", "dong_tho", "cat_xa", "nhap_trach"
)

fun formatHiepKyTokenForDisplay(token: String): String {
    return when {
        token.startsWith("Can:") -> "ngày can ${token.removePrefix("Can:").trim()}"
        token.startsWith("Chi:") -> "ngày chi ${token.removePrefix("Chi:").trim()}"
        token.startsWith("Trực:") -> "Trực ${token.removePrefix("Trực:").trim()}"
        else -> token.trim()
    }
}

private fun tokenMatchesDay(token: String, day: DayAlmanacInfo, cleanSpirits: Set<String>): Boolean {
    return when {
        token.startsWith("Can:") -> LunarCalendar.CAN[day.dayCanIdx] == token.removePrefix("Can:").trim()
        token.startsWith("Chi:") -> LunarCalendar.CHI[day.dayChiIdx] == token.removePrefix("Chi:").trim()
        token.startsWith("Trực:") -> day.trucName == token.removePrefix("Trực:").trim()
        else -> token.trim() in cleanSpirits
    }
}

fun HiepKyAlmanacData.formatThanSatWithSource(names: List<String>): String {
    if (names.isEmpty()) return ""
    return names.joinToString(", ") { raw ->
        val clean = raw.substringBefore(" (").trim()
        val meta = thanSatMeta[clean]
        val tag = when {
            meta == null -> ""
            meta.source.contains("Dân gian", ignoreCase = true) -> " [Dân gian/NHK]"
            else -> " [Hiệp kỷ]"
        }
        "$raw$tag"
    }
}

fun HiepKyAlmanacData.evaluateDungSu(
    rule: HiepKyDungSuRule,
    day: DayAlmanacInfo,
    ownerBirthLunarYear: Int? = null
): DungSuEvaluation {
    val cleanSpirits = (day.catThan + day.hungThan)
        .map { it.substringBefore(" (").trim() }
        .toSet()

    val matchedNghi = rule.nghi.filter { tokenMatchesDay(it, day, cleanSpirits) }
    val matchedKi = rule.ki.filter { tokenMatchesDay(it, day, cleanSpirits) }
    val matchedDirectMajorKi = matchedKi.filter { it in DIRECT_MAJOR_KI }
    val hasMajorCheSat = cleanSpirits.any { it in MAJOR_CHE_SAT_STARS }

    val cheSatNote = if (matchedKi.isNotEmpty() && hasMajorCheSat) {
        if (matchedDirectMajorKi.isNotEmpty()) {
            "Có cát thần lớn (${cleanSpirits.filter { it in MAJOR_CHE_SAT_STARS }.joinToString(", ")}) nhưng vẫn phạm đại kỵ trực tiếp (${matchedDirectMajorKi.joinToString(", ")}) nên vẫn cần tránh."
        } else {
            "Có cát thần lớn (${cleanSpirits.filter { it in MAJOR_CHE_SAT_STARS }.joinToString(", ")}) chế giảm hung lực của các thần kỵ thứ yếu."
        }
    } else null

    val level: String
    val levelLabel: String
    when {
        matchedDirectMajorKi.isNotEmpty() -> {
            level = "HUNG"
            levelLabel = "Không nên / Đại kỵ"
        }
        matchedKi.isNotEmpty() && hasMajorCheSat -> {
            level = "TRUNG"
            levelLabel = "Cân nhắc (Có chế hóa)"
        }
        matchedKi.isNotEmpty() && matchedNghi.size <= matchedKi.size -> {
            level = "HUNG"
            levelLabel = "Không nên / Kỵ"
        }
        matchedKi.isNotEmpty() -> {
            level = "TRUNG"
            levelLabel = "Cân nhắc (Cát hung đan xen)"
        }
        matchedNghi.isNotEmpty() -> {
            level = "CAT"
            levelLabel = "Nên dùng (Cát)"
        }
        else -> {
            level = "TRUNG"
            levelLabel = "Bình thường"
        }
    }

    var score = matchedNghi.size * 2 - matchedKi.size * 3 - matchedDirectMajorKi.size * 6
    if (hasMajorCheSat) score += 2

    val ageRelationLine = ownerBirthLunarYear?.let { by ->
        val ownerChiIdx = ((by - 4) % 12 + 12) % 12
        val ownerCanChi = LunarCalendar.canChiYear(by)
        val relation = when {
            (day.dayChiIdx + 6) % 12 == ownerChiIdx -> {
                score -= 4
                "LỤC XUNG với tuổi $ownerCanChi (nên tránh)"
            }
            day.dayChiIdx == CHI_LUC_HOP[ownerChiIdx] -> {
                score += 2
                "LỤC HỢP với tuổi $ownerCanChi (tốt)"
            }
            day.dayChiIdx != ownerChiIdx && (day.dayChiIdx % 4 == ownerChiIdx % 4) -> {
                score += 2
                "TAM HỢP với tuổi $ownerCanChi (tốt)"
            }
            else -> "Bình hòa với tuổi $ownerCanChi"
        }
        val extra = if (rule.id in MAJOR_LIFE_TASK_IDS) {
            val tm = LunarCalendar.tuoiMu(by, day.lunar.year)
            val kl = LunarCalendar.checkKimLau(tm) ?: "Không phạm"
            val ho = LunarCalendar.checkHoangOc(tm)
            val tt = if (LunarCalendar.isTamTai(by, day.lunar.year)) "Phạm Tam Tai" else "Không phạm"
            " · Năm ${LunarCalendar.canChiYear(day.lunar.year)} (tuổi mụ $tm): Kim Lâu: $kl, Hoang Ốc: $ho, Tam Tai: $tt"
        } else ""
        "Đối chiếu tuổi gia chủ: $relation$extra"
    }

    val hyThan = hyThanByCan[LunarCalendar.CAN[day.dayCanIdx]]

    return DungSuEvaluation(
        rule = rule,
        level = level,
        levelLabel = levelLabel,
        matchedNghi = matchedNghi,
        matchedKi = matchedKi,
        matchedDirectMajorKi = matchedDirectMajorKi,
        cheSatNote = cheSatNote,
        ageRelationLine = ageRelationLine,
        hyThan = hyThan,
        score = score
    )
}

data class GoodDayCandidate(
    val solarDay: Int,
    val solarMonth: Int,
    val solarYear: Int,
    val info: DayAlmanacInfo,
    val eval: DungSuEvaluation
)

fun HiepKyAlmanacData.findGoodDaysInMonth(
    rule: HiepKyDungSuRule,
    solarMonth: Int,
    solarYear: Int,
    ownerBirthLunarYear: Int? = null
): List<GoodDayCandidate> {
    val maxDay = YearMonth.of(solarYear, solarMonth).lengthOfMonth()
    val results = mutableListOf<GoodDayCandidate>()
    for (d in 1..maxDay) {
        val info = LunarCalendar.evaluateDay(d, solarMonth, solarYear, 0)
        val eval = evaluateDungSu(rule, info, ownerBirthLunarYear)
        if (eval.level != "HUNG") {
            results.add(GoodDayCandidate(d, solarMonth, solarYear, info, eval))
        }
    }
    return results.sortedWith(compareByDescending<GoodDayCandidate> { it.eval.score }.thenBy { it.solarDay })
}
