package com.docdoc.app

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

enum class SunMoonRegion(
    val id: String,
    val label: String,
    val shortLabel: String,
    val latDeg: Double,
    val lonDeg: Double
) {
    BAC("bac", "Miền Bắc (Hà Nội)", "Miền Bắc", 21.0285, 105.8542),
    TRUNG("trung", "Miền Trung (Đà Nẵng)", "Miền Trung", 16.0544, 108.2022),
    NAM("nam", "Miền Nam (TP.HCM)", "Miền Nam", 10.8231, 106.6297);

    companion object {
        const val PREF_KEY = "compass_sun_moon_region"
        fun fromId(id: String?): SunMoonRegion =
            entries.firstOrNull { it.id == id } ?: TRUNG
    }
}

data class CelestialPos(
    val azimuthDeg: Int,
    val altitudeDeg: Int,
    val directionName: String,
    val isAboveHorizon: Boolean
)

data class RiseSetEvent(
    val minutesOfDay: Int,
    val azimuthDeg: Int,
    val directionName: String
)

data class SunMoonSnapshot(
    val region: SunMoonRegion,
    val hour: Int,
    val minute: Int,
    val sunNow: CelestialPos,
    val sunrise: RiseSetEvent?,
    val sunset: RiseSetEvent?,
    val solarNoonMinutes: Int,
    val solarNoonAltDeg: Int,
    val moonNow: CelestialPos,
    val moonRise: RiseSetEvent?,
    val moonSet: RiseSetEvent?,
    val moonIlluminationPct: Int,
    val moonPhaseName: String,
    val sunlightAdvice: String
)

/**
 * Tính toán thiên văn ngoại tuyến (UTC+7, không cần GPS, không cần quyền vị trí):
 * - Mặt Trời: công thức NOAA Solar Position Algorithm.
 * - Mặt Trăng: công thức gần đúng Meeus (phương vị, độ cao, pha trăng, mọc/lặn).
 */
object SunMoonCalculator {
    private val VN_TZ: TimeZone = TimeZone.getTimeZone("GMT+07:00")
    private const val TZ_HOURS = 7.0
    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI

    fun compute(
        region: SunMoonRegion,
        headingDeg: Int,
        cal: Calendar = Calendar.getInstance(VN_TZ)
    ): SunMoonSnapshot {
        val localCal = (cal.clone() as Calendar).apply { timeZone = VN_TZ }
        val year = localCal.get(Calendar.YEAR)
        val month = localCal.get(Calendar.MONTH) + 1
        val day = localCal.get(Calendar.DAY_OF_MONTH)
        val hour = localCal.get(Calendar.HOUR_OF_DAY)
        val minute = localCal.get(Calendar.MINUTE)
        val minutesNow = hour * 60 + minute

        val sunNow = solarPosition(year, month, day, minutesNow.toDouble(), region)
        val (sunrise, sunset, noonMin, noonAlt) = solarEvents(year, month, day, region)

        val jdNow = julianDayUtc(year, month, day, (minutesNow / 60.0) - TZ_HOURS)
        val moonNowRaw = moonAltAzAndPhase(jdNow, region)
        val moonNow = toCelestialPos(moonNowRaw.azimuthDeg, moonNowRaw.altitudeDeg)
        val (moonRise, moonSet) = moonRiseAndSet(year, month, day, region)

        val advice = sunlightAdviceForHeading(headingDeg)

        return SunMoonSnapshot(
            region = region,
            hour = hour,
            minute = minute,
            sunNow = sunNow,
            sunrise = sunrise,
            sunset = sunset,
            solarNoonMinutes = noonMin,
            solarNoonAltDeg = noonAlt,
            moonNow = moonNow,
            moonRise = moonRise,
            moonSet = moonSet,
            moonIlluminationPct = (moonNowRaw.illumination * 100.0).roundToInt().coerceIn(0, 100),
            moonPhaseName = moonPhaseLabel(moonNowRaw.phaseAngleDeg),
            sunlightAdvice = advice
        )
    }

    fun formatTime(minutesOfDay: Int): String {
        val m = ((minutesOfDay % 1440) + 1440) % 1440
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
    }

    fun formatTimeSpeech(minutesOfDay: Int): String {
        val m = ((minutesOfDay % 1440) + 1440) % 1440
        val h = m / 60
        val min = m % 60
        return if (min == 0) "$h giờ" else "$h giờ $min phút"
    }

