package com.docdoc.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IChingAndFlyingStarTest {

    @Test
    fun annualCenterStarMatchesVerifiedYears() {
        assertEquals(4, FlyingStarEngine.annualCenterStar(2023))
        assertEquals(3, FlyingStarEngine.annualCenterStar(2024))
        assertEquals(2, FlyingStarEngine.annualCenterStar(2025))
        assertEquals(1, FlyingStarEngine.annualCenterStar(2026))
        assertEquals(9, FlyingStarEngine.annualCenterStar(2027))
    }

    @Test
    fun monthlyCenterStarMatchesBranchGroups() {
        // Thìn (2024): tháng Giêng (Dần) = 5 Ngũ Hoàng, tháng 2 = 4 Tứ Lục
        assertEquals(5, FlyingStarEngine.monthlyCenterStar(4, 1))
        assertEquals(4, FlyingStarEngine.monthlyCenterStar(4, 2))
        // Tý (2020): tháng Giêng = 8 Bát Bạch
        assertEquals(8, FlyingStarEngine.monthlyCenterStar(0, 1))
        // Dần (2022): tháng Giêng = 2 Nhị Hắc
        assertEquals(2, FlyingStarEngine.monthlyCenterStar(2, 1))
    }

    @Test
    fun periodNineQiStatesAreCanonical() {
        assertEquals("Vượng khí (đương vận)", FlyingStarEngine.starQiState(9, 9))
        assertEquals("Sinh khí (tương lai)", FlyingStarEngine.starQiState(1, 9))
        assertEquals("Thoái khí (vừa qua)", FlyingStarEngine.starQiState(8, 9))
    }

    @Test
    fun iChingTransformsAndSixRelatives() {
        assertEquals("111111", IChingAssets.nuclearBits("111111"))
        assertEquals("000000", IChingAssets.oppositeBits("111111"))
        assertEquals("010101", IChingAssets.reverseBits("101010"))
        assertEquals("Huynh Đệ", IChingAssets.lucThan("Mộc", "Mộc"))
        assertEquals("Phụ Mẫu", IChingAssets.lucThan("Mộc", "Thủy"))
        assertEquals("Tử Tôn", IChingAssets.lucThan("Mộc", "Hỏa"))
        assertEquals("Quan Quỷ", IChingAssets.lucThan("Mộc", "Kim"))
        assertEquals("Thê Tài", IChingAssets.lucThan("Mộc", "Thổ"))
    }

    @Test
    fun chuHyMovingLineRulesCoverZeroToSix() {
        assertTrue(IChingAssets.movingLineRule(emptyList(), "111111").contains("Quái Từ"))
        assertTrue(IChingAssets.movingLineRule(listOf(3), "111111").contains("hào 3"))
        assertTrue(IChingAssets.movingLineRule(listOf(1, 5), "111111").contains("hào 5"))
        assertTrue(IChingAssets.movingLineRule(listOf(1, 2, 3), "111111").contains("cả quẻ chủ"))
        assertTrue(IChingAssets.movingLineRule(listOf(1, 2, 3, 4, 5, 6), "111111").contains("Dụng Cửu"))
        assertTrue(IChingAssets.movingLineRule(listOf(1, 2, 3, 4, 5, 6), "000000").contains("Dụng Lục"))
    }
}
