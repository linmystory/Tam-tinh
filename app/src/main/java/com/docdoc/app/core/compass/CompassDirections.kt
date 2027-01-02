package com.docdoc.app

import android.hardware.GeomagneticField
import kotlin.math.roundToInt

data class CompassDirectionInfo(
    val index: Int,
    val name: String,
    val trigram: String,
    val element: String,
    val centerDeg: Int
)

data class PhanKimInfo(
    val index120: Int,
    val mountain: String,
    val stem: String,
    val label: String,
    val status: String,
    val isGood: Boolean,
    val advice: String
)

data class ThreeNeedlesInfo(
    val diaBan: String,
    val nhanBan: String,
    val thienBan: String
)

/**
 * Quy đổi góc phương vị sang 8 hướng chính, 24 sơn hướng, Tam châm và 120 Phân Kim cổ điển.
 * Chuẩn hóa theo La Kinh Thấu Giải (Vương Đạo Hanh, 1823).
 */
object CompassDirections {
    val EIGHT_DIRECTIONS = listOf(
        CompassDirectionInfo(0, "Bắc", "Khảm", "Thủy", 0),
        CompassDirectionInfo(1, "Đông Bắc", "Cấn", "Thổ", 45),
        CompassDirectionInfo(2, "Đông", "Chấn", "Mộc", 90),
        CompassDirectionInfo(3, "Đông Nam", "Tốn", "Mộc", 135),
        CompassDirectionInfo(4, "Nam", "Ly", "Hỏa", 180),
        CompassDirectionInfo(5, "Tây Nam", "Khôn", "Thổ", 225),
        CompassDirectionInfo(6, "Tây", "Đoài", "Kim", 270),
        CompassDirectionInfo(7, "Tây Bắc", "Càn", "Kim", 315)
    )

    // 24 sơn Địa bàn Chính châm bắt đầu từ Tý (352.5°..7.5°), mỗi sơn 15°
    val TWENTY_FOUR_MOUNTAINS = listOf(
        "Tý", "Quý", "Sửu", "Cấn", "Dần", "Giáp",
        "Mão", "Ất", "Thìn", "Tốn", "Tỵ", "Bính",
        "Ngọ", "Đinh", "Mùi", "Khôn", "Thân", "Canh",
        "Dậu", "Tân", "Tuất", "Càn", "Hợi", "Nhâm"
    )

    // 5 phân kim trong mỗi sơn (120 phân kim = 24 sơn × 5, mỗi phân kim 3°)
    // Quy tắc 120 Phân Kim cổ điển ((sonIdx / 2) % 2 == 0):
    // - 12 Dương sơn (Tý–Quý, Dần–Giáp, Thìn–Tốn, Ngọ–Đinh, Thân–Canh, Tuất–Càn): Giáp/Bính/Mậu/Canh/Nhâm.
    // - 12 Âm sơn (Sửu–Cấn, Mão–Ất, Tỵ–Bính, Mùi–Khôn, Dậu–Tân, Hợi–Nhâm): Ất/Đinh/Kỷ/Tân/Quý.
    private val STEMS_YANG = listOf("Giáp", "Bính", "Mậu", "Canh", "Nhâm")
    private val STEMS_YIN = listOf("Ất", "Đinh", "Kỷ", "Tân", "Quý")

    /**
     * Phân loại Không Vong chuẩn xác cho góc nguyên 0°..359°:
     * - "dai" (Đại Không Vong): nằm sát 8 ranh giới chuyển quái (22.5° + k*45°, sai số <= 1° -> 16 độ: 22–23, 67–68, ...).
     * - "tieu" (Tiểu Không Vong): giáp ranh 2 sơn trong cùng một quái (lệch tâm >= 6.5°).
     * - "sat": gần biên sơn (lệch tâm 5°..6°).
     * - "kiem": Kiêm hướng (lệch tâm 4°).
     * - "chinh": Chính hướng (lệch tâm <= 3°).
     */
    fun khongVongKey(azimuthDeg: Int): String {
        val norm = normalizeDeg(azimuthDeg.toDouble())
        val distToQuaiBoundary = kotlin.math.abs((norm % 45.0) - 22.5)
        if (distToQuaiBoundary <= 1.0) return "dai"
        val posInSon = (norm + 7.5) % 15.0
        val drift = kotlin.math.abs(posInSon - 7.5)
        return when {
            drift <= 3.0 -> "chinh"
            drift <= 4.5 -> "kiem"
            drift <= 6.0 -> "sat"
            else -> "tieu"
        }
    }

    fun isDaiKhongVong(azimuthDeg: Int): Boolean = khongVongKey(azimuthDeg) == "dai"

    fun khongVongLabel(azimuthDeg: Int): String = when (khongVongKey(azimuthDeg)) {
        "dai" -> "Đại Không Vong (nên tránh)"
        "tieu" -> "Tiểu Không Vong (gần ranh sơn)"
        "sat" -> "Sát biên sơn"
        "kiem" -> "Kiêm hướng"
        else -> "Chính hướng"
    }

