package com.docdoc.app

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

data class LunarDate(
    val day: Int,
    val month: Int,
    val year: Int,
    val leap: Boolean,
    val jd: Int
)

data class LyThuanPhongInfo(
    val name: String,
    val isGood: Boolean,
    val meaning: String
)

data class HourSpiritInfo(
    val index: Int,
    val chi: String,
    val range: String,
    val spirit: String,
    val isHoangDao: Boolean,
    val travel: LyThuanPhongInfo
)

data class DayAlmanacInfo(
    val lunar: LunarDate,
    val yearCanChi: String,
    val monthCanChi: String,
    val tietKhiMonthCanChi: String,
    val dayCanChi: String,
    val hourCanChi: String,
    val yearCanIdx: Int,
    val yearChiIdx: Int,
    val dayCanIdx: Int,
    val dayChiIdx: Int,
    val dayNapAm: String,
    val dayElement: String,
    val yearNapAm: String,
    val yearElement: String,
    val tietKhi24: String,
    val trucName: String,
    val star28Name: String,
    val star28Nature: String,
    val lucDieuName: String,
    val banhToCan: String,
    val banhToChi: String,
    val isDuongCongKy: Boolean,
    val isTamNuong: Boolean,
    val isNguyetKy: Boolean,
    val gioHoangDao: List<String>,
    val allHours: List<HourSpiritInfo>,
    val selectedHourTravel: LyThuanPhongInfo,
    val catThan: List<String>,
    val hungThan: List<String>
)

/**
 * Công thức Lịch pháp & Xem tuổi cổ học thuần Android (Hồ Ngọc Đức, UTC+7).
 * Chuyển nguyên văn 100% từ www/tuvi.js & www/tuvi_guide.js.
 */
object LunarCalendar {
    val CAN = listOf("Giáp", "Ất", "Bính", "Đinh", "Mậu", "Kỷ", "Canh", "Tân", "Nhâm", "Quý")
    val CHI = listOf("Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ", "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi")
    val HOUR_RANGES = listOf(
        "23h–1h", "1h–3h", "3h–5h", "5h–7h", "7h–9h", "9h–11h",
        "11h–13h", "13h–15h", "15h–17h", "17h–19h", "19h–21h", "21h–23h"
    )
    private val HOANG_OC = listOf(
        "Nhất Cát (Tốt)",
        "Nhì Nghi (Tốt)",
        "Tam Địa Sát (Xấu)",
        "Tứ Tấn Tài (Tốt)",
        "Ngũ Thọ Tử (Xấu)",
        "Lục Hoang Ốc (Xấu)"
    )
    private val TRUC_12 = listOf(
        "Kiến", "Trừ", "Mãn", "Bình", "Định", "Chấp",
        "Phá", "Nguy", "Thành", "Thu", "Khai", "Bế"
    )
    private val LUC_DIEU_6 = listOf(
        "Đại An", "Lưu Niên", "Tốc Hỷ", "Xích Khẩu", "Tiểu Cát", "Không Vong"
    )

    // 12 Thần Sát Hoàng Đạo / Hắc Đạo theo canh giờ (Hiệp Kỷ Biện Phương Thư - Tập 1)
    private val HOUR_SPIRITS_12 = listOf(
        "Thanh Long" to true,
        "Minh Đường" to true,
        "Thiên Hình" to false,
        "Chu Tước" to false,
        "Kim Quỹ" to true,
        "Thiên Đức" to true,
        "Bạch Hổ" to false,
        "Ngọc Đường" to true,
        "Thiên Lao" to false,
        "Huyền Vũ" to false,
        "Tư Mệnh" to true,
        "Câu Trận" to false
    )

    // 6 cung Giờ xuất hành Lý Thuần Phong (chuẩn Lịch Việt: Đại An -> Tốc Hỷ -> Lưu Niên -> Xích Khẩu -> Tiểu Cát -> Không Vong)
    // Ghi chú: Sách Tiểu Lục Nhâm đảo chỗ Lưu Niên và Tốc Hỷ ở bước đếm.
    private val LY_THUAN_PHONG_6 = listOf(
        LyThuanPhongInfo("Đại An", true, "Mọi việc yên lành, cầu tài đi hướng Tây Nam, người xuất hành bình yên."),
        LyThuanPhongInfo("Tốc Hỷ", true, "Tin vui sắp tới, cầu tài hướng Nam, gặp gỡ thuận lợi, mọi việc hanh thông."),
        LyThuanPhongInfo("Lưu Niên", false, "Việc dễ chậm trễ, khó thành nhanh; nên kiên nhẫn, phòng lời thị phi."),
        LyThuanPhongInfo("Xích Khẩu", false, "Dễ tranh cãi, mâu thuẫn, lời nói bất hòa; nên hoãn việc tranh luận, giữ miệng."),
        LyThuanPhongInfo("Tiểu Cát", true, "Gặp may mắn, buôn bán có lợi, mọi việc hòa hợp, có quý nhân nâng đỡ."),
        LyThuanPhongInfo("Không Vong", false, "Cầu tài bất lợi, mưu sự dễ hụt; tránh xuất hành hoặc quyết định lớn.")
    )

    // Bành Tổ bách kỵ theo Thiên Can ngày (Hiệp Kỷ Biện Phương Thư - Tập 1 & 2)
    private val BANH_TO_CAN = listOf(
        "Giáp bất khai thương (tài vật hao vong — kỵ mở kho, chi lớn)",
        "Ất bất tài thực (thiên chu bất trưởng — kỵ gieo trồng, cấy hái)",
        "Bính bất tu táo (tất kiến hỏa ương — kỵ sửa bếp, động lửa)",
        "Đinh bất thế đầu (đầu chủ sinh sang — kỵ cạo, cắt tóc)",
        "Mậu bất thụ điền (điền chủ bất tường — kỵ nhận, sang tên ruộng đất)",
        "Kỷ bất phá khoán (nhị chủ tịnh vong — kỵ xé, phá bỏ khế ước)",
        "Canh bất kinh lạc (chức cơ hư trương — kỵ giăng khung dệt, khởi mối dây)",
        "Tân bất hợp tương (chủ nhân bất thường — kỵ ủ men, pha trộn tương rượu)",
        "Nhâm bất ương thủy (nan canh đê phòng — kỵ khơi tháo, tát nước ao đê)",
        "Quý bất từ tụng (lý nhược địch cường — kỵ khởi kiện, tranh tụng)"
    )