    fun buildSpeechSummary(snapshot: SunMoonSnapshot, headingDeg: Int): String = buildString {
        append("Hướng nắng và Mặt Trăng tại ${snapshot.region.label}. ")
        val sunState = if (snapshot.sunNow.isAboveHorizon) {
            "đang ở hướng ${snapshot.sunNow.directionName}, ${snapshot.sunNow.azimuthDeg} độ, cao ${snapshot.sunNow.altitudeDeg} độ so với đường chân trời"
        } else {
            "hiện đã ở dưới đường chân trời"
        }
        append("Lúc ${formatTimeSpeech(snapshot.hour * 60 + snapshot.minute)}, Mặt Trời $sunState. ")
        if (snapshot.sunrise != null) {
            append("Mặt Trời mọc lúc ${formatTimeSpeech(snapshot.sunrise.minutesOfDay)} ở hướng ${snapshot.sunrise.directionName}, ${snapshot.sunrise.azimuthDeg} độ. ")
        }
        if (snapshot.sunset != null) {
            append("Mặt Trời lặn lúc ${formatTimeSpeech(snapshot.sunset.minutesOfDay)} ở hướng ${snapshot.sunset.directionName}, ${snapshot.sunset.azimuthDeg} độ. ")
        }
        append("Mặt Trăng hôm nay là ${snapshot.moonPhaseName}, sáng khoảng ${snapshot.moonIlluminationPct} phần trăm. ")
        val moonState = if (snapshot.moonNow.isAboveHorizon) {
            "đang ở hướng ${snapshot.moonNow.directionName}, ${snapshot.moonNow.azimuthDeg} độ, cao ${snapshot.moonNow.altitudeDeg} độ"
        } else {
            "hiện đang ở dưới đường chân trời"
        }
        append("Mặt Trăng $moonState. ")
        if (snapshot.moonRise != null) {
            append("Trăng mọc lúc ${formatTimeSpeech(snapshot.moonRise.minutesOfDay)} ở hướng ${snapshot.moonRise.directionName}. ")
        }
        if (snapshot.moonSet != null) {
            append("Trăng lặn lúc ${formatTimeSpeech(snapshot.moonSet.minutesOfDay)} ở hướng ${snapshot.moonSet.directionName}. ")
        }
        val hNorm = ((headingDeg % 360) + 360) % 360
        append("Đối chiếu hướng đang đo $hNorm độ: ${snapshot.sunlightAdvice}")
    }

    fun sunlightAdviceForHeading(headingDeg: Int): String {
        val h = ((headingDeg % 360) + 360) % 360
        return when {
            h in 60..120 ->
                "hướng nghiêng về phía Đông, thường đón nắng sớm dịu nhẹ và mát hơn vào buổi chiều."
            h in 240..300 ->
                "hướng nghiêng về phía Tây, cần lưu ý nắng chiều chiếu trực tiếp, nhất là các tháng nắng nóng."
            h in 121..239 ->
                "hướng nghiêng về phía Nam, thường đón gió mát và ít bị nắng gắt trực diện vào buổi chiều."
            else ->
                "hướng nghiêng về phía Bắc, ít nắng chiếu trực tiếp vào mặt tiền nên thường dịu mát hơn."
        }
    }

    private fun toCelestialPos(azimuthDeg: Double, altitudeDeg: Double): CelestialPos {
        val az = (((azimuthDeg.roundToInt() % 360) + 360) % 360)
        val alt = altitudeDeg.roundToInt().coerceIn(-90, 90)
        return CelestialPos(
            azimuthDeg = az,
            altitudeDeg = alt,
            directionName = CompassDirections.directionOf(az).name,
            isAboveHorizon = altitudeDeg >= 0.0
        )
    }

    private fun solarPosition(
        year: Int,
        month: Int,
        day: Int,
        minutesLocal: Double,
        region: SunMoonRegion
    ): CelestialPos {
        val jd = julianDayUtc(year, month, day, (minutesLocal / 60.0) - TZ_HOURS)
        val (az, alt) = solarAltAz(jd, region.latDeg, region.lonDeg)
        return toCelestialPos(az, alt)
    }

    private data class SolarDayEventsRaw(
        val sunrise: RiseSetEvent?,
        val sunset: RiseSetEvent?,
        val noonMinutes: Int,
        val noonAltDeg: Int
    )

