package com.docdoc.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LunarCalendarCanonicalTest {

    @Test
    fun verifiesTetDatesAndCanChiYears() {
        val tet2024 = LunarCalendar.evaluateDay(10, 2, 2024, 0)
        assertEquals(1, tet2024.lunar.day)
        assertEquals(1, tet2024.lunar.month)
        assertEquals(2024, tet2024.lunar.year)
        assertEquals("Giáp Thìn", tet2024.yearCanChi)
        assertEquals("Bính Dần", tet2024.monthCanChi)
        assertEquals("Giáp Thìn", tet2024.dayCanChi)
        assertEquals("Giáp Tý", tet2024.hourCanChi)

        val tet2025 = LunarCalendar.evaluateDay(29, 1, 2025, 0)
        assertEquals(1, tet2025.lunar.day)
        assertEquals(1, tet2025.lunar.month)
        assertEquals(2025, tet2025.lunar.year)
        assertEquals("Ất Tỵ", tet2025.yearCanChi)
        assertEquals("Mậu Dần", tet2025.monthCanChi)
        assertEquals("Đinh Sửu", tet2025.tietKhiMonthCanChi)

        val tet2026 = LunarCalendar.evaluateDay(17, 2, 2026, 0)
        assertEquals(1, tet2026.lunar.day)
        assertEquals(1, tet2026.lunar.month)
        assertEquals(2026, tet2026.lunar.year)
        assertEquals("Bính Ngọ", tet2026.yearCanChi)

        val tet2027 = LunarCalendar.evaluateDay(6, 2, 2027, 0)
        assertEquals(1, tet2027.lunar.day)
        assertEquals(1, tet2027.lunar.month)
        assertEquals(2027, tet2027.lunar.year)
        assertEquals("Đinh Mùi", tet2027.yearCanChi)
    }

    @Test
    fun verifiesLeapMonthSixIn2025() {
        val lastNormal = LunarCalendar.solarToLunar(24, 7, 2025)
        assertEquals(30, lastNormal.day)
        assertEquals(6, lastNormal.month)
        assertFalse(lastNormal.leap)

        val firstLeap = LunarCalendar.solarToLunar(25, 7, 2025)
        assertEquals(1, firstLeap.day)
        assertEquals(6, firstLeap.month)
        assertTrue(firstLeap.leap)

        val lastLeap = LunarCalendar.solarToLunar(22, 8, 2025)
        assertEquals(29, lastLeap.day)
        assertEquals(6, lastLeap.month)
        assertTrue(lastLeap.leap)

        val firstNext = LunarCalendar.solarToLunar(23, 8, 2025)
        assertEquals(1, firstNext.day)
        assertEquals(7, firstNext.month)
        assertFalse(firstNext.leap)
    }

    @Test
    fun verifiesCurrentDate20270101() {
        val d = LunarCalendar.evaluateDay(1, 1, 2027, 0)
        assertEquals(24, d.lunar.day)
        assertEquals(11, d.lunar.month)
        assertEquals(2026, d.lunar.year)
        assertEquals("Bính Ngọ", d.yearCanChi)
        assertEquals("Canh Tý", d.monthCanChi)
        assertEquals("Canh Thìn", d.dayCanChi)
        assertEquals("Bính Tý", d.hourCanChi)
    }

    @Test
    fun guardsNonPositiveAges() {
        assertNull(LunarCalendar.checkKimLau(0))
        assertNull(LunarCalendar.checkKimLau(-3))
        assertEquals("", LunarCalendar.vanNienKey(0))
        assertEquals("", LunarCalendar.vanNienKey(-5))
        assertTrue(LunarCalendar.checkHoangOc(0).contains("dưới 10"))
    }
}
