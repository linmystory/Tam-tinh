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

/** Nạp nguyên văn dữ liệu giải nghĩa 64 quẻ từ assets/iching_hexagrams.json. */
object IChingAssets {
    @Volatile
    private var cache: Map<Int, IChingDetail>? = null

    fun loadDetails(context: Context): Map<Int, IChingDetail> {
        cache?.let { return it }
        val out = mutableMapOf<Int, IChingDetail>()
        try {
            val raw = context.assets.open("iching_hexagrams.json").bufferedReader(Charsets.UTF_8).readText()
            val arr = JSONObject(raw).optJSONArray("hexagrams") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONArray(i) ?: continue
                val num = item.optInt(0, i + 1)
                val name = item.optString(1, "")
                val han = item.optString(2, "")
                val judgement = item.optString(3, "")
                val image = item.optString(4, "")
                out[num] = IChingDetail(num, name, han, judgement, image)
            }
        } catch (_: Throwable) {}
        cache = out
        return out
    }

    fun detailByName(context: Context, displayName: String): IChingDetail? {
        val num = displayName.substringBefore('.').trim().toIntOrNull() ?: return null
        return loadDetails(context)[num]
    }
}
