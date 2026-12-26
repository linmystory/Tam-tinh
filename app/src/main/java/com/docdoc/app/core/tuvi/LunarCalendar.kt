package com.docdoc.app

/**
 * Công thức Lịch pháp & Xem tuổi cổ học thuần Android (chuyển từ www/tuvi.js & www/tuvi_guide.js).
 */
object LunarCalendar {
    val CAN = listOf("Giáp", "Ất", "Bính", "Đinh", "Mậu", "Kỷ", "Canh", "Tân", "Nhâm", "Quý")
    val CHI = listOf("Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ", "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi")

    private val HOANG_OC = listOf(
        "Nhất Cát (Tốt)",
        "Nhì Nghi (Tốt)",
        "Tam Địa Sát (Xấu)",
        "Tứ Tấn Tài (Tốt)",
        "Ngũ Thọ Tử (Xấu)",
        "Lục Hoang Ốc (Xấu)"
    )

    fun canIndex(year: Int): Int = (((year + 6) % 10) + 10) % 10
    fun chiIndex(year: Int): Int = (((year + 8) % 12) + 12) % 12

    fun canChiYear(year: Int): String = "${CAN[canIndex(year)]} ${CHI[chiIndex(year)]}"

    /** Tuổi mụ (tuổi âm). */
    fun tuoiMu(birthYear: Int, targetYear: Int): Int = (targetYear - birthYear) + 1

    /** Kiểm tra Kim Lâu theo dư 9 của tuổi mụ (1: Thân, 3: Thê, 6: Tử, 8: Lục súc). */
    fun checkKimLau(tuoiMu: Int): String? = when (tuoiMu % 9) {
        1 -> "Kim Lâu Thân"
        3 -> "Kim Lâu Thê"
        6 -> "Kim Lâu Tử"
        8 -> "Kim Lâu Lục Súc"
        else -> null
    }

    /** Kiểm tra Hoang Ốc đúng phép đếm vòng 6 cung (đã sửa lỗi công thức từ v5.4.x). */
    fun checkHoangOc(tuoiMu: Int): String {
        val chuc = (tuoiMu / 10).coerceAtLeast(1)
        val donVi = tuoiMu % 10
        val idx = (chuc - 1 + donVi) % 6
        return HOANG_OC[idx]
    }

    /** Kiểm tra Tam Tai theo nhóm tam hợp năm sinh. */
    fun isTamTai(birthYear: Int, targetYear: Int): Boolean {
        val bChi = chiIndex(birthYear)
        val tChi = chiIndex(targetYear)
        return when (bChi) {
            8, 0, 4 -> tChi in listOf(2, 3, 4)   // Thân - Tý - Thìn -> Dần - Mão - Thìn
            2, 6, 10 -> tChi in listOf(8, 9, 10) // Dần - Ngọ - Tuất -> Thân - Dậu - Tuất
            5, 9, 1 -> tChi in listOf(11, 0, 1)  // Tỵ - Dậu - Sửu -> Hợi - Tý - Sửu
            else -> tChi in listOf(5, 6, 7)      // Hợi - Mão - Mùi -> Tỵ - Ngọ - Mùi
        }
    }
}
