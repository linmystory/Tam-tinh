package com.docdoc.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseDateTimeSpeechTest {

    @Test
    fun normalizesFullDatesAndTimes() {
        val input = "Cập nhật ngày 28/12/2026 lúc 21:07 và 18h45, kết thúc 22:00."
        val out = VietnameseDateTimeSpeech.normalizeForSpeech(input)
        assertTrue(out.contains("ngày 28 tháng 12 năm 2026"))
        assertTrue(out.contains("21 giờ 7 phút"))
        assertTrue(out.contains("18 giờ 45 phút"))
        assertTrue(out.contains("22 giờ"))
    }

    @Test
    fun normalizesContextualShortDateOnly() {
        val input = "Tối 28/12 họp gấp, chia 3/4 số vốn còn lại."
        val out = VietnameseDateTimeSpeech.normalizeForSpeech(input)
        assertTrue(out.contains("Tối ngày 28 tháng 12"))
        assertTrue("Fractions like 3/4 must remain untouched", out.contains("3/4"))
    }

    @Test
    fun preservesAbbreviationsVerbatim() {
        val input = "UBND TP.HCM phối hợp BTC và công ty TNHH xử lý 15ha đất."
        val out = VietnameseDateTimeSpeech.normalizeForSpeech(input)
        assertEquals(input, out)
    }
}