    private fun solarEvents(
        year: Int,
        month: Int,
        day: Int,
        region: SunMoonRegion
    ): SolarDayEventsRaw {
        val (noonMin, eqTime, decl) = solarNoonAndDecl(year, month, day, region.lonDeg)
        val noonJd = julianDayUtc(year, month, day, (noonMin / 60.0) - TZ_HOURS)
        val (_, noonAlt) = solarAltAz(noonJd, region.latDeg, region.lonDeg)

        val latRad = region.latDeg * DEG_TO_RAD
        val zenithRad = 90.833 * DEG_TO_RAD
        val cosHa = (cos(zenithRad) / (cos(latRad) * cos(decl))) - (tan(latRad) * tan(decl))
        if (cosHa !in -1.0..1.0) {
            return SolarDayEventsRaw(null, null, noonMin.roundToInt(), noonAlt.roundToInt())
        }
        val haDeg = acos(cosHa) * RAD_TO_DEG
        val riseMin = (720.0 - 4.0 * (region.lonDeg + haDeg) - eqTime) + (TZ_HOURS * 60.0)
        val setMin = (720.0 - 4.0 * (region.lonDeg - haDeg) - eqTime) + (TZ_HOURS * 60.0)

        val riseJd = julianDayUtc(year, month, day, (riseMin / 60.0) - TZ_HOURS)
        val (riseAz, _) = solarAltAz(riseJd, region.latDeg, region.lonDeg)
        val riseAzInt = ((riseAz.roundToInt() % 360) + 360) % 360

        val setJd = julianDayUtc(year, month, day, (setMin / 60.0) - TZ_HOURS)
        val (setAz, _) = solarAltAz(setJd, region.latDeg, region.lonDeg)
        val setAzInt = ((setAz.roundToInt() % 360) + 360) % 360

        return SolarDayEventsRaw(
            sunrise = RiseSetEvent(riseMin.roundToInt(), riseAzInt, CompassDirections.directionOf(riseAzInt).name),
            sunset = RiseSetEvent(setMin.roundToInt(), setAzInt, CompassDirections.directionOf(setAzInt).name),
            noonMinutes = noonMin.roundToInt(),
            noonAltDeg = noonAlt.roundToInt()
        )
    }

    private fun solarNoonAndDecl(
        year: Int,
        month: Int,
        day: Int,
        lonDeg: Double
    ): Triple<Double, Double, Double> {
        val jd = julianDayUtc(year, month, day, 12.0 - TZ_HOURS)
        val t = (jd - 2451545.0) / 36525.0
        val l0 = normalizeDeg(280.46646 + t * (36000.76983 + t * 0.0003032))
        val m = 357.52911 + t * (35999.05029 - 0.0001537 * t)
        val e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        val c = sin(m * DEG_TO_RAD) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
            sin(2 * m * DEG_TO_RAD) * (0.019993 - 0.000101 * t) +
            sin(3 * m * DEG_TO_RAD) * 0.000289
        val sunTrueLong = l0 + c
        val omega = 125.04 - 1934.136 * t
        val lambda = sunTrueLong - 0.00569 - 0.00478 * sin(omega * DEG_TO_RAD)
        val eps0 = 23.0 + (26.0 + ((21.448 - t * (46.815 + t * (0.00059 - t * 0.001813)))) / 60.0) / 60.0
        val eps = eps0 + 0.00256 * cos(omega * DEG_TO_RAD)
        val decl = asin(sin(eps * DEG_TO_RAD) * sin(lambda * DEG_TO_RAD))

        val y = tan((eps / 2.0) * DEG_TO_RAD).let { it * it }
        val l0Rad = l0 * DEG_TO_RAD
        val mRad = m * DEG_TO_RAD
        val eqTime = 4.0 * RAD_TO_DEG * (
            y * sin(2.0 * l0Rad) -
                2.0 * e * sin(mRad) +
                4.0 * e * y * sin(mRad) * cos(2.0 * l0Rad) -
                0.5 * y * y * sin(4.0 * l0Rad) -
                1.25 * e * e * sin(2.0 * mRad)
            )
        val noonMinutes = 720.0 - 4.0 * lonDeg - eqTime + (TZ_HOURS * 60.0)
        return Triple(noonMinutes, eqTime, decl)
    }