    // Bành Tổ bách kỵ theo Địa Chi ngày (Hiệp Kỷ Biện Phương Thư - Tập 1 & 2)
    private val BANH_TO_CHI = listOf(
        "Tý bất vấn bốc (kỵ gieo quẻ hỏi việc gấp)",
        "Sửu bất quan đới (kỵ nhận chức, nhậm sự)",
        "Dần bất tế tự (kỵ tế lễ thần linh)",
        "Mão bất xuyên tỉnh (kỵ đào giếng)",
        "Thìn bất khốc khấp (kỵ khóc than bi lụy)",
        "Tỵ bất viễn hành (kỵ đi xa)",
        "Ngọ bất thiêm cái (kỵ lợp mái nhà)",
        "Mùi bất phục dược (kỵ dùng thuốc mới)",
        "Thân bất an sàng (kỵ kê giường)",
        "Dậu bất hội khách (kỵ đãi tiệc khách đông)",
        "Tuất bất cật khuyển (kỵ sát sinh chó)",
        "Hợi bất giá thú (kỵ cưới gả)"
    )

    // 13 ngày Dương Công Kỵ Nhật & ngày kỵ dân gian (Ngọc Hạp Thông Thư)
    private val DUONG_CONG_KY = setOf(
        "1/13", "2/11", "3/9", "4/7", "5/5", "6/3",
        "7/1", "7/29", "8/27", "9/25", "10/23", "11/21", "12/19"
    )
    private val TAM_NUONG_DAYS = setOf(3, 7, 13, 18, 22, 27)
    private val NGUYET_KY_DAYS = setOf(5, 14, 23)
    private val TIET_KHI_24 = listOf(
        "Xuân phân", "Thanh minh", "Cốc vũ", "Lập hạ", "Tiểu mãn", "Mang chủng",
        "Hạ chí", "Tiểu thử", "Đại thử", "Lập thu", "Xử thử", "Bạch lộ",
        "Thu phân", "Hàn lộ", "Sương giáng", "Lập đông", "Tiểu tuyết", "Đại tuyết",
        "Đông chí", "Tiểu hàn", "Đại hàn", "Lập xuân", "Vũ thủy", "Kinh trập"
    )
    private val STARS_28 = listOf(
        "Giác" to "Cát", "Cang" to "Hung", "Đê" to "Hung", "Phòng" to "Cát",
        "Tâm" to "Hung", "Vĩ" to "Cát", "Cơ" to "Cát", "Đẩu" to "Cát",
        "Ngưu" to "Hung", "Nữ" to "Hung", "Hư" to "Hung", "Nguy" to "Hung",
        "Thất" to "Cát", "Bích" to "Cát", "Khuê" to "Hung", "Lâu" to "Cát",
        "Vị" to "Cát", "Mão" to "Hung", "Tất" to "Cát", "Chủy" to "Hung",
        "Sâm" to "Cát", "Tỉnh" to "Cát", "Quỷ" to "Hung", "Liễu" to "Hung",
        "Tinh" to "Hung", "Trương" to "Cát", "Dực" to "Hung", "Chẩn" to "Cát"
    )
    private val NAP_AM_30 = listOf(
        "Hải Trung Kim" to "Kim", "Lư Trung Hỏa" to "Hỏa", "Đại Lâm Mộc" to "Mộc",
        "Lộ Bàng Thổ" to "Thổ", "Kiếm Phong Kim" to "Kim", "Sơn Đầu Hỏa" to "Hỏa",
        "Giản Hạ Thủy" to "Thủy", "Thành Đầu Thổ" to "Thổ", "Bạch Lạp Kim" to "Kim",
        "Dương Liễu Mộc" to "Mộc", "Tuyền Trung Thủy" to "Thủy", "Ốc Thượng Thổ" to "Thổ",
        "Tích Lịch Hỏa" to "Hỏa", "Tùng Bách Mộc" to "Mộc", "Trường Lưu Thủy" to "Thủy",
        "Sa Trung Kim" to "Kim", "Sơn Hạ Hỏa" to "Hỏa", "Bình Địa Mộc" to "Mộc",
        "Bích Thượng Thổ" to "Thổ", "Kim Bạch Kim" to "Kim", "Phúc Đăng Hỏa" to "Hỏa",
        "Thiên Hà Thủy" to "Thủy", "Đại Trạch Thổ" to "Thổ", "Thoa Xuyến Kim" to "Kim",
        "Tang Đố Mộc" to "Mộc", "Đại Khê Thủy" to "Thủy", "Sa Trung Thổ" to "Thổ",
        "Thiên Thượng Hỏa" to "Hỏa", "Thạch Lựu Mộc" to "Mộc", "Đại Hải Thủy" to "Thủy"
    )

    fun jdFromDate(dd: Int, mm: Int, yy: Int): Int {
        val a = (14 - mm) / 12
        val y = yy + 4800 - a
        val m = mm + 12 * a - 3
        var jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
        if (jd < 2299161) {
            jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083
        }
        return jd
    }

    /** Đa thức ΔT (giây) của NASA / Espenak & Meeus — chuẩn xác từ thế kỷ 19 đến 22. */
    private fun deltaTSeconds(year: Double): Double = when {
        year in 1900.0..<1920.0 -> {
            val t = year - 1900.0
            -2.79 + 1.494119 * t - 0.0598939 * t * t + 0.0061966 * t * t * t - 0.000197 * t * t * t * t
        }
        year in 1920.0..<1941.0 -> {
            val t = year - 1920.0
            21.20 + 0.84493 * t - 0.076100 * t * t + 0.0020936 * t * t * t
        }
        year in 1941.0..<1961.0 -> {
            val t = year - 1950.0
            29.07 + 0.407 * t - t * t / 233.0 + t * t * t / 2547.0
        }
        year in 1961.0..<1986.0 -> {
            val t = year - 1975.0
            45.45 + 1.067 * t - t * t / 260.0 - t * t * t / 718.0
        }
        year in 1986.0..<2005.0 -> {
            val t = year - 2000.0
            63.86 + 0.3345 * t - 0.060374 * t * t + 0.0017275 * t * t * t + 0.000651814 * t * t * t * t + 0.00002373599 * t * t * t * t * t
        }
        year in 2005.0..<2050.0 -> {
            val t = year - 2000.0
            62.92 + 0.32217 * t + 0.005589 * t * t
        }
        year in 2050.0..<2150.0 -> {
            val u = (year - 1820.0) / 100.0
            -20.0 + 32.0 * u * u - 0.5628 * (2150.0 - year)
        }
        else -> {
            val u = (year - 1820.0) / 100.0
            -20.0 + 32.0 * u * u
        }
    }

