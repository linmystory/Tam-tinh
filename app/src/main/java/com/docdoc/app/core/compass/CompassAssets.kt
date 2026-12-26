package com.docdoc.app

import android.content.Context
import org.json.JSONObject

/** Nạp nguyên văn giải nghĩa 24 sơn & phong thủy Bát Trạch từ assets/compass_fengshui.json. */
object CompassAssets {
    @Volatile
    private var cache: JSONObject? = null

    fun loadRoot(context: Context): JSONObject? {
        cache?.let { return it }
        return try {
            val raw = context.assets.open("compass_fengshui.json").bufferedReader(Charsets.UTF_8).readText()
            JSONObject(raw).also { cache = it }
        } catch (_: Throwable) {
            null
        }
    }

    fun explainForDegree(context: Context, azimuthDeg: Int): String {
        val root = loadRoot(context) ?: return ""
        val arr = root.optJSONArray("sons24") ?: return ""
        val idx = ((((azimuthDeg % 360) + 360) % 360) / 15).coerceIn(0, (arr.length() - 1).coerceAtLeast(0))
        val obj = arr.optJSONObject(idx) ?: return ""
        val range = obj.optString("range", "")
        val info = obj.optString("info", "")
        return listOf(range, info).filter { it.isNotBlank() }.joinToString(" — ")
    }
}