    private fun solarAltAz(jd: Double, latDeg: Double, lonDeg: Double): Pair<Double, Double> {
        val t = (jd - 2451545.0) / 36525.0
        val l0 = normalizeDeg(280.46646 + t * (36000.76983 + t * 0.0003032))
        val m = 357.52911 + t * (35999.05029 - 0.0001537 * t)
        val c = sin(m * DEG_TO_RAD) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
            sin(2 * m * DEG_TO_RAD) * (0.019993 - 0.000101 * t) +
            sin(3 * m * DEG_TO_RAD) * 0.000289
        val sunTrueLong = l0 + c
        val omega = 125.04 - 1934.136 * t
        val lambda = sunTrueLong - 0.00569 - 0.00478 * sin(omega * DEG_TO_RAD)
        val eps0 = 23.0 + (26.0 + ((21.448 - t * (46.815 + t * (0.00059 - t * 0.001813)))) / 60.0) / 60.0
        val eps = eps0 + 0.00256 * cos(omega * DEG_TO_RAD)
        val raRad = atan2(cos(eps * DEG_TO_RAD) * sin(lambda * DEG_TO_RAD), cos(lambda * DEG_TO_RAD))
        val declRad = asin(sin(eps * DEG_TO_RAD) * sin(lambda * DEG_TO_RAD))

        val gmst = normalizeDeg(
            280.46061837 + 360.98564736629 * (jd - 2451545.0) +
                0.000387933 * t * t - (t * t * t) / 38710000.0
        )
        val lst = normalizeDeg(gmst + lonDeg)
        val haRad = normalizeDeg(lst - raRad * RAD_TO_DEG) * DEG_TO_RAD
        return equatorialToAltAz(declRad, haRad, latDeg * DEG_TO_RAD)
    }

    private data class MoonCalcRaw(
        val azimuthDeg: Double,
        val altitudeDeg: Double,
        val illumination: Double,
        val phaseAngleDeg: Double,
    )

    private fun moonAltAzAndPhase(jd: Double, region: SunMoonRegion): MoonCalcRaw {
        val d = jd - 2451545.0
        val t = d / 36525.0

        // Sun mean longitude & anomaly (for moon phase)
        val sunL = normalizeDeg(280.46646 + 36000.76983 * t)
        val sunM = normalizeDeg(357.52911 + 35999.05029 * t)
        val sunLon = normalizeDeg(
            sunL + 1.914602 * sin(sunM * DEG_TO_RAD) + 0.019993 * sin(2 * sunM * DEG_TO_RAD)
        )

        // Meeus low-precision lunar elements (độ chính xác ~0.3°–0.5°, rất phù hợp ngoại tuyến)
        val lPrime = normalizeDeg(218.3164477 + 481267.88123421 * t)
        val dElong = normalizeDeg(297.8501921 + 445267.1114034 * t)
        val mSun = normalizeDeg(357.5291092 + 35999.0502909 * t)
        val mMoon = normalizeDeg(134.9633964 + 477198.8675055 * t)
        val fArg = normalizeDeg(93.2720950 + 483202.0175233 * t)

        val lon = normalizeDeg(
            lPrime +
                6.288774 * sin(mMoon * DEG_TO_RAD) +
                1.274027 * sin((2 * dElong - mMoon) * DEG_TO_RAD) +
                0.658314 * sin(2 * dElong * DEG_TO_RAD) +
                0.213618 * sin(2 * mMoon * DEG_TO_RAD) -
                0.185116 * sin(mSun * DEG_TO_RAD) -
                0.114332 * sin(2 * fArg * DEG_TO_RAD)
        )
        val lat = 5.128122 * sin(fArg * DEG_TO_RAD) +
            0.280602 * sin((mMoon + fArg) * DEG_TO_RAD) +
            0.277693 * sin((mMoon - fArg) * DEG_TO_RAD) +
            0.173237 * sin((2 * dElong - fArg) * DEG_TO_RAD)

        val eps = (23.439291 - 0.0130042 * t) * DEG_TO_RAD
        val lonRad = lon * DEG_TO_RAD
        val latRad = lat * DEG_TO_RAD
        val raRad = atan2(
            sin(lonRad) * cos(eps) - tan(latRad) * sin(eps),
            cos(lonRad)
        )
        val declRad = asin(
            sin(latRad) * cos(eps) + cos(latRad) * sin(eps) * sin(lonRad)
        )

        val gmst = normalizeDeg(
            280.46061837 + 360.98564736629 * d +
                0.000387933 * t * t - (t * t * t) / 38710000.0
        )
        val lst = normalizeDeg(gmst + region.lonDeg)
        val haRad = normalizeDeg(lst - raRad * RAD_TO_DEG) * DEG_TO_RAD
        val (az, alt) = equatorialToAltAz(declRad, haRad, region.latDeg * DEG_TO_RAD)

        val elong = normalizeDeg(lon - sunLon)
        val illumination = (1.0 - cos(elong * DEG_TO_RAD)) / 2.0
        return MoonCalcRaw(az, alt, illumination, elong)
    }

