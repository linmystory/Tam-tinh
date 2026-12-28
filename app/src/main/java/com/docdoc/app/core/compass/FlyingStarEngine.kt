package com.docdoc.app

/**
 * Bộ tính Huyền Không Phi Tinh cổ điển theo Thẩm Thị Huyền Không Học (Tam Nguyên Cửu Vận).
 * - Tính Vận (1..9, chu kỳ 20 năm/vận) từ năm xây dựng / nhập trạch dương lịch (1800–2199).
 * - Áp dụng quỹ đạo Lượng Thiên Xích (Lạc Thư): Trung(5) -> Càn(6) -> Đoài(7) -> Cấn(8)
 *   -> Ly(9) -> Khảm(1) -> Khôn(2) -> Chấn(3) -> Tốn(4).
 * - Phân Âm/Dương 24 sơn theo Tam Nguyên Long (Địa/Thiên/Nhân), xử lý quy tắc Ngũ nhập trung cung.
 * - Xuất đầy đủ Tinh bàn 9 cung (Vận tinh, Sơn tinh, Hướng tinh) và nhận diện cục diện chính.
 */
object FlyingStarEngine {

    /** Thứ tự bay chuẩn của Lạc Thư (Lượng Thiên Xích). */
    private val FLIGHT_ORDER = intArrayOf(5, 6, 7, 8, 9, 1, 2, 3, 4)

    /** Bố cục lưới 3x3 hiển thị theo phong thủy truyền thống (Nam trên, Bắc dưới, Đông trái, Tây phải). */
    val GRID_LAYOUT = listOf(
        listOf(4, 9, 2), // Đông Nam (Tốn), Nam (Ly), Tây Nam (Khôn)
        listOf(3, 5, 7), // Đông (Chấn), Trung cung, Tây (Đoài)
        listOf(8, 1, 6)  // Đông Bắc (Cấn), Bắc (Khảm), Tây Bắc (Càn)
    )

    data class MountainMeta(
        val name: String,
        val palace: Int,       // 1..9 (trừ 5)
        val nguyenLong: String, // "Địa", "Thiên", "Nhân"
        val isYang: Boolean
    )

    data class PalaceStars(
        val palace: Int,
        val palaceName: String,
        val dirName: String,
        val vanStar: Int,
        val sonStar: Int,
        val huongStar: Int
    )

    data class FlyingStarChart(
        val buildYear: Int,
        val period: Int,
        val periodStart: Int,
        val periodEnd: Int,
        val sittingMountain: String,
        val facingMountain: String,
        val sittingMeta: MountainMeta,
        val facingMeta: MountainMeta,
        val sonCenter: Int,
        val huongCenter: Int,
        val sonFlyYang: Boolean,
        val huongFlyYang: Boolean,
        val palaces: Map<Int, PalaceStars>,
        val patternName: String,
        val patternSummary: String,
        val currentPeriodNote: String
    )

    private val PALACE_NAMES = mapOf(
        1 to "Khảm",
        2 to "Khôn",
        3 to "Chấn",
        4 to "Tốn",
        5 to "Trung",
        6 to "Càn",
        7 to "Đoài",
        8 to "Cấn",
        9 to "Ly"
    )

    private val PALACE_DIRS = mapOf(
        1 to "Bắc",
        2 to "Tây Nam",
        3 to "Đông",
        4 to "Đông Nam",
        5 to "Trung cung",
        6 to "Tây Bắc",
        7 to "Tây",
        8 to "Đông Bắc",
        9 to "Nam"
    )

    /** Bảng ánh xạ từ chỉ số hướng (0..7 trong CompassDirections) sang số cung Lạc Thư. */
    fun dirIndexToPalace(dirIndex: Int): Int = when (((dirIndex % 8) + 8) % 8) {
        0 -> 1 // Bắc -> Khảm
        1 -> 8 // Đông Bắc -> Cấn
        2 -> 3 // Đông -> Chấn
        3 -> 4 // Đông Nam -> Tốn
        4 -> 9 // Nam -> Ly
        5 -> 2 // Tây Nam -> Khôn
        6 -> 7 // Tây -> Đoài
        else -> 6 // Tây Bắc -> Càn
    }