    /**
     * Thời điểm Sóc chính xác cao theo chuỗi đầy đủ Jean Meeus (Astronomical Algorithms, Ch. 49):
     * 25 số hạng tuần hoàn Mặt Trăng–Mặt Trời + 14 số hạng nhiễu loạn hành tinh (A1..A14) + ΔT Espenak.
     * Sai số chỉ khoảng ±1–2 phút trong giai đoạn 1900–2100 (khớp cả các ca sát nửa đêm như 22/03/2023 00:23 GMT+7).
     */
    private fun getNewMoonDay(k: Int, tz: Double): Int {
        val t = k / 1236.85
        val t2 = t * t
        val t3 = t2 * t
        val t4 = t3 * t
        val dr = PI / 180.0

        val jde = 2451550.09766 +
            29.530588861 * k +
            0.00015437 * t2 -
            0.000000150 * t3 +
            0.00000000073 * t4

        val e = 1.0 - 0.002516 * t - 0.0000074 * t2
        val e2 = e * e

        val m = (2.5534 + 29.10535670 * k - 0.0000014 * t2 - 0.00000011 * t3) * dr
        val mp = (201.5643 + 385.81693528 * k + 0.0107582 * t2 + 0.00001238 * t3 - 0.000000058 * t4) * dr
        val f = (160.7108 + 390.67050284 * k - 0.0016118 * t2 - 0.00000227 * t3 + 0.000000011 * t4) * dr
        val om = (124.7746 - 1.56375588 * k + 0.0020672 * t2 + 0.00000215 * t3) * dr

        var corr = -0.40720 * sin(mp) +
            0.17241 * e * sin(m) +
            0.01608 * sin(2.0 * mp) +
            0.01039 * sin(2.0 * f) +
            0.00739 * e * sin(mp - m) -
            0.00514 * e * sin(mp + m) +
            0.00208 * e2 * sin(2.0 * m) -
            0.00111 * sin(mp - 2.0 * f) -
            0.00057 * sin(mp + 2.0 * f) +
            0.00056 * e * sin(2.0 * mp + m) -
            0.00042 * sin(3.0 * mp) +
            0.00042 * e * sin(m + 2.0 * f) +
            0.00038 * e * sin(m - 2.0 * f) -
            0.00024 * e * sin(2.0 * mp - m) -
            0.00017 * sin(om) -
            0.00007 * sin(mp + 2.0 * m) +
            0.00004 * sin(2.0 * mp - 2.0 * f) +
            0.00004 * sin(3.0 * m) +
            0.00003 * sin(mp + m - 2.0 * f) +
            0.00003 * sin(2.0 * mp + 2.0 * f) -
            0.00003 * sin(mp + m + 2.0 * f) +
            0.00003 * sin(mp - m + 2.0 * f) -
            0.00002 * sin(mp - m - 2.0 * f) -
            0.00002 * sin(3.0 * mp + m) +
            0.00002 * sin(4.0 * mp)

        val a1 = (299.77 + 0.107408 * k - 0.009173 * t2) * dr
        val a2 = (251.88 + 0.016321 * k) * dr
        val a3 = (251.83 + 26.651886 * k) * dr
        val a4 = (349.42 + 36.412478 * k) * dr
        val a5 = (84.66 + 18.206239 * k) * dr
        val a6 = (141.74 + 53.303771 * k) * dr
        val a7 = (207.14 + 2.453732 * k) * dr
        val a8 = (154.84 + 7.306860 * k) * dr
        val a9 = (34.52 + 27.261239 * k) * dr
        val a10 = (207.19 + 0.121824 * k) * dr
        val a11 = (291.34 + 1.844379 * k) * dr
        val a12 = (161.72 + 24.198154 * k) * dr
        val a13 = (239.56 + 25.513099 * k) * dr
        val a14 = (331.55 + 3.592518 * k) * dr
        corr += 0.000325 * sin(a1) + 0.000165 * sin(a2) + 0.000164 * sin(a3) +
            0.000126 * sin(a4) + 0.000110 * sin(a5) + 0.000062 * sin(a6) +
            0.000060 * sin(a7) + 0.000056 * sin(a8) + 0.000047 * sin(a9) +
            0.000042 * sin(a10) + 0.000040 * sin(a11) + 0.000037 * sin(a12) +
            0.000035 * sin(a13) + 0.000023 * sin(a14)

        val approxYear = 2000.0 + t * 100.0
        val jdUtc = jde + corr - deltaTSeconds(approxYear) / 86400.0
        return floor(jdUtc + 0.5 + tz / 24.0).toInt()
    }

    /** Kinh độ hoàng đạo biểu kiến Mặt Trời (độ) tại 00:00 giờ địa phương theo Jean Meeus Ch. 25 (có chương động & quang sai). */
    private fun getSunLongitudeDeg(jdn: Int, tz: Double = 7.0): Double {
        val t = (jdn - 2451545.5 - tz / 24.0) / 36525.0
        val t2 = t * t
        val dr = PI / 180.0
        val l0 = 280.46646 + 36000.76983 * t + 0.0003032 * t2
        val m = 357.52911 + 35999.05029 * t - 0.0001537 * t2
        val c = (1.914602 - 0.004817 * t - 0.000014 * t2) * sin(dr * m) +
            (0.019993 - 0.000101 * t) * sin(dr * 2.0 * m) +
            0.000289 * sin(dr * 3.0 * m)
        val trueLong = l0 + c
        val om = 125.04 - 1934.136 * t
        var appLong = trueLong - 0.00569 - 0.00478 * sin(dr * om)
        appLong -= 360.0 * floor(appLong / 360.0)
        return appLong
    }

    private fun getSunLongitude(jdn: Int, tz: Double): Int {
        val deg = getSunLongitudeDeg(jdn, tz)
        return floor(deg / 30.0).toInt()
    }

    private fun getLunarMonth11(yy: Int, tz: Double): Int {
        val off = jdFromDate(31, 12, yy) - 2451550
        val k = floor(off / 29.530588861).toInt()
        var nm = getNewMoonDay(k, tz)
        if (getSunLongitude(nm, tz) >= 9) nm = getNewMoonDay(k - 1, tz)
        return nm
    }

    private fun getLeapMonthOffset(a11: Int, tz: Double): Int {
        val k = floor((a11 - 2451550.09766) / 29.530588861 + 0.5).toInt()
        var last: Int
        var i = 1
        var arc = getSunLongitude(getNewMoonDay(k + i, tz), tz)
        do {
            last = arc
            i++
            arc = getSunLongitude(getNewMoonDay(k + i, tz), tz)
        } while (arc != last && i < 14)
        return i - 1
    }

    fun solarToLunar(dd: Int, mm: Int, yy: Int, tz: Double = 7.0): LunarDate {
        val dayNumber = jdFromDate(dd, mm, yy)
        var k = floor((dayNumber - 2451550.09766) / 29.530588861).toInt()
        var monthStart = getNewMoonDay(k + 1, tz)
        while (monthStart <= dayNumber) {
            k++
            monthStart = getNewMoonDay(k + 1, tz)
        }
        while (monthStart > dayNumber) {
            monthStart = getNewMoonDay(k, tz)
            k--
        }
        var a11 = getLunarMonth11(yy, tz)
        var b11 = a11
        var lunarYear: Int
        if (a11 >= monthStart) {
            lunarYear = yy
            a11 = getLunarMonth11(yy - 1, tz)
        } else {
            lunarYear = yy + 1
            b11 = getLunarMonth11(yy + 1, tz)
        }
        val lunarDay = dayNumber - monthStart + 1
        val diff = floor((monthStart - a11) / 29.0).toInt()
        var lunarLeap = false
        var lunarMonth = diff + 11
        if (b11 - a11 > 365) {
            val leapMonthDiff = getLeapMonthOffset(a11, tz)
            if (diff >= leapMonthDiff) {
                lunarMonth = diff + 10
                if (diff == leapMonthDiff) lunarLeap = true
            }
        }
        if (lunarMonth > 12) lunarMonth -= 12
        if (lunarMonth >= 11 && diff < 4) lunarYear -= 1
        return LunarDate(lunarDay, lunarMonth, lunarYear, lunarLeap, dayNumber)
    }