    /** Khoảng cách góc ngắn nhất giữa 2 phương vị (0..180°). */
    fun degDelta(a: Int, b: Int): Int {
        val raw = ((a - b) % 360 + 360) % 360
        return if (raw > 180) 360 - raw else raw
    }

    /** Chỉ dẫn quay lại hướng đã khóa (khớp bản cũ compass.js). */
    fun headingLockHint(currentDeg: Int, targetDeg: Int): Pair<Boolean, String> {
        val signed = ((targetDeg - currentDeg + 540) % 360) - 180
        val absDiff = kotlin.math.abs(signed)
        val targetName = directionOf(targetDeg).name
        return if (absDiff <= 5) {
            true to "Đang đúng hướng $targetName đã khóa ($targetDeg°)."
        } else if (signed > 0) {
            false to "Lệch sang trái $absDiff độ, quay sang phải về hướng $targetName."
        } else {
            false to "Lệch sang phải $absDiff độ, quay sang trái về hướng $targetName."
        }
    }

    fun normalizeDeg(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0

    fun directionOf(azimuthDeg: Int): CompassDirectionInfo {
        val norm = normalizeDeg(azimuthDeg.toDouble())
        val idx = (((norm + 22.5) / 45.0).toInt()) % 8
        return EIGHT_DIRECTIONS[idx]
    }

    fun mountainOf(azimuthDeg: Int): String = mountainOf(azimuthDeg.toDouble())

    fun mountainOf(azimuthDeg: Double): String {
        val norm = normalizeDeg(azimuthDeg)
        val idx = (((norm + 7.5) / 15.0).toInt()) % 24
        return TWENTY_FOUR_MOUNTAINS[idx]
    }

    /** Tọa đối xung với Hướng (+180°). */
    fun toaDegOf(azimuthDeg: Int): Int = ((azimuthDeg + 180) % 360 + 360) % 360

    /**
     * Tam châm La Kinh (La Kinh Thấu Giải — Vương Đạo Hanh, 1823):
     * - Địa bàn Chính châm (0°): lập hướng nhà/tọa hướng (tại 0° -> Tý).
     * - Nhân bàn Trung châm (đĩa đặt lệch trái -7,5° ngược chiều kim đồng hồ -> tra góc đọc +7,5° để Tiêu Sa).
     * - Thiên bàn Phùng châm (đĩa đặt lệch phải +7,5° xuôi chiều kim đồng hồ -> tra góc đọc -7,5° để Nạp Thủy).
     */
    fun magneticDeclinationDeg(region: SunMoonRegion, timeMs: Long = System.currentTimeMillis()): Float {
        return try {
            GeomagneticField(
                region.latDeg.toFloat(),
                region.lonDeg.toFloat(),
                0f,
                timeMs
            ).declination
        } catch (_: Throwable) {
            0f
        }
    }

    /** Quy đổi góc Bắc từ sang Bắc địa lý theo độ từ thiên (tự động chuẩn hóa về 0..359°). */
    fun applyDeclination(azimuthDeg: Int, declinationDeg: Float): Int {
        return ((azimuthDeg + declinationDeg).roundToInt() % 360 + 360) % 360
    }
    fun threeNeedlesOf(azimuthDeg: Double): ThreeNeedlesInfo = ThreeNeedlesInfo(
        diaBan = mountainOf(azimuthDeg),
        nhanBan = mountainOf(azimuthDeg + 7.5),
        thienBan = mountainOf(azimuthDeg - 7.5)
    )

    /**
     * Tầng 120 Phân Kim (3° mỗi phân):
     * - Bính/Đinh = Vượng (khuyên đỏ, nên dùng)
     * - Canh/Tân = Tướng (khuyên đỏ, nên dùng)
     * - Giáp/Ất = Cô (chấm đen, tránh dùng)
     * - Mậu/Kỷ = Sát diệu / Quy Giáp (chữ Thoa ×, tránh dùng)
     * - Nhâm/Quý = Hư (chấm đen, tránh dùng)
     */
    fun phanKimOf(azimuthDeg: Double): PhanKimInfo {
        val norm = normalizeDeg(azimuthDeg)
        val shifted = normalizeDeg(norm + 7.5)
        val sonIdx = (shifted / 15.0).toInt() % 24
        val subIdx = ((shifted % 15.0) / 3.0).toInt().coerceIn(0, 4)
        val mountain = TWENTY_FOUR_MOUNTAINS[sonIdx]
        val stem = if ((sonIdx / 2) % 2 == 0) STEMS_YANG[subIdx] else STEMS_YIN[subIdx]
        val (status, good, advice) = when (subIdx) {
            1 -> Triple("Vượng (Khuyên đỏ)", true, "Tuyến cát Vượng trong 120 Phân Kim — thuận dùng lập hướng.")
            3 -> Triple("Tướng (Khuyên đỏ)", true, "Tuyến cát Tướng trong 120 Phân Kim — thuận dùng lập hướng.")
            0 -> Triple("Cô (Chấm đen)", false, "Tuyến Cô Hư Không Vong — nên tránh.")
            2 -> Triple("Sát diệu / Quy Giáp", false, "Tuyến chữ Thoa (×) giữa sơn — thường tránh khi lấy Vượng Tướng.")
            else -> Triple("Hư (Chấm đen)", false, "Tuyến Cô Hư Không Vong — nên tránh.")
        }
        return PhanKimInfo(
            index120 = sonIdx * 5 + subIdx + 1,
            mountain = mountain,
            stem = stem,
            label = "$stem $mountain",
            status = status,
            isGood = good,
            advice = advice
        )
    }

    fun describeForSpeech(azimuthDeg: Int): String {
        val d = directionOf(azimuthDeg)
        val m = mountainOf(azimuthDeg)
        val toa = mountainOf(toaDegOf(azimuthDeg))
        val pk = phanKimOf(azimuthDeg.toDouble())
        return "Hướng ${d.name}, sơn $m, tọa $toa, $azimuthDeg độ, quẻ ${d.trigram}, hành ${d.element}, phân kim ${pk.label} ${pk.status}."
    }

    // Giải nghĩa Hán–Việt & tiếng Việt cho các thuật ngữ cốt lõi của La Kinh
    // Đối chiếu theo La Kinh Thấu Giải (Vương Đạo Hanh, 1823), Dương Trạch Tam Yếu (Triệu Cửu Phong, 1786) và Bát Trạch Minh Cảnh (Cố Ngô Tự).
    fun glossForMountain(mountain: String): String {
        val idx = TWENTY_FOUR_MOUNTAINS.indexOf(mountain)
        if (idx < 0) return ""
        val nguyenLong = when (idx % 3) {
            0 -> "Thiên Nguyên Long (mạch trời / vị trí đầu quái)"
            1 -> "Nhân Nguyên Long (mạch người / vị trí giữa quái)"
            else -> "Địa Nguyên Long (mạch đất / vị trí cuối quái)"
        }
        val amDuong = if ((idx / 2) % 2 == 0) "Dương sơn" else "Âm sơn"
        return "$amDuong · $nguyenLong"
    }

    fun phanKimGlossary(stemSubIdx: Int): String = when (stemSubIdx) {
        0 -> "Cô (cô độc, thiếu trợ lực — Hán–Việt gọi tuyến Cô Hư Không Vong, tiếng Việt hiểu là tuyến lệch lực, nên tránh lập hướng)."
        1 -> "Vượng (hưng thịnh, sung mãn — khuyên đỏ, tuyến cát bậc nhất trong 120 Phân Kim, thuận lập hướng)."
        2 -> "Sát Diệu / Quy Giáp (chữ Thoa × nằm chính giữa sơn — Hán–Việt chỉ điểm sát/xung, thường tránh khi xét Vượng Tướng)."
        3 -> "Tướng (được sinh trợ, nâng đỡ — khuyên đỏ, tuyến cát thứ nhì trong 120 Phân Kim, thuận lập hướng)."
        else -> "Hư (trống rỗng, hư hao — Hán–Việt gọi tuyến Cô Hư Không Vong, tiếng Việt hiểu là khí tán khó tụ, nên tránh lập hướng)."
    }

    fun threeNeedlesGlossary(): String =
        "Chú giải Hán–Việt & tiếng Việt Tam châm: " +
            "Địa bàn Chính châm (kim chính 0° — đo Tọa và Hướng chính của nhà/đất); " +
            "Nhân bàn Trung châm (đĩa đặt lệch trái -7,5°, đọc góc +7,5° — Tiêu Sa, tức xét hình thế gò núi, nhà cao, vật cản xung quanh); " +
            "Thiên bàn Phùng châm (đĩa đặt lệch phải +7,5°, đọc góc -7,5° — Nạp Thủy, tức xét hướng dòng nước, đường đi, lối dẫn khí vào ra)."

    fun compassTermsSummary(): String =
        "Thuật ngữ Hán–Việt & tiếng Việt (theo La Kinh Thấu Giải, Dương Trạch Tam Yếu, Bát Trạch Minh Cảnh): " +
            "Chính hướng (khí thuần một sơn, độ lệch tâm ≤ 3°); " +
            "Kiêm hướng (lai pha sơn bên cạnh); " +
            "Tiểu Không Vong (giáp ranh hai sơn cùng quái, khí yếu); " +
            "Đại Không Vong (giáp ranh hai quái khác nhau, khí loạn cần đặc biệt tránh); " +
            "Môn – Chủ – Táo (Cửa chính – Phòng chủ/giường ngủ – Bếp nấu)."
}