    /**
     * Bảng 24 sơn theo đúng Tam Nguyên Long & Âm/Dương trong Thẩm Thị Huyền Không Học:
     * - Tứ Chính (1 Khảm, 3 Chấn, 9 Ly, 7 Đoài): Địa = Dương (+), Thiên/Nhân = Âm (−)
     * - Tứ Duy (8 Cấn, 4 Tốn, 2 Khôn, 6 Càn): Địa = Âm (−), Thiên/Nhân = Dương (+)
     */
    private val MOUNTAIN_META: Map<String, MountainMeta> = mapOf(
        // Khảm (1 - Bắc): Nhâm - Tý - Quý
        "Nhâm" to MountainMeta("Nhâm", 1, "Địa", true),
        "Tý"   to MountainMeta("Tý",   1, "Thiên", false),
        "Quý"  to MountainMeta("Quý",  1, "Nhân", false),
        // Cấn (8 - Đông Bắc): Sửu - Cấn - Dần
        "Sửu"  to MountainMeta("Sửu",  8, "Địa", false),
        "Cấn"  to MountainMeta("Cấn",  8, "Thiên", true),
        "Dần"  to MountainMeta("Dần",  8, "Nhân", true),
        // Chấn (3 - Đông): Giáp - Mão - Ất
        "Giáp" to MountainMeta("Giáp", 3, "Địa", true),
        "Mão"  to MountainMeta("Mão",  3, "Thiên", false),
        "Ất"   to MountainMeta("Ất",   3, "Nhân", false),
        // Tốn (4 - Đông Nam): Thìn - Tốn - Tỵ
        "Thìn" to MountainMeta("Thìn", 4, "Địa", false),
        "Tốn"  to MountainMeta("Tốn",  4, "Thiên", true),
        "Tỵ"   to MountainMeta("Tỵ",   4, "Nhân", true),
        // Ly (9 - Nam): Bính - Ngọ - Đinh
        "Bính" to MountainMeta("Bính", 9, "Địa", true),
        "Ngọ"  to MountainMeta("Ngọ",  9, "Thiên", false),
        "Đinh" to MountainMeta("Đinh", 9, "Nhân", false),
        // Khôn (2 - Tây Nam): Mùi - Khôn - Thân
        "Mùi"  to MountainMeta("Mùi",  2, "Địa", false),
        "Khôn" to MountainMeta("Khôn", 2, "Thiên", true),
        "Thân" to MountainMeta("Thân", 2, "Nhân", true),
        // Đoài (7 - Tây): Canh - Dậu - Tân
        "Canh" to MountainMeta("Canh", 7, "Địa", true),
        "Dậu"  to MountainMeta("Dậu",  7, "Thiên", false),
        "Tân"  to MountainMeta("Tân",  7, "Nhân", false),
        // Càn (6 - Tây Bắc): Tuất - Càn - Hợi
        "Tuất" to MountainMeta("Tuất", 6, "Địa", false),
        "Càn"  to MountainMeta("Càn",  6, "Thiên", true),
        "Hợi"  to MountainMeta("Hợi",  6, "Nhân", true)
    )

    fun periodOfYear(year: Int): Triple<Int, Int, Int> {
        val diff = year - 1864
        val idx = ((kotlin.math.floor(diff / 20.0).toInt() % 9) + 9) % 9
        val period = idx + 1
        val start = 1864 + kotlin.math.floor(diff / 20.0).toInt() * 20
        val end = start + 19
        return Triple(period, start, end)
    }

    fun starName(star: Int): String = when (star) {
        1 -> "Nhất Bạch (Thủy)"
        2 -> "Nhị Hắc (Thổ)"
        3 -> "Tam Bích (Mộc)"
        4 -> "Tứ Lục (Mộc)"
        5 -> "Ngũ Hoàng (Thổ)"
        6 -> "Lục Bạch (Kim)"
        7 -> "Thất Xích (Kim)"
        8 -> "Bát Bạch (Thổ)"
        9 -> "Cửu Tử (Hỏa)"
        else -> star.toString()
    }

    fun starRoleInPeriod(star: Int, activePeriod: Int = 9): String {
        if (star == activePeriod) return "Đương vận (vượng khí nhất)"
        val next = (activePeriod % 9) + 1
        val next2 = ((activePeriod + 1) % 9) + 1
        val prev = ((activePeriod + 7) % 9) + 1
        return when (star) {
            next -> "Sinh khí (đắc khí tương lai gần)"
            next2 -> "Tiến khí (khí đang lên)"
            prev -> "Thoái khí (đã qua đỉnh vận)"
            else -> "Suy/Tử khí (cần tiết chế, hóa giải)"
        }
    }

    private fun fly(centerStar: Int, isYang: Boolean): Map<Int, Int> {
        val result = mutableMapOf<Int, Int>()
        for (k in 0 until 9) {
            val palace = FLIGHT_ORDER[k]
            val star = if (isYang) {
                ((centerStar - 1 + k) % 9) + 1
            } else {
                (((centerStar - 1 - k) % 9) + 9) % 9 + 1
            }
            result[palace] = star
        }
        return result
    }

