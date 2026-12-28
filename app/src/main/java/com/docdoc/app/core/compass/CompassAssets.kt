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

        val kvKey = CompassDirections.khongVongKey(norm)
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

        val xsText = xuyenSonSummaryForDegree(context, norm)
        val tdText = thauDiaSummaryForDegree(context, norm)
        val refText = "Nguồn cổ thư chính thống: La Kinh Thấu Giải (Vương Đạo Hanh, 1823; bản Võ Văn Ba / Tuệ Minh, NXB Hồng Đức & bản giảng Vũ Giới - Phong Thủy Liên Hoa) · Dương Trạch Tam Yếu (Triệu Cửu Phong, 1786) · Bát Trạch Minh Cảnh (Cố Ngô Tự; bản dịch Phan Sáng, NXB Hồng Đức)."

        return listOf(qText, "$sonText ($sonGloss)", toaHuongText, pkText, xsText, tdText, tnText, kvText, termText, refText)
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }

    /** Tra Xuyên Sơn 72 Long tại góc phương vị (mỗi ô 5° bắt đầu từ Tý 352,5°). */
    fun xuyenSonSummaryForDegree(context: Context, azimuthDeg: Int): String {
        val arr = loadRoot(context)?.optJSONArray("xuyenSon72Long") ?: return ""
        if (arr.length() != 72) return ""
        val shifted = CompassDirections.normalizeDeg(azimuthDeg.toDouble() + 7.5)
        val idx = (shifted / 5.0).toInt().coerceIn(0, 71)
        val o = arr.optJSONObject(idx) ?: return ""
        val label = o.optString("label")
        val range = o.optString("rangeDeg")
        val napAm = o.optString("napAm")
        val note = o.optString("note")
        return if (o.optBoolean("isEmptyVoid")) {
            "Xuyên Sơn 72 Long (#${idx + 1}, $range): $label — $note"
        } else {
            "Xuyên Sơn 72 Long (#${idx + 1}, $range): $label · $napAm — $note"
        }
    }

    /** Tra Thấu Địa 60 Long tại góc phương vị (mỗi long 6° trên vòng 360°). */
    fun thauDiaSummaryForDegree(context: Context, azimuthDeg: Int): String {
        val arr = loadRoot(context)?.optJSONArray("thauDia60Long") ?: return ""
        if (arr.length() != 60) return ""
        val shifted = CompassDirections.normalizeDeg(azimuthDeg.toDouble() + 7.5)
        val idx = (shifted / 6.0).toInt().coerceIn(0, 59)
        val o = arr.optJSONObject(idx) ?: return ""
        return "Thấu Địa 60 Long (#${o.optInt("index")}): ${o.optString("name")} · ${o.optString("napAm")} (${o.optString("element")}) — ${o.optString("status")}."
    }

    /** Lấy danh sách mô tả trọn bộ 36 tầng La Kinh Tam Hợp (Vương Đạo Hanh, 1823). */
    fun laKinh36Layers(context: Context): List<String> {
        val arr = loadRoot(context)?.optJSONArray("laKinh36Layers") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add("Tầng ${o.optInt("layer")}: ${o.optString("name")} — ${o.optString("usage")}. ${o.optString("detail")}")
            }
        }
    }

    /** Lấy thông tin Nhị Thập Bát Tú theo chỉ số 0..27. */
    fun nhiThapBatTuAt(context: Context, index0To27: Int): String {
        val arr = loadRoot(context)?.optJSONArray("nhiThapBatTuDeg") ?: return ""
        if (arr.length() != 28) return ""
        val idx = ((index0To27 % 28) + 28) % 28
        val o = arr.optJSONObject(idx) ?: return ""
        return "Sao ${o.optString("name")} (${o.optString("element")} ${o.optString("animal")}, ${o.optString("nature")}) · ${o.optString("direction")} — ${o.optString("meaning")}"
    }

    fun starDetail(context: Context, starName: String): String {
        val root = loadRoot(context) ?: return ""
        val obj = root.optJSONObject("starDetail")?.optJSONObject(starName) ?: return ""
        val desc = obj.optString("desc", "").ifBlank { obj.optString("meaning", "") }
        val tip = obj.optString("tip", "")
        return listOf(desc, tip).filter { it.isNotBlank() }.joinToString(" ")
    }
}
