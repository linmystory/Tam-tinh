package com.docdoc.app

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SunMoonCalculatorTest {
    private fun vnCal(year: Int, month1: Int, day: Int, hour: Int, minute: Int): Calendar =
        Calendar.getInstance(TimeZone.getTimeZone("GMT+07:00")).apply {
            set(year, month1 - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }

    @Test
    fun hanoiEquinoxSunriseDueEastAndSunsetDueWest() {
        val snap = SunMoonCalculator.compute(
            region = SunMoonRegion.BAC,
            headingDeg = 90,
            cal = vnCal(2027, 3, 21, 12, 0)
        )
        assertNotNull(snap.sunrise)
        assertNotNull(snap.sunset)
        val rise = snap.sunrise!!
        val set = snap.sunset!!
        assertTrue("Sunrise az=${rise.azimuthDeg}", rise.azimuthDeg in 87..93)
        assertTrue("Sunset az=${set.azimuthDeg}", set.azimuthDeg in 267..273)
        assertEquals("06:00", SunMoonCalculator.formatTime(rise.minutesOfDay))
        assertTrue("Noon sun should be above horizon", snap.sunNow.isAboveHorizon)
    }

    @Test
    fun hcmcNewYearDaySunriseAndSunsetReasonable() {
        val snap = SunMoonCalculator.compute(
            region = SunMoonRegion.NAM,
            headingDeg = 270,
            cal = vnCal(2027, 1, 1, 17, 25)
        )
        val rise = snap.sunrise!!
        val set = snap.sunset!!
        assertTrue("HCMC rise=${SunMoonCalculator.formatTime(rise.minutesOfDay)}", rise.minutesOfDay in 360..390)
        assertTrue("HCMC set=${SunMoonCalculator.formatTime(set.minutesOfDay)}", set.minutesOfDay in 1050..1080)
        assertTrue("Rise should be SE (~113°), got ${rise.azimuthDeg}", rise.azimuthDeg in 110..117)
        assertTrue("Set should be SW (~247°), got ${set.azimuthDeg}", set.azimuthDeg in 243..250)
        assertTrue(snap.sunlightAdvice.contains("Tây"))
    }

    @Test
    fun moonPhaseAndSpeechSummaryValid() {
        val snap = SunMoonCalculator.compute(
            region = SunMoonRegion.TRUNG,
            headingDeg = 180,
            cal = vnCal(2027, 1, 1, 9, 0)
        )
        assertTrue("Illumination=${snap.moonIlluminationPct}", snap.moonIlluminationPct in 0..100)
        assertTrue(snap.moonPhaseName.isNotBlank())
        val speech = SunMoonCalculator.buildSpeechSummary(snap, 180)
        assertTrue(speech.contains("Miền Trung"))
        assertTrue(speech.contains("Mặt Trời"))
        assertTrue(speech.contains("Mặt Trăng"))
        assertTrue(speech.contains("180 độ"))
    }
}