    private fun moonRiseAndSet(
        year: Int,
        month: Int,
        day: Int,
        region: SunMoonRegion
    ): Pair<RiseSetEvent?, RiseSetEvent?> {
        // Ngưỡng chân trời biểu kiến có bù thị sai & khúc xạ khí quyển gần đúng cho Mặt Trăng (~0.125°)
        val threshold = 0.125
        val step = 10
        var riseEvent: RiseSetEvent? = null
        var setEvent: RiseSetEvent? = null

        val startJd = julianDayUtc(year, month, day, -TZ_HOURS)
        var prevDiff = moonAltAzAndPhase(startJd, region).altitudeDeg - threshold

        var m = step
        while (m <= 1440) {
            val jd = julianDayUtc(year, month, day, (m / 60.0) - TZ_HOURS)
            val raw = moonAltAzAndPhase(jd, region)
            val diff = raw.altitudeDeg - threshold
            if (prevDiff < 0.0 && diff >= 0.0 && riseEvent == null) {
                val frac = (-prevDiff / (diff - prevDiff)).coerceIn(0.0, 1.0)
                val exactMin = ((m - step) + frac * step).roundToInt()
                val exactJd = julianDayUtc(year, month, day, (exactMin / 60.0) - TZ_HOURS)
                val exactAz = (((moonAltAzAndPhase(exactJd, region).azimuthDeg.roundToInt()) % 360) + 360) % 360
                riseEvent = RiseSetEvent(exactMin, exactAz, CompassDirections.directionOf(exactAz).name)
            } else if (prevDiff >= 0.0 && diff < 0.0 && setEvent == null) {
                val frac = (prevDiff / (prevDiff - diff)).coerceIn(0.0, 1.0)
                val exactMin = ((m - step) + frac * step).roundToInt()
                val exactJd = julianDayUtc(year, month, day, (exactMin / 60.0) - TZ_HOURS)
                val exactAz = (((moonAltAzAndPhase(exactJd, region).azimuthDeg.roundToInt()) % 360) + 360) % 360
                setEvent = RiseSetEvent(exactMin, exactAz, CompassDirections.directionOf(exactAz).name)
            }
            prevDiff = diff
            m += step
        }
        return riseEvent to setEvent
    }

    private fun equatorialToAltAz(declRad: Double, haRad: Double, latRad: Double): Pair<Double, Double> {
        val sinAlt = (sin(latRad) * sin(declRad) + cos(latRad) * cos(declRad) * cos(haRad)).coerceIn(-1.0, 1.0)
        val altRad = asin(sinAlt)
        val y = -sin(haRad)
        val x = tan(declRad) * cos(latRad) - sin(latRad) * cos(haRad)
        val azDeg = normalizeDeg(atan2(y, x) * RAD_TO_DEG)
        return azDeg to (altRad * RAD_TO_DEG)
    }

    private fun moonPhaseLabel(elongDeg: Double): String = when {
        elongDeg < 15.0 || elongDeg >= 345.0 -> "Trăng non (Sóc)"
        elongDeg < 75.0 -> "Trăng lưỡi liềm đầu tháng"
        elongDeg < 105.0 -> "Thượng huyền"
        elongDeg < 165.0 -> "Trăng khuyết đầu tháng"
        elongDeg < 195.0 -> "Trăng tròn (Vọng)"
        elongDeg < 255.0 -> "Trăng khuyết cuối tháng"
        elongDeg < 285.0 -> "Hạ huyền"
        else -> "Trăng lưỡi liềm cuối tháng"
    }

    private fun julianDayUtc(year: Int, month: Int, day: Int, utcHour: Double): Double {
        var y = year
        var m = month
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = floor(y / 100.0)
        val b = 2.0 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5 + (utcHour / 24.0)
    }

    private fun normalizeDeg(deg: Double): Double = ((deg % 360.0) + 360.0) % 360.0
}
