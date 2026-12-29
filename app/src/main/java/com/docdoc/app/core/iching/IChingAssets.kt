package com.docdoc.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class IChingDetail(
    val number: Int,
    val name: String,
    val han: String,
    val judgement: String,
    val image: String
)

data class IChingTrigram(
    val bits: String,
    val name: String,
    val han: String,
    val symbol: String,
    val element: String,
    val nature: String
)

data class IChingPalaceInfo(
    val palaceName: String,
    val stageName: String,
    val theLine: Int,
    val ungLine: Int
)

data class NgoTatToLine(
    val label: String,
    val am: String,
    val nghia: String,
    val han: String = "",
    val giaiNghia: String = ""
)

data class NgoTatToHexagram(
    val number: Int,
    val name: String,
    val thoanTuAm: String,
    val thoanTuNghia: String,
    val daiTuongAm: String,
    val daiTuongNghia: String,
    val lines: Map<Int, NgoTatToLine>,
    val dung: NgoTatToLine? = null,
    val hanTitle: String = "",
    val gioiThieu: String = "",
    val thoanTuHan: String = "",
    val thoanTuGiaiNghia: String = "",
    val daiTuongHan: String = "",
    val daiTuongGiaiNghia: String = ""
)

/** Nạp đầy đủ dữ liệu 64 quẻ, Bát Quái, 6 hào vị & Bát Cung Thế/Ứng từ assets/iching_hexagrams.json. */
object IChingAssets {
    @Volatile private var jsonCache: JSONObject? = null
    @Volatile private var cache: Map<Int, IChingDetail>? = null
    @Volatile private var trigramCache: Map<String, IChingTrigram>? = null
    @Volatile private var nttCache: Map<Int, NgoTatToHexagram>? = null

    private fun loadRoot(context: Context): JSONObject? {
        jsonCache?.let { return it }
        return try {
            val raw = context.assets.open("iching_hexagrams.json").bufferedReader(Charsets.UTF_8).readText()
            JSONObject(raw).also { jsonCache = it }
        } catch (_: Throwable) {
            null
        }
    }

