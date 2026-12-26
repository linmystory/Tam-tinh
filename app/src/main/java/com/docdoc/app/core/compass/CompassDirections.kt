package com.docdoc.app

data class CompassDirectionInfo(
    val index: Int,
    val name: String,
    val trigram: String,
    val element: String,
    val centerDeg: Int
)

/**
 * Quy đổi góc phương vị sang 8 hướng chính và 24 sơn hướng cổ điển (chuyển từ www/compass.js).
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

    // 24 sơn bắt đầu từ Tý (352.5°..7.5°), mỗi sơn 15°
    val TWENTY_FOUR_MOUNTAINS = listOf(
        "Tý", "Quý", "Sửu", "Cấn", "Dần", "Giáp",
        "Mão", "Ất", "Thìn", "Tốn", "Tỵ", "Bính",
        "Ngọ", "Đinh", "Mùi", "Khôn", "Thân", "Canh",
        "Dậu", "Tân", "Tuất", "Càn", "Hợi", "Nhâm"
    )

    fun normalizeDeg(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0

    fun directionOf(azimuthDeg: Int): CompassDirectionInfo {
        val norm = normalizeDeg(azimuthDeg.toDouble())
        val idx = (((norm + 22.5) / 45.0).toInt()) % 8
        return EIGHT_DIRECTIONS[idx]
    }

    fun mountainOf(azimuthDeg: Int): String {
        val norm = normalizeDeg(azimuthDeg.toDouble())
        val idx = (((norm + 7.5) / 15.0).toInt()) % 24
        return TWENTY_FOUR_MOUNTAINS[idx]
    }

    fun describeForSpeech(azimuthDeg: Int): String {
        val d = directionOf(azimuthDeg)
        val m = mountainOf(azimuthDeg)
        return "Hướng ${d.name}, sơn $m, $azimuthDeg độ, quẻ ${d.trigram}, hành ${d.element}."
    }
}
