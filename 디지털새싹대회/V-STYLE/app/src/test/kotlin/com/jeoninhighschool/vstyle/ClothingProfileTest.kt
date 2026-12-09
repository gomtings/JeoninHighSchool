package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.ClothingProfile
import com.jeoninhighschool.vstyle.data.ClothingItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClothingProfileTest {

    private fun item(
        category: String,
        label: String,
        season: String = "사계절",
        tags: String = "",
        material: String = ""
    ) = ClothingItem(category = category, label = label, season = season, tags = tags, material = material)

    @Test
    fun thickMaterialLowersTheComfortRange() {
        val plain = ClothingProfile.comfort(item("아우터", "긴팔 아우터 / 재킷"))!!
        val padded = ClothingProfile.comfort(item("아우터", "긴팔 아우터 / 재킷", tags = "패딩"))!!
        assertTrue(padded.max < plain.max)
        assertTrue(padded.min < plain.min)
    }

    @Test
    fun linenRaisesTheComfortRange() {
        val plain = ClothingProfile.comfort(item("상의", "긴팔 상의 / 셔츠"))!!
        val linen = ClothingProfile.comfort(item("상의", "긴팔 상의 / 셔츠", tags = "린넨"))!!
        assertTrue(linen.max > plain.max)
    }

    @Test
    fun shortSleeveIsForSummer() {
        val range = ClothingProfile.comfort(item("상의", "반팔 상의 / 티셔츠", season = "여름"))!!
        assertTrue(range.min >= 20)
    }

    @Test
    fun userSeasonNarrowsTheRange() {
        // 긴팔 상의(12~24)를 겨울로 고르면 겨울 범위(-8~10)와 겹치지 않아 계절이 말하는 범위를 따른다
        val range = ClothingProfile.comfort(item("상의", "긴팔 상의 / 셔츠", season = "겨울"))!!
        assertEquals(-8, range.min)
        assertEquals(10, range.max)
    }

    @Test
    fun accessoriesHaveNoComfortRange() {
        assertNull(ClothingProfile.comfort(item("액세서리", "모자")))
        // 범위가 없으면 저장된 계절 값을 그대로 보여 준다
        assertEquals("사계절", ClothingProfile.seasonText(item("액세서리", "모자")))
    }

    @Test
    fun seasonTextListsBandsAndRange() {
        val text = ClothingProfile.seasonText(item("상의", "긴팔 상의 / 셔츠", season = "봄/가을", tags = "니트"))
        // 긴팔 상의 12~24 + 니트(-6) = 6~18, 봄/가을(10~22)과 겹쳐 10~18
        assertEquals("초겨울 · 봄/가을 (10~18°C)", text)
    }

    @Test
    fun materialSummaryPrefersWhatTheUserTyped() {
        assertEquals("울 80% + 캐시미어 20%", ClothingProfile.materialSummary(item("상의", "니트", tags = "니트", material = "울 80% + 캐시미어 20%")))
        assertEquals("니트 소재 (AI 추정)", ClothingProfile.materialSummary(item("상의", "니트", tags = "니트")))
        assertNull(ClothingProfile.materialSummary(item("상의", "니트")))
    }

    @Test
    fun feelFollowsTheMaterialTag() {
        assertNotNull(ClothingProfile.feel(item("상의", "니트", tags = "무지,니트")))
        assertNull(ClothingProfile.feel(item("상의", "니트", tags = "무지")))
    }

    @Test
    fun shortSpeechNameIncludesColorAndMaterialWithoutDuplicates() {
        val shirt = ClothingItem(category = "상의", label = "긴팔 상의 / 셔츠", colorTag = "화이트", tags = "무지,면")
        assertEquals("화이트 면 긴팔 상의", ClothingProfile.shortSpeechName(shirt))

        val knit = ClothingItem(category = "상의", label = "니트 스웨터", colorTag = "베이지", tags = "니트")
        assertEquals("베이지 니트 스웨터", ClothingProfile.shortSpeechName(knit))

        val basic = ClothingItem(category = "하의", label = "블랙 슬랙스", colorTag = "블랙", material = "울 100%")
        assertEquals("울 100% 블랙 슬랙스", ClothingProfile.shortSpeechName(basic))

        val glasses = ClothingItem(category = "액세서리", label = "그레이 안경/선글라스", colorTag = "그레이", tags = "무지,가죽")
        assertEquals("그레이 안경", ClothingProfile.shortSpeechName(glasses))
    }
}