    fun loadDetails(context: Context): Map<Int, IChingDetail> {
        cache?.let { return it }
        val out = linkedMapOf<Int, IChingDetail>()
        try {
            val arr = loadRoot(context)?.optJSONArray("hexagrams") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONArray(i) ?: continue
                val num = item.optInt(0, i + 1)
                out[num] = IChingDetail(
                    number = num,
                    name = item.optString(1, ""),
                    han = item.optString(2, ""),
                    judgement = item.optString(3, ""),
                    image = item.optString(4, "")
                )
            }
        } catch (_: Throwable) {}
        val sorted = out.entries.sortedBy { it.key }.associate { it.key to it.value }
        cache = sorted
        return sorted
    }

    fun allHexagramsSorted(context: Context): List<IChingDetail> =
        loadDetails(context).values.sortedBy { it.number }

    fun detailByName(context: Context, displayName: String): IChingDetail? {
        val num = displayName.substringBefore('.').trim().toIntOrNull() ?: return null
        return loadDetails(context)[num]
    }

    fun loadTrigrams(context: Context): Map<String, IChingTrigram> {
        trigramCache?.let { return it }
        val out = linkedMapOf<String, IChingTrigram>()
        val obj = loadRoot(context)?.optJSONObject("trigrams") ?: return out
        val keys = obj.keys()
        while (keys.hasNext()) {
            val bits = keys.next()
            val t = obj.optJSONObject(bits) ?: continue
            out[bits] = IChingTrigram(
                bits = bits,
                name = t.optString("name", ""),
                han = t.optString("han", ""),
                symbol = t.optString("symbol", ""),
                element = t.optString("element", ""),
                nature = t.optString("nature", "")
            )
        }
        trigramCache = out
        return out
    }

    fun trigramOf(context: Context, bits3: String): IChingTrigram? =
        loadTrigrams(context)[bits3]

    fun linePositionMeaning(context: Context, pos1to6: Int): String {
        val arr = loadRoot(context)?.optJSONArray("linePosMeaning") ?: return ""
        return arr.optString(pos1to6 - 1, "")
    }

    fun lineLabel(pos1to6: Int, isYang: Boolean): String {
        val numWord = when (pos1to6) {
            1 -> "Sơ"
            2 -> "Nhị"
            3 -> "Tam"
            4 -> "Tứ"
            5 -> "Ngũ"
            else -> "Thượng"
        }
        val yinYang = if (isYang) "Cửu" else "Lục"
        return if (pos1to6 == 1 || pos1to6 == 6) "$numWord $yinYang" else "$yinYang $numWord"
    }

    /** Tính Cung, giai đoạn (Thuần..Quy hồn) và cặp hào Thế/Ứng theo Bát Cung Lục Hào. */
    fun palaceTheUng(context: Context, primaryBits: String): IChingPalaceInfo? {
        if (primaryBits.length != 6) return null
        val root = loadRoot(context) ?: return null
        val stages = root.optJSONArray("palaceStage") ?: return null
        val theUngArr = root.optJSONArray("theUng") ?: return null
        val flipPatterns = listOf(
            emptyList(),
            listOf(0),
            listOf(0, 1),
            listOf(0, 1, 2),
            listOf(0, 1, 2, 3),
            listOf(0, 1, 2, 3, 4),
            listOf(0, 1, 2, 4),
            listOf(4)
        )
        fun flip(bits: String, idxs: List<Int>): String {
            val ch = bits.toCharArray()
            for (i in idxs) ch[i] = if (ch[i] == '1') '0' else '1'
            return String(ch)
        }
        for (pBits in listOf("111", "000", "100", "110", "010", "101", "001", "011")) {
            val base = pBits + pBits
            for (stage in 0..7) {
                if (flip(base, flipPatterns[stage]) == primaryBits) {
                    val pName = trigramOf(context, pBits)?.name ?: pBits
                    val sName = stages.optString(stage, "")
                    val pair = theUngArr.optJSONArray(stage)
                    val theL = pair?.optInt(0, 6) ?: 6
                    val ungL = pair?.optInt(1, 3) ?: 3
                    return IChingPalaceInfo(pName, sName, theL, ungL)
                }
            }
        }
        return null
    }

    /** Quẻ Hỗ (lấy hào 2,3,4 làm hạ quái và hào 3,4,5 làm thượng quái; bits từ hào 1 dưới lên hào 6 trên). */
    fun nuclearBits(bits: String): String {
        if (bits.length != 6) return ""
        return "${bits[1]}${bits[2]}${bits[3]}${bits[2]}${bits[3]}${bits[4]}"
    }

    /** Quẻ Thác (Bàng Thông / Đối Quái): đảo toàn bộ hào âm ↔ dương. */
    fun oppositeBits(bits: String): String {
        if (bits.length != 6) return ""
        return buildString(6) {
            for (c in bits) append(if (c == '1') '0' else '1')
        }
    }

    /** Quẻ Tông (Phức Quái / Lật Ngược): đảo ngược thứ tự 6 hào từ trên xuống dưới. */
    fun reverseBits(bits: String): String {
        if (bits.length != 6) return ""
        return bits.reversed()
    }

    /** Tính Lục Thân từ Ngũ Hành cung quẻ và Ngũ Hành của hào Nạp Giáp. */
    fun lucThan(palaceElement: String, lineElement: String): String {
        if (palaceElement == lineElement) return "Huynh Đệ"
        val generates = mapOf(
            "Mộc" to "Hỏa", "Hỏa" to "Thổ", "Thổ" to "Kim", "Kim" to "Thủy", "Thủy" to "Mộc"
        )
        val controls = mapOf(
            "Mộc" to "Thổ", "Thổ" to "Thủy", "Thủy" to "Hỏa", "Hỏa" to "Kim", "Kim" to "Mộc"
        )
        return when {
            generates[lineElement] == palaceElement -> "Phụ Mẫu"
            generates[palaceElement] == lineElement -> "Tử Tôn"
            controls[lineElement] == palaceElement -> "Quan Quỷ"
            controls[palaceElement] == lineElement -> "Thê Tài"
            else -> ""
        }
    }

    /** Tính 6 Lục Thú (từ hào 1 dưới lên hào 6 trên) theo Thiên Can ngày (0=Giáp..9=Quý). */
    fun lucThuForLines(dayStemIdx0To9: Int): List<String> {
        val order = listOf("Thanh Long", "Chu Tước", "Câu Trần", "Đằng Xà", "Bạch Hổ", "Huyền Vũ")
        val start = when (((dayStemIdx0To9 % 10) + 10) % 10) {
            0, 1 -> 0 // Giáp, Ất -> Thanh Long
            2, 3 -> 1 // Bính, Đinh -> Chu Tước
            4 -> 2    // Mậu -> Câu Trần
            5 -> 3    // Kỷ -> Đằng Xà
            6, 7 -> 4 // Canh, Tân -> Bạch Hổ
            else -> 5 // Nhâm, Quý -> Huyền Vũ
        }
        return List(6) { i -> order[(start + i) % 6] }
    }

    /**
     * Quy tắc đọc hào động cổ truyền (Chu Hy — Dịch Học Khởi Mông, 0→6 hào động).
     * Giúp người dùng biết chính xác nên xem Quái Từ hay Hào nào của quẻ chủ / quẻ biến.
     */
    fun movingLineRule(movingLines: List<Int>, primaryBits: String): String {
        val sorted = movingLines.distinct().sorted()
        val staticLines = (1..6).filter { it !in sorted }
        return when (sorted.size) {
            0 -> "Không có hào động: xem Quái Từ (Thoán Từ) của quẻ chủ."
            1 -> "1 hào động (hào ${sorted[0]}): xem Hào Từ hào ${sorted[0]} của quẻ chủ."
            2 -> "2 hào động (hào ${sorted[0]}, ${sorted[1]}): xem 2 hào động của quẻ chủ, lấy hào trên (hào ${sorted[1]}) làm chính."
            3 -> "3 hào động: xem Quái Từ của cả quẻ chủ (việc hiện tại) và quẻ biến (xu hướng sắp tới)."
            4 -> "4 hào động (tĩnh: hào ${staticLines.joinToString(", ")}): xem 2 hào tĩnh của quẻ biến, lấy hào dưới (hào ${staticLines.first()}) làm chính."
            5 -> "5 hào động (tĩnh: hào ${staticLines.first()}): xem Hào Từ hào tĩnh duy nhất (hào ${staticLines.first()}) của quẻ biến."
            6 -> when (primaryBits) {
                "111111" -> "6 hào động quẻ Thuần Càn: xem lời Dụng Cửu (quần long vô thủ, cát)."
                "000000" -> "6 hào động quẻ Thuần Khôn: xem lời Dụng Lục (lợi vĩnh trinh)."
                else -> "6 hào đều động: xem Quái Từ (Thoán Từ) của quẻ biến."
            }
            else -> ""
        }
    }

    /** Nạp toàn văn 64 quẻ (Thoán Từ, Đại Tượng, 384 Hào Từ, Dụng Cửu/Dụng Lục) từ assets/iching_ngo_tat_to.json (Ngô Tất Tố). */
    fun loadNgoTatTo(context: Context): Map<Int, NgoTatToHexagram> {
        nttCache?.let { return it }
        val out = linkedMapOf<Int, NgoTatToHexagram>()
        try {
            val raw = context.assets.open("iching_ngo_tat_to.json").bufferedReader(Charsets.UTF_8).readText()
            val root = JSONObject(raw).optJSONObject("hexagrams") ?: return out
            for (num in 1..64) {
                val obj = root.optJSONObject(num.toString()) ?: continue
                val linesObj = obj.optJSONObject("lines")
                val lineMap = linkedMapOf<Int, NgoTatToLine>()
                if (linesObj != null) {
                    for (pos in 1..6) {
                        val lo = linesObj.optJSONObject(pos.toString()) ?: continue
                        lineMap[pos] = NgoTatToLine(
                            label = lo.optString("label", ""),
                            am = lo.optString("am", ""),
                            nghia = lo.optString("nghia", ""),
                            han = lo.optString("han", ""),
                            giaiNghia = lo.optString("giaiNghia", "")
                        )
                    }
                }
                val dungObj = obj.optJSONObject("dung")
                val dung = if (dungObj != null) {
                    NgoTatToLine(
                        label = dungObj.optString("label", ""),
                        am = dungObj.optString("am", ""),
                        nghia = dungObj.optString("nghia", ""),
                        han = dungObj.optString("han", ""),
                        giaiNghia = dungObj.optString("giaiNghia", "")
                    )
                } else null
                out[num] = NgoTatToHexagram(
                    number = obj.optInt("number", num),
                    name = obj.optString("name", ""),
                    thoanTuAm = obj.optString("thoanTuAm", ""),
                    thoanTuNghia = obj.optString("thoanTuNghia", ""),
                    daiTuongAm = obj.optString("daiTuongAm", ""),
                    daiTuongNghia = obj.optString("daiTuongNghia", ""),
                    lines = lineMap,
                    dung = dung,
                    hanTitle = obj.optString("hanTitle", ""),
                    gioiThieu = obj.optString("gioiThieu", ""),
                    thoanTuHan = obj.optString("thoanTuHan", ""),
                    thoanTuGiaiNghia = obj.optString("thoanTuGiaiNghia", ""),
                    daiTuongHan = obj.optString("daiTuongHan", ""),
                    daiTuongGiaiNghia = obj.optString("daiTuongGiaiNghia", "")
                )
            }
        } catch (_: Throwable) {}
        nttCache = out
        return out
    }

    fun ngoTatToHexagram(context: Context, hexNumber1To64: Int): NgoTatToHexagram? =
        loadNgoTatTo(context)[hexNumber1To64]

    fun ngoTatToLine(context: Context, hexNumber1To64: Int, line1To6: Int): NgoTatToLine? =
        loadNgoTatTo(context)[hexNumber1To64]?.lines?.get(line1To6)
}
