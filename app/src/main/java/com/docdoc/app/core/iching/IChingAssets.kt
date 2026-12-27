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

/** Nạp đầy đủ dữ liệu 64 quẻ, Bát Quái, 6 hào vị & Bát Cung Thế/Ứng từ assets/iching_hexagrams.json. */
object IChingAssets {
    @Volatile private var jsonCache: JSONObject? = null
    @Volatile private var cache: Map<Int, IChingDetail>? = null
    @Volatile private var trigramCache: Map<String, IChingTrigram>? = null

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
            listOf(3, 4, 5)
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
}