    fun canIndex(year: Int): Int = (((year + 6) % 10) + 10) % 10
    fun chiIndex(year: Int): Int = (((year + 8) % 12) + 12) % 12
    fun canChiYear(year: Int): String = "${CAN[canIndex(year)]} ${CHI[chiIndex(year)]}"

    fun napAmOfYear(lunarYear: Int): Pair<String, String> {
        val cycle60 = (((lunarYear - 4) % 60) + 60) % 60
        return NAP_AM_30[cycle60 / 2]
    }

    fun napAmOfDay(jdn: Int): Pair<String, String> {
        val cycle60 = (((jdn + 49) % 60) + 60) % 60
        return NAP_AM_30[cycle60 / 2]
    }

    fun monthCanChi(lunarMonth: Int, yearCanIdx: Int): String {
        val canIdx = (((yearCanIdx * 2 + 2) + (lunarMonth - 1)) % 10 + 10) % 10
        val chiIdx = (lunarMonth + 1) % 12
        return "${CAN[canIdx]} ${CHI[chiIdx]}"
    }

    fun dayCanChiPair(jdn: Int): Pair<Int, Int> {
        val canIdx = (((jdn + 9) % 10) + 10) % 10
        val chiIdx = (((jdn + 1) % 12) + 12) % 12
        return canIdx to chiIdx
    }

    fun hourCanChi(hourChiIdx: Int, dayCanIdx: Int): String {
        val safeHour = ((hourChiIdx % 12) + 12) % 12
        val canIdx = (((dayCanIdx % 5) * 2 + safeHour) % 10 + 10) % 10
        return "${CAN[canIdx]} ${CHI[safeHour]}"
    }

    fun lucDieuOf(lunarMonth: Int, lunarDay: Int): String {
        val idx = (((lunarMonth - 1) + (lunarDay - 1)) % 6 + 6) % 6
        return LUC_DIEU_6[idx]
    }

    /** Tính cung giờ xuất hành Lý Thuần Phong: (tháng + ngày + thứ tự giờ Tý=1..Hợi=12 - 2) % 6. */
    fun lyThuanPhongHour(lunarMonth: Int, lunarDay: Int, hourChiIdx: Int): LyThuanPhongInfo {
        val safeHour = ((hourChiIdx % 12) + 12) % 12
        val rem = (((lunarMonth + lunarDay + (safeHour + 1) - 2) % 6) + 6) % 6
        val idx = if (rem == 0) 5 else rem - 1
        return LY_THUAN_PHONG_6[idx]
    }

    /** Liệt kê đầy đủ 12 canh giờ Tý–Hợi kèm 12 Thần Sát Hoàng Đạo / Hắc Đạo & Lý Thuần Phong. */
    fun allTwelveHours(lunarMonth: Int, lunarDay: Int, dayChiIdx: Int): List<HourSpiritInfo> {
        val startThanhLong = (((dayChiIdx - 2) + 12) % 6) * 2
        return (0 until 12).map { h ->
            val spiritOffset = (h - startThanhLong + 12) % 12
            val (spiritName, isGood) = HOUR_SPIRITS_12[spiritOffset]
            HourSpiritInfo(
                index = h,
                chi = CHI[h],
                range = HOUR_RANGES[h],
                spirit = spiritName,
                isHoangDao = isGood,
                travel = lyThuanPhongHour(lunarMonth, lunarDay, h)
            )
        }
    }

    fun gioHoangDao(dayChiIdx: Int): List<String> {
        val start = (((dayChiIdx - 2) + 12) % 6) * 2
        val offsets = listOf(0, 1, 4, 5, 7, 10)
        return offsets.map { (start + it) % 12 }.sorted().map { "${CHI[it]} (${HOUR_RANGES[it]})" }
    }

    fun evaluateDay(dd: Int, mm: Int, yy: Int, hourChiIdx: Int = 0): DayAlmanacInfo {
        val lunar = solarToLunar(dd, mm, yy, 7.0)
        val yCan = canIndex(lunar.year)
        val yChi = chiIndex(lunar.year)
        val (dCan, dChi) = dayCanChiPair(lunar.jd)
        val deg = getSunLongitudeDeg(lunar.jd, 7.0)
        val termMonthIdx = floor(((deg + 45.0) % 360.0) / 30.0).toInt()
        val monthBranchIdx = (termMonthIdx + 2) % 12
        val tiet24 = TIET_KHI_24[floor(deg / 15.0).toInt() % 24]
        val trucIdx = (dChi - monthBranchIdx + 12) % 12
        val starIdx = (((lunar.jd - 2461401 + 16) % 28) + 28) % 28 // 26/12/2026 (JDN 2461401) = Vị Thổ Trĩ (Cát, index 16)
        val (starName, starNature) = STARS_28[starIdx]
        val (yNapAm, yElem) = napAmOfYear(lunar.year)
        val (dNapAm, dElem) = napAmOfDay(lunar.jd)
        val tietMonthNum = termMonthIdx + 1
        // Năm Tiết khí (Lập Xuân 315°) theo đúng dương lịch giao tiết:
        // trước Lập Xuân (tháng 1–2 dương, kinh độ Mặt Trời 270°..315°) vẫn tính năm trước (yy - 1);
        // từ Lập Xuân (315°) trở đi tính năm dương lịch hiện tại (yy), kể cả khi chưa tới mùng 1 Tết.
        val tietYear = if (mm <= 2 && deg >= 270.0 && deg < 315.0) yy - 1 else yy
        val tietYearCan = canIndex(tietYear)
        val tietMonthCanChi = monthCanChi(tietMonthNum, tietYearCan)
        val allHrs = allTwelveHours(lunar.month, lunar.day, dChi)
        val safeHour = ((hourChiIdx % 12) + 12) % 12
        val (catSpirits, hungSpirits) = computeDaySpirits(
            monthBranchIdx = monthBranchIdx,
            lunarMonth = lunar.month,
            lunarDay = lunar.day,
            dayCanIdx = dCan,
            dayChiIdx = dChi
        )
        return DayAlmanacInfo(
            lunar = lunar,
            yearCanChi = "${CAN[yCan]} ${CHI[yChi]}",
            monthCanChi = monthCanChi(lunar.month, yCan),
            tietKhiMonthCanChi = tietMonthCanChi,
            dayCanChi = "${CAN[dCan]} ${CHI[dChi]}",
            hourCanChi = hourCanChi(safeHour, dCan),
            yearCanIdx = yCan,
            yearChiIdx = yChi,
            dayCanIdx = dCan,
            dayChiIdx = dChi,
            dayNapAm = dNapAm,
            dayElement = dElem,
            yearNapAm = yNapAm,
            yearElement = yElem,
            tietKhi24 = tiet24,
            trucName = TRUC_12[trucIdx],
            star28Name = starName,
            star28Nature = starNature,
            lucDieuName = lucDieuOf(lunar.month, lunar.day),
            banhToCan = BANH_TO_CAN[dCan],
            banhToChi = BANH_TO_CHI[dChi],
            isDuongCongKy = "${lunar.month}/${lunar.day}" in DUONG_CONG_KY,
            isTamNuong = lunar.day in TAM_NUONG_DAYS,
            isNguyetKy = lunar.day in NGUYET_KY_DAYS,
            gioHoangDao = gioHoangDao(dChi),
            allHours = allHrs,
            selectedHourTravel = allHrs[safeHour].travel,
            catThan = catSpirits,
            hungThan = hungSpirits
        )
    }