    /** Tính chiều bay thuận/nghịch cho Sơn tinh hoặc Hướng tinh (bao gồm quy tắc Ngũ nhập trung cung). */
    private fun flightPolarity(centerStar: Int, baseMeta: MountainMeta): Boolean {
        if (centerStar != 5) {
            val samePalace = MOUNTAIN_META.values.firstOrNull {
                it.palace == centerStar && it.nguyenLong == baseMeta.nguyenLong
            }
            return samePalace?.isYang ?: baseMeta.isYang
        }
        // Ngũ nhập trung cung: mượn cực tính của chính sơn tọa/hướng (theo Lạc Thư nguyên bàn)
        return baseMeta.isYang
    }

    fun buildChart(buildYear: Int, facingAzimuthDeg: Int, currentPeriod: Int = 9): FlyingStarChart? {
        val (period, pStart, pEnd) = periodOfYear(buildYear)
        val facingMountain = CompassDirections.mountainOf(facingAzimuthDeg)
        val sittingMountain = CompassDirections.mountainOf(CompassDirections.toaDegOf(facingAzimuthDeg))
        val facingMeta = MOUNTAIN_META[facingMountain] ?: return null
        val sittingMeta = MOUNTAIN_META[sittingMountain] ?: return null

        val vanMap = fly(period, isYang = true)
        val sonCenter = vanMap[sittingMeta.palace] ?: period
        val huongCenter = vanMap[facingMeta.palace] ?: period

        val sonYang = flightPolarity(sonCenter, sittingMeta)
        val huongYang = flightPolarity(huongCenter, facingMeta)

        val sonMap = fly(sonCenter, sonYang)
        val huongMap = fly(huongCenter, huongYang)

        val palaces = mutableMapOf<Int, PalaceStars>()
        for (p in 1..9) {
            palaces[p] = PalaceStars(
                palace = p,
                palaceName = PALACE_NAMES[p] ?: "",
                dirName = PALACE_DIRS[p] ?: "",
                vanStar = vanMap[p] ?: 5,
                sonStar = sonMap[p] ?: 5,
                huongStar = huongMap[p] ?: 5
            )
        }

        val sitPalace = palaces[sittingMeta.palace] ?: return null
        val facPalace = palaces[facingMeta.palace] ?: return null

        val (patternName, patternSummary) = when {
            facPalace.sonStar == period && facPalace.huongStar == period ->
                "Song Tinh Hội Hướng" to "Cả sao Sơn và sao Hướng đương vận ($period) cùng hội ở cung Hướng (${facingMeta.name}). Rất thuận tài lộc nếu phía trước thoáng đãng, có minh đường hoặc thủy."
            sitPalace.sonStar == period && sitPalace.huongStar == period ->
                "Song Tinh Hội Tọa" to "Cả sao Sơn và sao Hướng đương vận ($period) cùng hội ở cung Tọa (${sittingMeta.name}). Lợi nhân đinh, sức khỏe; phía sau cần điểm tựa vững."
            sitPalace.sonStar == period && facPalace.huongStar == period ->
                "Vượng Sơn Vượng Hướng" to "Cục diện đẹp bậc nhất của Vận $period: sao Sơn đương vận đóng đúng Tọa, sao Hướng đương vận đóng đúng Hướng — đắc cả nhân đinh lẫn tài lộc."
            sitPalace.huongStar == period && facPalace.sonStar == period ->
                "Thượng Sơn Hạ Thủy" to "Sao đương vận đảo vị (Hướng tinh ra sau Tọa, Sơn tinh ra trước Hướng). Dễ hao tài hoặc kém vượng nhân đinh nếu hình thế trước/sau không hợp."
            else ->
                "Cách cục phối tinh thông thường" to "Sao đương vận $period phân bố tại các cung khác nhau; nên xét kỹ cặp Sơn/Hướng tinh ở cửa chính, phòng ngủ và bếp."
        }

        val currentNote = if (period == currentPeriod) {
            "Nhà xây trong Vận $period hiện hành ($pStart–$pEnd): sao số $period là đương vận."
        } else {
            "Nhà xây ở Vận $period ($pStart–$pEnd), hiện tại đang ở Vận $currentPeriod (2024–2043): cần lưu ý sao số $currentPeriod (${starName(currentPeriod)}) và sao số $period có thể đã chuyển sang thoái khí."
        }

        return FlyingStarChart(
            buildYear = buildYear,
            period = period,
            periodStart = pStart,
            periodEnd = pEnd,
            sittingMountain = sittingMountain,
            facingMountain = facingMountain,
            sittingMeta = sittingMeta,
            facingMeta = facingMeta,
            sonCenter = sonCenter,
            huongCenter = huongCenter,
            sonFlyYang = sonYang,
            huongFlyYang = huongYang,
            palaces = palaces,
            patternName = patternName,
            patternSummary = patternSummary,
            currentPeriodNote = currentNote
        )
    }

