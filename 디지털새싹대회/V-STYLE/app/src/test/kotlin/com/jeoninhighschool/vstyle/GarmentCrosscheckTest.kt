package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.GarmentCrosscheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GarmentCrosscheckTest {

    @Test
    fun retarget_topLookingLikeOuterwear_becomesOuterwear() {
        val target = GarmentCrosscheck.retarget("긴팔 상의 / 셔츠", 0.8f)!!
        assertEquals("아우터", target.category)
        assertEquals("긴팔 아우터 / 재킷", target.label)

        val short = GarmentCrosscheck.retarget("반팔 상의 / 티셔츠", 0.7f)!!
        assertEquals("반팔 아우터", short.label)
    }

    @Test
    fun retarget_outerwearLookingLikeTop_becomesTop() {
        val target = GarmentCrosscheck.retarget("긴팔 아우터 / 재킷", 0.2f)!!
        assertEquals("상의", target.category)
        assertEquals("긴팔 상의 / 셔츠", target.label)
    }

    @Test
    fun retarget_ambiguousProbability_keepsYoloLabel() {
        // 0.4~0.6 사이는 CLIP도 확신하지 못하므로 YOLO의 판정을 믿는다
        assertNull(GarmentCrosscheck.retarget("긴팔 상의 / 셔츠", 0.5f))
        assertNull(GarmentCrosscheck.retarget("긴팔 아우터 / 재킷", 0.5f))
        assertNull(GarmentCrosscheck.retarget("긴팔 상의 / 셔츠", 0.3f))
        assertNull(GarmentCrosscheck.retarget("긴팔 아우터 / 재킷", 0.7f))
    }

    @Test
    fun retarget_thresholdsAreInclusive() {
        assertEquals("아우터", GarmentCrosscheck.retarget("긴팔 상의 / 셔츠", GarmentCrosscheck.TO_OUTER)!!.category)
        assertEquals("상의", GarmentCrosscheck.retarget("긴팔 아우터 / 재킷", GarmentCrosscheck.TO_TOP)!!.category)
    }

    @Test
    fun retarget_otherGarmentsAreUntouched() {
        assertFalse(GarmentCrosscheck.applies("조끼 / 베스트"))
        assertFalse(GarmentCrosscheck.applies("슬랙스 / 팬츠 / 청바지"))
        assertNull(GarmentCrosscheck.retarget("조끼 / 베스트", 0.99f))
        assertNull(GarmentCrosscheck.retarget("긴팔 원피스", 0.0f))
        assertTrue(GarmentCrosscheck.applies("긴팔 상의 / 셔츠"))
    }
}
