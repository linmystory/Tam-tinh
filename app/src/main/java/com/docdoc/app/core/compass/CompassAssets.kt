package com.docdoc.app

import android.content.Context
import org.json.JSONObject
import kotlin.math.abs

/**
 * Nạp nguyên văn dữ liệu phong thủy 24 sơn, Bát Quái & Không Vong
 * từ assets/compass_fengshui.json (khớp 100% www/compass.js).
 */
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
        val norm = ((azimuthDeg % 360) + 360) % 360
        val dir = CompassDirections.directionOf(norm)
        val mountain = CompassDirections.mountainOf(norm)

        val quaiArr = root.optJSONArray("quaiInfo")
        val quaiObj = quaiArr?.optJSONObject(dir.index)
        val qRange = quaiObj?.optString("range", "").orEmpty()
        val qText = if (quaiObj != null) {
            "Quẻ ${quaiObj.optString("name")} (${quaiObj.optString("element")}) · $qRange"
        } else {
            "Quẻ ${dir.trigram} (${dir.element})"
        }

        val sonsObj = root.optJSONObject("sons24")
        val sonMeta = sonsObj?.optJSONArray(mountain)
        val sonText = if (sonMeta != null && sonMeta.length() >= 2) {
            "Sơn $mountain: ${sonMeta.optString(0)} · ${sonMeta.optString(1)}"
        } else {
            "Sơn $mountain"
        }

        // Tính độ lệch tâm sơn (mỗi sơn 15°, tâm tại k*15°)
        val posInSon = ((norm.toDouble() + 7.5) % 15.0)
        val drift = abs(posInSon - 7.5)
        val kvKey = when {
            drift <= 3.0 -> "chinh"
            drift <= 4.5 -> "kiem"
            drift <= 6.0 -> "sat"
            drift <= 7.0 -> "tieu"
            else -> "dai"
        }
        val kvObj = root.optJSONObject("kvDetail")
        val kvText = kvObj?.optString(kvKey, "")?.takeIf { it.isNotBlank() }
            ?: kvObj?.optString("dai", "").orEmpty()

        val toaDeg = CompassDirections.toaDegOf(norm)
        val toaSon = CompassDirections.mountainOf(toaDeg)
        val toaDir = CompassDirections.directionOf(toaDeg)
        val toaHuongText = "Tọa – Hướng: Hướng $mountain (${dir.name}, $norm°) — Tọa $toaSon (${toaDir.name}, $toaDeg°)"

        val pk = CompassDirections.phanKimOf(norm.toDouble())
        val shifted = CompassDirections.normalizeDeg(norm.toDouble() + 7.5)
        val subIdx = ((shifted % 15.0) / 3.0).toInt().coerceIn(0, 4)
        val sonGloss = CompassDirections.glossForMountain(mountain)
        val pkGloss = CompassDirections.phanKimGlossary(subIdx)
        val pkText = "120 Phân Kim (#${pk.index120}): ${pk.label} — ${pk.status}. $pkGloss"

        val tn = CompassDirections.threeNeedlesOf(norm.toDouble())
        val tnText = "Tam châm La Kinh: Địa bàn ${tn.diaBan} · Nhân bàn ${tn.nhanBan} · Thiên bàn ${tn.thienBan}. " +
            CompassDirections.threeNeedlesGlossary()
        val termText = CompassDirections.compassTermsSummary()

        val refText = "Nguồn cổ thư chính thống: La Kinh Thấu Giải (Vương Đạo Hanh, 1823; bản Võ Văn Ba / Tuệ Minh, NXB Hồng Đức) · Dương Trạch Tam Yếu (Triệu Cửu Phong, 1786) · Bát Trạch Minh Cảnh (Cố Ngô Tự; bản dịch Phan Sáng, NXB Hồng Đức)."

        return listOf(qText, "$sonText ($sonGloss)", toaHuongText, pkText, tnText, kvText, termText, refText)
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }

    fun starDetail(context: Context, starName: String): String {
        val root = loadRoot(context) ?: return ""
        val obj = root.optJSONObject("starDetail")?.optJSONObject(starName) ?: return ""
        val desc = obj.optString("desc", "").ifBlank { obj.optString("meaning", "") }
        val tip = obj.optString("tip", "")
        return listOf(desc, tip).filter { it.isNotBlank() }.joinToString(" ")
    }
}