    /** Nhận diện nhanh cặp sao đáng chú ý (đương vận, cát tinh hoặc tổ hợp cần lưu ý). */
    fun pairComment(son: Int, huong: Int): String {
        val pair = setOf(son, huong)
        return when {
            pair == setOf(2, 5) -> "Nhị Ngũ giao gia — cần lưu ý sức khỏe, giữ tĩnh, tránh động thổ."
            pair == setOf(3, 7) -> "Tam Thất giao chiến — dễ phát sinh tranh chấp, hao hụt."
            pair == setOf(1, 4) -> "Nhất Tứ đồng cung — lợi học hành, văn chương, thi cử."
            pair == setOf(1, 6) -> "Nhất Lục đồng cung — lợi công danh, quý nhân trợ lực."
            pair == setOf(8, 9) -> "Bát Cửu tương phùng — cát khí về điền sản, hỷ sự."
            pair == setOf(1, 9) -> "Nhất Cửu hợp thập — thủy hỏa ký tế, thuận hòa."
            else -> ""
        }
    }

    /**
     * Phân loại trạng thái khí của sao theo Vận hiện tại (Tam Nguyên Cửu Vận).
     * - Đương vận (Vượng khí): star == period
     * - Sinh khí (vận kế tiếp): (period % 9) + 1
     * - Thoái khí (vừa qua 1 vận): ((period - 2 + 9) % 9) + 1
     * - Sát / Tử khí: các sao xa hơn theo vòng Lượng Thiên Xích
     */
    fun starQiState(star: Int, period: Int): String {
        val s = ((star - 1) % 9 + 9) % 9 + 1
        val p = ((period - 1) % 9 + 9) % 9 + 1
        if (s == p) return "Vượng khí (đương vận)"
        val ahead = (s - p + 9) % 9
        return when (ahead) {
            1, 2 -> "Sinh khí (tương lai)"
            8 -> "Thoái khí (vừa qua)"
            7, 6, 5 -> "Sát khí (suy)"
            else -> "Tử khí (cũ)"
        }
    }

    /**
     * Lưu Niên Phi Tinh nhập trung cung theo năm dương lịch (chuẩn Tam Nguyên Cửu Vận).
     * Kiểm chứng: 2023 -> 4 (Tứ Lục), 2024 -> 3 (Tam Bích), 2025 -> 2 (Nhị Hắc), 2026 -> 1 (Nhất Bạch).
     */
    fun annualCenterStar(year: Int): Int {
        val mod = (year - 1864) % 9
        val normalized = (mod + 9) % 9
        return ((1 - normalized - 1) % 9 + 9) % 9 + 1
    }

    /** Tinh bàn Lưu Niên 9 cung (bay thuận từ sao năm nhập trung cung). */
    fun flyYearMap(year: Int): Map<Int, Int> = fly(annualCenterStar(year), isYang = true)

    /**
     * Lưu Nguyệt Phi Tinh nhập trung cung theo Địa Chi năm (0=Tý..11=Hợi) và tháng tiết khí (1=Dần..12=Sửu).
     * - Tý/Ngọ/Mão/Dậu (0,6,3,9): tháng Giêng (Dần) = 8 Bát Bạch
     * - Thìn/Tuất/Sửu/Mùi (4,10,1,7): tháng Giêng (Dần) = 5 Ngũ Hoàng
     * - Dần/Thân/Tỵ/Hợi (2,8,5,11): tháng Giêng (Dần) = 2 Nhị Hắc
     * Các tháng tiếp theo giảm 1 (xoay vòng 1..9).
     */
    fun monthlyCenterStar(yearBranchIdx0To11: Int, solarMonth1To12: Int): Int {
        val b = ((yearBranchIdx0To11 % 12) + 12) % 12
        val m = ((solarMonth1To12 - 1) % 12 + 12) % 12 + 1
        val start = when (b % 3) {
            0 -> 8 // Tý (0), Mão (3), Ngọ (6), Dậu (9)
            1 -> 5 // Sửu (1), Thìn (4), Mùi (7), Tuất (10)
            else -> 2 // Dần (2), Tỵ (5), Thân (8), Hợi (11)
        }
        return ((start - (m - 1) - 1) % 9 + 9) % 9 + 1
    }

    /** Tinh bàn Lưu Nguyệt 9 cung (bay thuận từ sao tháng nhập trung cung). */
    fun flyMonthMap(yearBranchIdx0To11: Int, solarMonth1To12: Int): Map<Int, Int> =
        fly(monthlyCenterStar(yearBranchIdx0To11, solarMonth1To12), isYang = true)
}
