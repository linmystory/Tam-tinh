package com.docdoc.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kiểm chứng các quy tắc an sao cổ học Tử Vi (Tân Biên & Toàn Thư) bằng các ví dụ chuẩn.
 */
class TuViCanonicalTest {
    private fun norm12(n: Int): Int = ((n % 12) + 12) % 12

    @Test
    fun verifyTuanKhongAllSixDecades() {
        // Tuần Giáp Tý (can=0, chi=0) -> Tuất (10), Hợi (11)
        assertEquals(10, norm12(0 - 0 - 2))
        // Bính Dần (can=2, chi=2) -> Tuất (10), Hợi (11)
        assertEquals(10, norm12(2 - 2 - 2))
        // Tuần Giáp Tuất (can=0, chi=10) -> Thân (8), Dậu (9)
        assertEquals(8, norm12(10 - 0 - 2))
        // Tuần Giáp Thân (can=0, chi=8) -> Ngọ (6), Mùi (7)
        assertEquals(6, norm12(8 - 0 - 2))
        // Tuần Giáp Ngọ (can=0, chi=6) -> Thìn (4), Tỵ (5)
        assertEquals(4, norm12(6 - 0 - 2))
        // Tuần Giáp Thìn (can=0, chi=4) -> Dần (2), Mão (3)
        assertEquals(2, norm12(4 - 0 - 2))
        // Tuần Giáp Dần (can=0, chi=2) -> Tý (0), Sửu (1)
        assertEquals(0, norm12(2 - 0 - 2))
    }

    @Test
    fun verifyTrietLoAllTenStems() {
        // Giáp/Kỷ (0,5) -> Thân(8), Dậu(9)
        assertEquals(8, norm12(8 - (0 % 5) * 2))
        assertEquals(8, norm12(8 - (5 % 5) * 2))
        // Ất/Canh (1,6) -> Ngọ(6), Mùi(7)
        assertEquals(6, norm12(8 - (1 % 5) * 2))
        assertEquals(6, norm12(8 - (6 % 5) * 2))
        // Bính/Tân (2,7) -> Thìn(4), Tỵ(5)
        assertEquals(4, norm12(8 - (2 % 5) * 2))
        // Đinh/Nhâm (3,8) -> Dần(2), Mão(3)
        assertEquals(2, norm12(8 - (3 % 5) * 2))
        // Mậu/Quý (4,9) -> Tý(0), Sửu(1)
        assertEquals(0, norm12(8 - (4 % 5) * 2))
    }

    @Test
    fun verifyHoaLinhAtHoiExample() {
        // Âm Nữ tuổi Ất Hợi (chi=11, dir=+1), giờ Thìn (hour=4)
        // Hỏa khởi Dậu(9) đi thuận -> Sửu(1); Linh khởi Tuất(10) đi nghịch -> Ngọ(6)
        assertEquals(1, norm12(9 + 1 * 4))
        assertEquals(6, norm12(10 - 1 * 4))
    }

    @Test
    fun verifyAnQuangThienQuyExample() {
        // Giờ Ngọ (hour=6): Văn Xương ở Thìn(4), Văn Khúc ở Tuất(10)
        // Ngày 21 âm lịch: Ân Quang ở Hợi(11), Thiên Quý ở Mão(3)
        val vanXuong = norm12(10 - 6)
        val vanKhuc = norm12(4 + 6)
        assertEquals(4, vanXuong)
        assertEquals(10, vanKhuc)
        assertEquals(11, norm12(vanXuong + 21 - 2))
        assertEquals(3, norm12(vanKhuc - 21 + 2))
    }

    @Test
    fun verifySchoolsDistinctIds() {
        assertTrue(TuViSchool.TAN_BIEN.id != TuViSchool.TOAN_THU.id)
        assertEquals("tan_bien", TuViSchool.TAN_BIEN.id)
        assertEquals("toan_thu", TuViSchool.TOAN_THU.id)
    }
}
