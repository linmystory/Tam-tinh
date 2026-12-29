package com.docdoc.app

import android.content.Context
import org.json.JSONObject

/**
 * Dữ liệu chuẩn trích lập từ Khâm định Hiệp kỷ biện phương thư (Tập 1 & 2, NXB Mũi Cà Mau 1998)
 * nạp từ assets/hiep_ky_almanac.json, tách bạch rõ ràng giữa hệ thống chính thống Hiệp kỷ
 * và các ngày kỵ dân gian / Ngọc Hạp Ký (theo tinh thần Quyển 36 - Biện ngụy).
 */
data class HiepKyThanSatMeta(
    val name: String,
    val type: String,   // "cat" | "hung"
    val source: String, // "Hiệp kỷ chính thống" | "Dân gian / Ngọc Hạp Ký"
    val desc: String
)

data class HiepKyDungSuRule(
    val id: String,
    val label: String,
    val nghi: List<String>,
    val ki: List<String>,
    val note: String
)

data class HiepKyHyThanInfo(
    val direction: String,
    val hour: String,
    val source: String
)

data class HiepKyAlmanacData(
    val metaTitle: String,
    val metaNote: String,
    val hyThanByCan: Map<String, HiepKyHyThanInfo>,
    val cheSatRules: List<String>,
    val bienNguyNotes: Map<String, String>,
    val thanSatMeta: Map<String, HiepKyThanSatMeta>,
    val dungSuRules: List<HiepKyDungSuRule>
)

object HiepKyAssets {
    @Volatile
    private var cached: HiepKyAlmanacData? = null

    fun load(context: Context): HiepKyAlmanacData {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val jsonText = context.assets.open("hiep_ky_almanac.json")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            val parsed = parse(jsonText)
            cached = parsed
            return parsed
        }
    }

    fun parse(jsonText: String): HiepKyAlmanacData {
        val root = JSONObject(jsonText)
        val metaObj = root.optJSONObject("meta") ?: JSONObject()
        val metaTitle = metaObj.optString("title", "Khâm định Hiệp kỷ biện phương thư")
        val metaNote = metaObj.optString("note", "")

        val hyMap = linkedMapOf<String, HiepKyHyThanInfo>()
        val hyObj = root.optJSONObject("hy_than_by_can")
        if (hyObj != null) {
            val keys = hyObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = hyObj.optJSONObject(k) ?: continue
                hyMap[k] = HiepKyHyThanInfo(
                    direction = o.optString("direction", ""),
                    hour = o.optString("hour", ""),
                    source = o.optString("source", "")
                )
            }
        }

        val cheSat = mutableListOf<String>()
        val cheArr = root.optJSONArray("che_sat_rules")
        if (cheArr != null) {
            for (i in 0 until cheArr.length()) {
                val s = cheArr.optString(i, "")
                if (s.isNotBlank()) cheSat.add(s)
            }
        }

        val bnMap = linkedMapOf<String, String>()
        val bnObj = root.optJSONObject("bien_nguy_notes")
        if (bnObj != null) {
            val keys = bnObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                bnMap[k] = bnObj.optString(k, "")
            }
        }

        val tsMap = linkedMapOf<String, HiepKyThanSatMeta>()
        val tsObj = root.optJSONObject("than_sat_meta")
        if (tsObj != null) {
            val keys = tsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = tsObj.optJSONObject(k) ?: continue
                tsMap[k] = HiepKyThanSatMeta(
                    name = k,
                    type = o.optString("type", "hung"),
                    source = o.optString("source", "Hiệp kỷ chính thống"),
                    desc = o.optString("desc", "")
                )
            }
        }

        val dsList = mutableListOf<HiepKyDungSuRule>()
        val dsArr = root.optJSONArray("dung_su")
        if (dsArr != null) {
            for (i in 0 until dsArr.length()) {
                val o = dsArr.optJSONObject(i) ?: continue
                val nghi = mutableListOf<String>()
                o.optJSONArray("nghi")?.let { a ->
                    for (j in 0 until a.length()) {
                        val s = a.optString(j, "")
                        if (s.isNotBlank()) nghi.add(s)
                    }
                }
                val ki = mutableListOf<String>()
                o.optJSONArray("ki")?.let { a ->
                    for (j in 0 until a.length()) {
                        val s = a.optString(j, "")
                        if (s.isNotBlank()) ki.add(s)
                    }
                }
                dsList.add(
                    HiepKyDungSuRule(
                        id = o.optString("id", ""),
                        label = o.optString("label", ""),
                        nghi = nghi,
                        ki = ki,
                        note = o.optString("note", "")
                    )
                )
            }
        }

        return HiepKyAlmanacData(
            metaTitle = metaTitle,
            metaNote = metaNote,
            hyThanByCan = hyMap,
            cheSatRules = cheSat,
            bienNguyNotes = bnMap,
            thanSatMeta = tsMap,
            dungSuRules = dsList
        )
    }
}
