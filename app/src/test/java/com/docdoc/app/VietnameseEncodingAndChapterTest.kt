package com.docdoc.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kiểm thử tự động (chạy trên GitHub Actions qua ./gradlew test):
 * - Nhận diện & chuyển mã VNI-Windows, TCVN3 (ABC), VISCII và Unicode.
 * - Phát hiện thuộc tính phông chữ trong DOCX (w:rFonts).
 * - Tách chương & loại bỏ dòng Mục lục có dấu chấm dẫn.
 */
class VietnameseEncodingAndChapterTest {

    @Test
    fun detectsAndDecodesVniWindows() {
        val sample = "Chöông I\nDAÃN NHAÄP\nPhuïng Sôn - Khí Coâng Taâm Phaùp 2"
        assertEquals(TextEncodingMode.VNI, VietnameseEncodingDecoder.detectEncoding(sample))
        val decoded = VietnameseEncodingDecoder.decode(sample, TextEncodingMode.AUTO)
        assertTrue(decoded.contains("Chương I"))
        assertTrue(decoded.contains("DẪN NHẬP"))
        assertTrue(decoded.contains("Phụng Sơn - Khí Công Tâm Pháp 2"))
    }

    @Test
    fun detectsAndDecodesTcvn3Abc() {
        // "Chương I: Dẫn nhập - Cộng hòa xã hội" theo bảng mã TCVN3 (.VnTime)
        val sample = "Ch\u00AD\u00ACng I: D\u00C9n nh\u00CBp - C\u00E9ng h\u00DFa x\u00B7 h\u00E9i"
        assertEquals(TextEncodingMode.TCVN3, VietnameseEncodingDecoder.detectEncoding(sample))
        val decoded = VietnameseEncodingDecoder.decode(sample, TextEncodingMode.AUTO)
        assertEquals("Chương I: Dẫn nhập - Cộng hòa xã hội", decoded)
    }

    @Test
    fun preservesModernUnicodeText() {
        val sample = "Chương I — Dẫn nhập về Thiền và Khoa học hiện đại tại Việt Nam."
        assertEquals(TextEncodingMode.UNICODE, VietnameseEncodingDecoder.detectEncoding(sample))
        assertEquals(sample, VietnameseEncodingDecoder.decode(sample, TextEncodingMode.AUTO))
    }

    @Test
    fun detectsDocxFontHints() {
        assertEquals(TextEncodingMode.VNI, VietnameseEncodingDecoder.fontEncodingHint("VNI-Times"))
        assertEquals(TextEncodingMode.TCVN3, VietnameseEncodingDecoder.fontEncodingHint(".VnTime"))
        assertEquals(TextEncodingMode.TCVN3, VietnameseEncodingDecoder.fontEncodingHint(".VnArial"))
        assertEquals(null, VietnameseEncodingDecoder.fontEncodingHint("Times New Roman"))
    }

    @Test
    fun rejectsTocLinesAndSplitsChaptersWithSubtitle() {
        val tocLine = "Chöông I .............................................. 1"
        assertFalse(DocumentReader.isChapterHeading(VietnameseEncodingDecoder.fromVni(tocLine)))

        val text = """
            LỜI KÍNH THƯA
            Đây là phần lời kính thưa rất dài để vượt qua ngưỡng tối thiểu hai mươi ký tự của bộ tách chương.

            Chương I
            DẪN NHẬP
            Khuynh hướng thời đại hiện nay tại nhiều nước phương Tây có nhiều chương trình thực hành Thiền.

            Bài Đọc Thêm
            DINH DƯỠNG LÀNH MẠNH
            Trong bài đọc thêm này chúng ta nói đến cách ăn uống sao cho cơ thể được lành mạnh và khỏe khoắn.
        """.trimIndent()

        val parts = DocumentReader.splitByHeadings("Khí Công Tâm Pháp", text)
        assertEquals(3, parts.size)
        assertEquals("LỜI KÍNH THƯA", parts[0].title)
        assertEquals("Chương I — DẪN NHẬP", parts[1].title)
        assertEquals("Bài Đọc Thêm — DINH DƯỠNG LÀNH MẠNH", parts[2].title)
    }
}