    /**
     * Tính Cát Thần & Hung Thần theo tháng (Nguyệt kiến Tiết khí) và ngày Can/Chi
     * Đối chiếu: Khâm Định Hiệp Kỷ Biện Phương Thư (Tập 1 & Tập 2) & Ngọc Hạp Thông Thư.
     */
    fun computeDaySpirits(
        monthBranchIdx: Int,
        lunarMonth: Int,
        lunarDay: Int,
        dayCanIdx: Int,
        dayChiIdx: Int
    ): Pair<List<String>, List<String>> {
        val mChi = ((monthBranchIdx % 12) + 12) % 12 // 0=Tý, 1=Sửu, 2=Dần...
        val m = if (lunarMonth in 1..12) lunarMonth else 1
        val cat = mutableListOf<String>()
        val hung = mutableListOf<String>()

        // Thiên Đức theo địa chi tháng (Tý=0..Hợi=11):
        // Tý→Tỵ(5), Sửu→Canh(6), Dần→Đinh(3), Mão→Thân(8), Thìn→Nhâm(8), Tỵ→Tân(7),
        // Ngọ→Hợi(11), Mùi→Giáp(0), Thân→Quý(9), Dậu→Dần(2), Tuất→Bính(2), Hợi→Ất(1)
        val thienDucIsCan = booleanArrayOf(false, true, true, false, true, true, false, true, true, false, true, true)
        val thienDucVal = intArrayOf(5, 6, 3, 8, 8, 7, 11, 0, 9, 2, 2, 1)
        val tdIsCan = thienDucIsCan[mChi]
        val tdVal = thienDucVal[mChi]
        if ((tdIsCan && dayCanIdx == tdVal) || (!tdIsCan && dayChiIdx == tdVal)) {
            cat.add("Thiên Đức")
        }
        // Thiên Đức Hợp (Ngũ Hợp Thiên Can hoặc Lục Hợp Địa Chi)
        val canHop = intArrayOf(5, 6, 7, 8, 9, 0, 1, 2, 3, 4) // Giáp-Kỷ, Ất-Canh, Bính-Tân, Đinh-Nhâm, Mậu-Quý
        val chiHop = intArrayOf(1, 0, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2) // Tý-Sửu, Dần-Hợi, Mão-Tuất, Thìn-Dậu, Tỵ-Thân, Ngọ-Mùi
        if ((tdIsCan && dayCanIdx == canHop[tdVal]) || (!tdIsCan && dayChiIdx == chiHop[tdVal])) {
            cat.add("Thiên Đức Hợp")
        }

        // Nguyệt Đức theo tam hợp nguyệt lệnh (chỉ Thiên Can dương):
        // Dần(2), Ngọ(6), Tuất(10) -> Bính(2)
        // Thân(8), Tý(0), Thìn(4) -> Nhâm(8)
        // Tỵ(5), Dậu(9), Sửu(1) -> Canh(6)
        // Hợi(11), Mão(3), Mùi(7) -> Giáp(0)
        val nguyetDucCan = when (mChi) {
            2, 6, 10 -> 2
            8, 0, 4 -> 8
            5, 9, 1 -> 6
            else -> 0
        }
        if (dayCanIdx == nguyetDucCan) cat.add("Nguyệt Đức")
        if (dayCanIdx == canHop[nguyetDucCan]) cat.add("Nguyệt Đức Hợp")

        // Thiên Xá theo mùa (Xuân: Mậu Dần, Hạ: Giáp Ngọ, Thu: Mậu Thân, Đông: Giáp Tý)
        val isThienXa = when (mChi) {
            2, 3, 4 -> dayCanIdx == 4 && dayChiIdx == 2
            5, 6, 7 -> dayCanIdx == 0 && dayChiIdx == 6
            8, 9, 10 -> dayCanIdx == 4 && dayChiIdx == 8
            else -> dayCanIdx == 0 && dayChiIdx == 0
        }
        if (isThienXa) cat.add("Thiên Xá")

        // Tam Hợp & Lục Hợp với chi tháng
        if (dayChiIdx != mChi && (dayChiIdx % 4 == mChi % 4)) cat.add("Tam Hợp")
        if (dayChiIdx == chiHop[mChi]) cat.add("Lục Hợp")

        // Nguyệt Phá (xung chi tháng)
        if (dayChiIdx == (mChi + 6) % 12) hung.add("Nguyệt Phá")

        // Sát Chủ Âm (theo tháng âm 1..12)
        val satChuAm = intArrayOf(5, 0, 7, 3, 8, 10, 1, 11, 6, 9, 2, 4) // Tỵ, Tý, Mùi, Mão, Thân, Tuất, Sửu, Hợi, Ngọ, Dậu, Dần, Thìn
        if (dayChiIdx == satChuAm[m - 1]) hung.add("Sát Chủ Âm")

        // Sát Chủ Dương (theo tháng âm 1..12)
        val satChuDuong = intArrayOf(0, 1, 1, 10, 4, 10, 1, 10, 1, 4, 7, 4) // T1 Tý; T2/3/7/9 Sửu; T4/6/8 Tuất; T5/10/12 Thìn; T11 Mùi
        if (dayChiIdx == satChuDuong[m - 1]) hung.add("Sát Chủ Dương")

        // Thụ Tử (theo tháng âm 1..12)
        val thuTu = intArrayOf(10, 4, 11, 5, 0, 6, 1, 7, 2, 8, 3, 9) // Tuất, Thìn, Hợi, Tỵ, Tý, Ngọ, Sửu, Mùi, Dần, Thân, Mão, Dậu
        if (dayChiIdx == thuTu[m - 1]) hung.add("Thụ Tử")

        // Lỗ Ban Sát (theo mùa âm lịch)
        val loBanChi = when (m) {
            1, 2, 3 -> 0
            4, 5, 6 -> 3
            7, 8, 9 -> 6
            else -> 9
        }
        if (dayChiIdx == loBanChi) hung.add("Lỗ Ban Sát")

        // Tội Chỉ (theo tháng âm 1..12)
        val toiChi = intArrayOf(6, 0, 7, 1, 8, 2, 9, 3, 10, 4, 11, 5)
        if (dayChiIdx == toiChi[m - 1]) hung.add("Tội Chỉ")

        if ("$lunarMonth/$lunarDay" in DUONG_CONG_KY) hung.add("Dương Công Kỵ")
        if (lunarDay in TAM_NUONG_DAYS) hung.add("Tam Nương")
        if (lunarDay in NGUYET_KY_DAYS) hung.add("Nguyệt Kỵ")

        // Bổ sung 4 thần sát chính thống theo Khâm Định Hiệp Kỷ Biện Phương Thư (Tập 1 & 2, đã rà soát tháng Tý/Sửu)
        val giaiThanChi = intArrayOf(6, 6, 8, 8, 10, 10, 0, 0, 2, 2, 4, 4) // 0=Tý..11=Hợi (tháng Sửu: Ngọ)
        if (dayChiIdx == giaiThanChi[mChi]) cat.add("Giải Thần")
        val nguPhuChi = intArrayOf(5, 8, 11, 2, 5, 8, 11, 2, 5, 8, 11, 2)   // tháng Tý/Sửu: Tỵ/Thân
        if (dayChiIdx == nguPhuChi[mChi]) cat.add("Ngũ Phú")
        val vangVongChi = intArrayOf(10, 1, 2, 5, 8, 11, 3, 6, 9, 0, 4, 7) // tháng Tý/Sửu: Tuất/Sửu
        if (dayChiIdx == vangVongChi[mChi]) hung.add("Vãng Vong")
        val thienHoaChi = intArrayOf(6, 9, 0, 3, 6, 9, 0, 3, 6, 9, 0, 3)   // tháng Tý/Sửu: Ngọ/Dậu
        if (dayChiIdx == thienHoaChi[mChi]) hung.add("Thiên Hỏa")

        // Bổ sung 29 thần sát chính thống trích trực tiếp từ Khâm định Hiệp kỷ biện phương thư (Tập 1, bản NXB Mũi Cà Mau 1998)
        // 1) Đồng vị Nguyệt Kiến / Thổ Phủ / Cát Kỳ / Tiểu Hao / Đại Hao
        if (dayChiIdx == mChi) {
            hung.add("Nguyệt Kiến")
            hung.add("Thổ Phủ")
        }
        if (dayChiIdx == (mChi + 1) % 12) cat.add("Cát Kỳ")
        if (dayChiIdx == (mChi + 5) % 12) hung.add("Tiểu Hao")
        if (dayChiIdx == (mChi + 6) % 12) hung.add("Đại Hao")

        // 2) Thiên Y / Thiên Hỷ (T1 khởi Tuất, đi thuận) & Nguyệt Yếm / Địa Hỏa (T1 khởi Tuất, đi nghịch)
        val thienYChi = (10 + (m - 1)) % 12
        if (dayChiIdx == thienYChi) {
            cat.add("Thiên Y")
            cat.add("Thiên Hỷ")
        }
        val nguyetYemChi = (10 - (m - 1) + 12) % 12
        if (dayChiIdx == nguyetYemChi) {
            hung.add("Nguyệt Yếm")
            hung.add("Địa Hỏa")
        }

        // 3) Dịch Mã (T1 Thân nghịch tứ mạnh), Kiếp Sát (T1 Hợi nghịch tứ mạnh), Tai Sát (tam hợp), Nguyệt Sát (T1 Sửu nghịch tứ quý)
        val dichMaChi = intArrayOf(8, 5, 2, 11)[(m - 1) % 4]
        if (dayChiIdx == dichMaChi) cat.add("Dịch Mã")
        val kiepSatChi = intArrayOf(11, 8, 5, 2)[(m - 1) % 4]
        if (dayChiIdx == kiepSatChi) hung.add("Kiếp Sát")
        val taiSatChi = when (mChi % 4) {
            0 -> 6 // Thân Tý Thìn -> Ngọ
            1 -> 3 // Tỵ Dậu Sửu -> Mão
            2 -> 0 // Dần Ngọ Tuất -> Tý
            else -> 9 // Hợi Mão Mùi -> Dậu
        }
        if (dayChiIdx == taiSatChi) hung.add("Tai Sát")
        val nguyetSatChi = intArrayOf(1, 10, 7, 4)[(m - 1) % 4]
        if (dayChiIdx == nguyetSatChi) hung.add("Nguyệt Sát")

        // 4) Nguyệt Hại (T1 Tỵ nghịch 12 chi), Nguyệt Hình (tự/tam hình với chi tháng), Thiên Lại / Trí Tử (T1 Dậu nghịch tứ trọng)
        val nguyetHaiChi = (5 - (m - 1) + 12) % 12
        if (dayChiIdx == nguyetHaiChi) hung.add("Nguyệt Hại")
        val nguyetHinhMap = intArrayOf(3, 10, 5, 0, 4, 8, 6, 1, 2, 9, 7, 11)
        if (dayChiIdx == nguyetHinhMap[mChi]) hung.add("Nguyệt Hình")
        val thienLaiChi = intArrayOf(9, 6, 3, 0)[(m - 1) % 4]
        if (dayChiIdx == thienLaiChi) {
            hung.add("Thiên Lại")
            hung.add("Trí Tử")
        }

        // 5) Các ngày cố định theo Can/Chi (Bát Chuyên, Trùng Nhật, Ngũ Hợp, Trừ Thần)
        val dayPair = dayCanIdx to dayChiIdx
        val batChuyen = setOf(3 to 7, 5 to 7, 6 to 8, 0 to 2, 9 to 1) // Đinh Mùi, Kỷ Mùi, Canh Thân, Giáp Dần, Quý Sửu
        if (dayPair in batChuyen) hung.add("Bát Chuyên")
        if (dayChiIdx == 5 || dayChiIdx == 11) hung.add("Trùng Nhật") // Tỵ, Hợi
        if (dayChiIdx == 2 || dayChiIdx == 3) cat.add("Ngũ Hợp") // Dần, Mão
        if (dayChiIdx == 8 || dayChiIdx == 9) cat.add("Trừ Thần") // Thân, Dậu

        // 6) Ngũ Mộ (theo mùa/tứ quý)
        val nguMo = when (m) {
            1, 2 -> 1 to 7   // Ất Mùi
            4, 5 -> 2 to 10  // Bính Tuất
            7, 8 -> 7 to 1   // Tân Sửu
            10, 11 -> 8 to 4 // Nhâm Thìn
            else -> 4 to 4   // Mậu Thìn (T3,6,9,12)
        }
        if (dayPair == nguMo) hung.add("Ngũ Mộ")

        // 7) Mẫu Thương, Thời Đức, Tứ Tương, Tứ Phế (theo mùa Xuân/Hạ/Thu/Đông)
        val mauThuongMatch = when (m) {
            1, 2, 3 -> dayChiIdx == 11 || dayChiIdx == 0 // Hợi, Tý
            4, 5, 6 -> dayChiIdx == 2 || dayChiIdx == 3  // Dần, Mão
            7, 8, 9 -> dayChiIdx == 4 || dayChiIdx == 10 || dayChiIdx == 1 || dayChiIdx == 7 // Thìn, Tuất, Sửu, Mùi
            else -> dayChiIdx == 8 || dayChiIdx == 9     // Thân, Dậu
        }
        if (mauThuongMatch) cat.add("Mẫu Thương")
        val thoiDucChi = when (m) {
            1, 2, 3 -> 6 // Xuân Ngọ
            4, 5, 6 -> 4 // Hạ Thìn
            7, 8, 9 -> 0 // Thu Tý
            else -> 2    // Đông Dần
        }
        if (dayChiIdx == thoiDucChi) cat.add("Thời Đức")
        val tuTuongMatch = when (m) {
            1, 2, 3 -> dayCanIdx == 2 || dayCanIdx == 3 // Bính, Đinh
            4, 5, 6 -> dayCanIdx == 4 || dayCanIdx == 5 // Mậu, Kỷ
            7, 8, 9 -> dayCanIdx == 8 || dayCanIdx == 9 // Nhâm, Quý
            else -> dayCanIdx == 0 || dayCanIdx == 1    // Giáp, Ất
        }
        if (tuTuongMatch) cat.add("Tứ Tương")
        val tuPheMatch = when (m) {
            1, 2, 3 -> dayPair == (6 to 8) || dayPair == (7 to 9)   // Canh Thân, Tân Dậu
            4, 5, 6 -> dayPair == (8 to 0) || dayPair == (9 to 11)  // Nhâm Tý, Quý Hợi
            7, 8, 9 -> dayPair == (0 to 2) || dayPair == (1 to 3)   // Giáp Dần, Ất Mão
            else -> dayPair == (2 to 6) || dayPair == (3 to 5)      // Bính Ngọ, Đinh Tỵ
        }
        if (tuPheMatch) hung.add("Tứ Phế")

        // 8) Nguyệt Ân, Thiên Nguyện, Phục Nhật (12 tháng Tiết khí)
        val nguyetAnCan = intArrayOf(2, 3, 6, 5, 4, 7, 8, 9, 6, 1, 0, 7)[m - 1]
        if (dayCanIdx == nguyetAnCan) cat.add("Nguyệt Ân")
        val thienNguyenTable = arrayOf(
            0 to 6, 0 to 10, 1 to 9, 2 to 0, 3 to 1, 4 to 6,
            0 to 2, 2 to 4, 7 to 3, 4 to 4, 0 to 0, 9 to 7
        )
        if (dayPair == thienNguyenTable[m - 1]) cat.add("Thiên Nguyện")
        val phucNhatMatch = when (m) {
            1, 7 -> dayCanIdx == 0 || dayCanIdx == 6
            2, 8 -> dayCanIdx == 1 || dayCanIdx == 7
            4, 10 -> dayCanIdx == 2 || dayCanIdx == 8
            5, 11 -> dayCanIdx == 3 || dayCanIdx == 9
            else -> dayCanIdx == 4 || dayCanIdx == 5
        }
        if (phucNhatMatch) hung.add("Phục Nhật")

        // 9) 8 thần sát bổ sung nguyên văn theo Khâm định Hiệp kỷ biện phương thư (Tập 1 & Tập 2)
        // Nguyệt Không (Tập 1 tr. 409): Dần/Ngọ/Tuất→Nhâm, Hợi/Mão/Mùi→Canh, Thân/Tý/Thìn→Bính, Tỵ/Dậu/Sửu→Giáp
        val nguyetKhongCan = when (mChi) {
            2, 6, 10 -> 8
            11, 3, 7 -> 6
            8, 0, 4 -> 2
            else -> 0
        }
        if (dayCanIdx == nguyetKhongCan) cat.add("Nguyệt Không")

        // Thiên Ân (Tập 1 tr. 411–412): Giáp Tý–Mậu Thìn (0..4), Kỷ Mão–Quý Mùi (15..19), Kỷ Dậu–Quý Sửu (45..49)
        var cycle60Day = 0
        while (cycle60Day < 60 && !(cycle60Day % 10 == dayCanIdx && cycle60Day % 12 == dayChiIdx)) {
            cycle60Day++
        }
        if (cycle60Day in 0..4 || cycle60Day in 15..19 || cycle60Day in 45..49) {
            cat.add("Thiên Ân")
        }

        // Sinh Khí (Tập 1 tr. 334): thường đóng sau Nguyệt kiến hai thời
        if (dayChiIdx == (mChi + 10) % 12) cat.add("Sinh Khí")

        // Huyết Chi (Tập 1 tr. 336): ngày Trực Bế
        if (dayChiIdx == (mChi + 11) % 12) hung.add("Huyết Chi")

        // Nguyệt Hư (Tập 1 tr. 498–499): tháng Giêng khởi Sửu, nghịch hành tứ quý
        val nguyetHuChi = intArrayOf(1, 10, 7, 4)[(m - 1) % 4]
        if (dayChiIdx == nguyetHuChi) hung.add("Nguyệt Hư")

        // Quy Kỵ (Tập 1 tr. 556): tứ mạnh tại Sửu, tứ trọng tại Dần, tứ quý tại Tý
        val quyKyChi = when (m) {
            1, 4, 7, 10 -> 1
            2, 5, 8, 11 -> 2
            else -> 0
        }
        if (dayChiIdx == quyKyChi) hung.add("Quy Kỵ")

        // Huyết Kỵ (Tập 1 tr. 482 & 529, đối chiếu Tập 2 cả 12 tháng): Sửu/Mùi/Dần/Thân/Mão/Dậu/Thìn/Tuất/Tỵ/Hợi/Ngọ/Tý
        val huyetKyChi = intArrayOf(1, 7, 2, 8, 3, 9, 4, 10, 5, 11, 6, 0)[m - 1]
        if (dayChiIdx == huyetKyChi) hung.add("Huyết Kỵ")

        // Địa Nang (Tập 1 tr. 545–548 & đối chiếu Tập 2): mỗi tháng 1 cặp nội/ngoại nạp giáp đối xung (+6)
        val diaNangTable = arrayOf(
            setOf(6 to 0, 6 to 6),   // T1 (Dần): Canh Tý, Canh Ngọ
            setOf(1 to 7, 1 to 1),   // T2 (Mão): Ất Mùi, Ất Sửu
            setOf(0 to 0, 0 to 6),   // T3 (Thìn): Giáp Tý, Giáp Ngọ
            setOf(5 to 3, 5 to 9),   // T4 (Tỵ): Kỷ Mão, Kỷ Dậu
            setOf(4 to 4, 4 to 10),  // T5 (Ngọ): Mậu Thìn, Mậu Tuất
            setOf(2 to 4, 2 to 10),  // T6 (Mùi): Bính Thìn, Bính Tuất
            setOf(2 to 2, 2 to 8),   // T7 (Thân): Bính Dần, Bính Thân
            setOf(3 to 3, 3 to 9),   // T8 (Dậu): Đinh Mão, Đinh Dậu
            setOf(4 to 4, 4 to 10),  // T9 (Tuất): Mậu Thìn, Mậu Tuất
            setOf(6 to 0, 6 to 6),   // T10 (Hợi): Canh Tý, Canh Ngọ
            setOf(7 to 1, 7 to 7),   // T11 (Tý): Tân Sửu, Tân Mùi
            setOf(1 to 3, 1 to 9)    // T12 (Sửu): Ất Mão, Ất Dậu
        )
        if (dayPair in diaNangTable[m - 1]) hung.add("Địa Nang")

        return cat.distinct() to hung.distinct()
    }

