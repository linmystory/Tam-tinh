package com.docdoc.app

import org.junit.Assert.assertEquals
import org.junit.Test

class VietnameseOcrCleanerTest {

    @Test
    fun fixesUndeniableOcrArtifacts() {
        assertEquals("năm mới", VietnameseOcrCleaner.cleanLine("nărn mới"))
        assertEquals("cung mệnh", VietnameseOcrCleaner.cleanLine("cung rnệnh"))
        assertEquals("năm 2026", VietnameseOcrCleaner.cleanLine("nărn 2O26"))
        assertEquals("thiên địa", VietnameseOcrCleaner.cleanLine("th1ên địa"))
        assertEquals("cung long", VietnameseOcrCleaner.cleanLine("cung l0ng"))
        assertEquals("cung mệnh", VietnameseOcrCleaner.cleanLine("cung m ệ n h"))
        assertEquals("Xin chào, bạn.", VietnameseOcrCleaner.cleanLine("Xin chào , bạn .."))
        assertEquals("Chờ đợi...", VietnameseOcrCleaner.cleanLine("Chờ đợi..."))
        assertEquals("Nội dung", VietnameseOcrCleaner.cleanLine("| \u200B\uFFFDNội dung |"))
    }

    @Test
    fun preservesClassicalAndHanVietAndArchaicSpelling() {
        val samples = listOf(
            "Quẻ Kiền: Nguyên, hanh, lợi, trinh.",
            "Cung Mệnh tọa Tý, gặp Triệt Lộ, Tuần Trung.",
            "Tham Lang, Phá Quân, Liêm Trinh, Cự Môn.",
            "Theo cách viết cũ: qui định, lí do, kỉ niệm, hoà khí, thuỷ triều.",
            "Năm 2026 gồm 12 tháng, mã UTF8 và A1B2.",
            "Read learn modern pattern return corner in English.",
            "Xem https://example.com/modern/pattern nhé."
        )
        for (line in samples) {
            assertEquals(line, VietnameseOcrCleaner.cleanLine(line))
        }
    }

    @Test
    fun preservesShortPairsAndRomanNumerals() {
        assertEquals("Phần I I I", VietnameseOcrCleaner.cleanLine("Phần I I I"))
        assertEquals("a e ở đây", VietnameseOcrCleaner.cleanLine("a e ở đây"))
    }

    @Test
    fun dedupesStackedCombiningToneMarks() {
        // 'a' + sắc (\u0301) + sắc (\u0301) -> 'á'
        val doubled = "a\u0301\u0301"
        assertEquals("á", VietnameseOcrCleaner.cleanLine(doubled))
    }
}
