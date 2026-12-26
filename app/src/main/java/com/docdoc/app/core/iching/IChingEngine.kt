package com.docdoc.app

import java.security.SecureRandom

data class IChingCastResult(
    val linesBottomToTop: List<Int>,   // 6 = Lão âm, 7 = Thiếu dương, 8 = Thiếu âm, 9 = Lão dương
    val primaryBits: String,           // 6 ký tự '1' (dương) / '0' (âm), từ hào 1 (dưới) lên hào 6 (trên)
    val transformedBits: String,
    val movingLines: List<Int>,        // 1..6
    val primaryName: String,
    val transformedName: String
)

/**
 * Động cơ gieo quẻ Kinh Dịch 3 đồng xu thuần Android (chuyển từ www/iching.js).
 * Dùng SecureRandom để đảm bảo tính ngẫu nhiên công bằng.
 */
object IChingEngine {
    private val rng = SecureRandom()

    // Ánh xạ 64 quẻ theo 6 hào nhị phân (từ hào 1 dưới lên hào 6 trên: 1=dương, 0=âm)
    val HEXAGRAM_NAMES: Map<String, String> = mapOf(
        "111111" to "1. Thuần Càn", "000000" to "2. Thuần Khôn", "100010" to "3. Thủy Lôi Truân",
        "010001" to "4. Sơn Thủy Mông", "111010" to "5. Thủy Thiên Nhu", "010111" to "6. Thiên Thủy Tụng",
        "010000" to "7. Địa Thủy Sư", "000010" to "8. Thủy Địa Tỷ", "111011" to "9. Phong Thiên Tiểu Súc",
        "110111" to "10. Thiên Trạch Lý", "111000" to "11. Địa Thiên Thái", "000111" to "12. Thiên Địa Bĩ",
        "101111" to "13. Thiên Hỏa Đồng Nhân", "111101" to "14. Hỏa Thiên Đại Hữu", "001000" to "15. Địa Sơn Khiêm",
        "000100" to "16. Lôi Địa Dự", "100110" to "17. Trạch Lôi Tùy", "011001" to "18. Sơn Phong Cổ",
        "110000" to "19. Địa Trạch Lâm", "000011" to "20. Phong Địa Quán", "100101" to "21. Hỏa Lôi Phệ Hạp",
        "101001" to "22. Sơn Hỏa Bí", "000001" to "23. Sơn Địa Bác", "100000" to "24. Địa Lôi Phục",
        "100111" to "25. Thiên Lôi Vô Vọng", "111001" to "26. Sơn Thiên Đại Súc", "100001" to "27. Sơn Lôi Di",
        "011110" to "28. Trạch Phong Đại Quá", "010010" to "29. Thuần Khảm", "101101" to "30. Thuần Ly",
        "001110" to "31. Trạch Sơn Hàm", "011100" to "32. Lôi Phong Hằng", "001111" to "33. Thiên Sơn Độn",
        "111100" to "34. Lôi Thiên Đại Tráng", "000101" to "35. Hỏa Địa Tấn", "101000" to "36. Địa Hỏa Minh Di",
        "101011" to "37. Phong Hỏa Gia Nhân", "110101" to "38. Hỏa Trạch Khuê", "001010" to "39. Thủy Sơn Kiển",
        "010100" to "40. Lôi Thủy Giải", "110001" to "41. Sơn Trạch Tổn", "100011" to "42. Phong Lôi Ích",
        "111110" to "43. Trạch Thiên Quải", "011111" to "44. Thiên Phong Cấu", "000110" to "45. Trạch Địa Tụy",
        "011000" to "46. Địa Phong Thăng", "010110" to "47. Trạch Thủy Khốn", "011010" to "48. Thủy Phong Tỉnh",
        "101110" to "49. Trạch Hỏa Cách", "011101" to "50. Hỏa Phong Đỉnh", "100100" to "51. Thuần Chấn",
        "001001" to "52. Thuần Cấn", "001011" to "53. Phong Sơn Tiệm", "110100" to "54. Lôi Trạch Quy Muội",
        "101100" to "55. Lôi Hỏa Phong", "001101" to "56. Hỏa Sơn Lữ", "011011" to "57. Thuần Tốn",
        "110110" to "58. Thuần Đoài", "010011" to "59. Phong Thủy Hoán", "110010" to "60. Thủy Trạch Tiết",
        "110011" to "61. Phong Trạch Trung Phu", "001100" to "62. Lôi Sơn Tiểu Quá", "101010" to "63. Thủy Hỏa Ký Tế",
        "010101" to "64. Hỏa Thủy Vị Tế"
    )

    fun tossLineValue(): Int {
        // 3 đồng xu: mỗi mặt ngửa = 3, mặt sấp = 2 -> tổng 6, 7, 8 hoặc 9
        var sum = 0
        repeat(3) { sum += if (rng.nextBoolean()) 3 else 2 }
        return sum
    }

    fun castHexagram(): IChingCastResult {
        val lines = List(6) { tossLineValue() }
        val primary = buildString {
            lines.forEach { append(if (it == 7 || it == 9) '1' else '0') }
        }
        val transformed = buildString {
            lines.forEach { v ->
                val bit = when (v) {
                    6 -> '1'
                    9 -> '0'
                    7 -> '1'
                    else -> '0'
                }
                append(bit)
            }
        }
        val moving = lines.mapIndexedNotNull { idx, v -> if (v == 6 || v == 9) idx + 1 else null }
        return IChingCastResult(
            linesBottomToTop = lines,
            primaryBits = primary,
            transformedBits = transformed,
            movingLines = moving,
            primaryName = HEXAGRAM_NAMES[primary] ?: primary,
            transformedName = HEXAGRAM_NAMES[transformed] ?: transformed
        )
    }
}