    /** Tính số Quái (Cung Phi Bát Trạch) từ năm sinh âm lịch và giới tính. */
    fun kuaNumber(lunarYear: Int, isMale: Boolean): Int {
        var s = lunarYear.toString().filter(Char::isDigit).sumOf { it - '0' }
        while (s >= 10) {
            s = s.toString().sumOf { it - '0' }
        }
        val k = if (isMale) {
            var r = 11 - s
            while (r > 9) r -= 9
            if (r == 5) 2 else r
        } else {
            var r = 4 + s
            while (r > 9) r -= 9
            if (r == 5) 8 else r
        }
        return if (k == 0) 9 else k
    }

    /** Số Quái gốc trước khi quy Ngũ trung (5) về Khôn (nam) / Cấn (nữ) — theo Bát-Trạch Minh-Cảnh. */
    fun rawKuaNumber(lunarYear: Int, isMale: Boolean): Int {
        var s = lunarYear.toString().filter(Char::isDigit).sumOf { it - '0' }
        while (s >= 10) {
            s = s.toString().sumOf { it - '0' }
        }
        var r = if (isMale) 11 - s else 4 + s
        while (r > 9) r -= 9
        return if (r == 0) 9 else r
    }

    /** Nhãn Cung Phi chuẩn Bát-Trạch Minh-Cảnh (phân biệt Khôn (5)/Khôn (2) và Cấn (5)/Cấn (8)). */
    fun batTrachPhiCungLabel(lunarYear: Int, isMale: Boolean): String {
        val raw = rawKuaNumber(lunarYear, isMale)
        return when {
            raw == 5 && isMale -> "Khôn (5 — Ngũ trung)"
            raw == 5 && !isMale -> "Cấn (5 — Ngũ trung)"
            raw == 2 && isMale -> "Khôn (2 — Nhì Khôn)"
            raw == 8 && !isMale -> "Cấn (8 — Bát Cấn)"
            else -> when (raw) {
                1 -> "Khảm (1)"
                2 -> "Khôn (2)"
                3 -> "Chấn (3)"
                4 -> "Tốn (4)"
                6 -> "Càn (6)"
                7 -> "Đoài (7)"
                8 -> "Cấn (8)"
                9 -> "Ly (9)"
                else -> "Khảm (1)"
            }
        }
    }

    /** Tuổi mụ (tuổi âm). */
    fun tuoiMu(birthYear: Int, targetYear: Int): Int = (targetYear - birthYear) + 1

    /** Kiểm tra Kim Lâu theo dư 9 của tuổi mụ (1: Thân, 3: Thê, 6: Tử, 8: Lục súc). */
    fun checkKimLau(tuoiMu: Int): String? = if (tuoiMu <= 0) null else when (tuoiMu % 9) {
        1 -> "Kim Lâu Thân"
        3 -> "Kim Lâu Thê"
        6 -> "Kim Lâu Tử"
        8 -> "Kim Lâu Súc"
        else -> null
    }

    /** Kiểm tra Hoang Ốc đúng phép đếm vòng 6 cung. */
    fun checkHoangOc(tuoiMu: Int): String {
        if (tuoiMu < 10) return "Chưa xét Hoang Ốc (tuổi mụ dưới 10)"
        val chuc = tuoiMu / 10
        val donVi = tuoiMu % 10
        val idx = (chuc - 1 + donVi) % 6
        return HOANG_OC[idx]
    }

    /** Kiểm tra thứ tự năm Tam Tai (0: không phạm, 1: năm 1/3 khởi, 2: năm 2/3 giữa, 3: năm 3/3 cuối). */
    fun tamTaiYearIndex(birthYear: Int, targetYear: Int): Int {
        val bChi = chiIndex(birthYear)
        val tChi = chiIndex(targetYear)
        val triplet = when (bChi) {
            8, 0, 4 -> listOf(2, 3, 4)   // Thân - Tý - Thìn -> Dần - Mão - Thìn
            2, 6, 10 -> listOf(8, 9, 10) // Dần - Ngọ - Tuất -> Thân - Dậu - Tuất
            5, 9, 1 -> listOf(11, 0, 1)  // Tỵ - Dậu - Sửu -> Hợi - Tý - Sửu
            else -> listOf(5, 6, 7)      // Hợi - Mão - Mùi -> Tỵ - Ngọ - Mùi
        }
        val idx = triplet.indexOf(tChi)
        return if (idx >= 0) idx + 1 else 0
    }

    /** Kiểm tra Tam Tai theo nhóm tam hợp năm sinh. */
    fun isTamTai(birthYear: Int, targetYear: Int): Boolean = tamTaiYearIndex(birthYear, targetYear) > 0

    /** Tra khóa Năm Vận-niên (chu kỳ 9 năm) theo Ngọc Hạp Chánh Tông từ tuổi mụ. */
    fun vanNienKey(tuoiMu: Int): String = if (tuoiMu <= 0) "" else when (((tuoiMu % 9) + 9) % 9) {
        1 -> "Cẩu cuồng phong"
        2 -> "Trư phùng hỏa"
        3 -> "Thử qui điền"
        4 -> "Long ngộ vân"
        5 -> "Xà ẩm tìn"
        6 -> "Mã bị đao"
        7 -> "Dương hồi ngạn"
        8 -> "Hầu thực quả"
        else -> "Kê giáp viên"
    }

    fun maxDaysInMonth(month: Int, year: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if ((year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)) 29 else 28
        else -> 30
    }
}
