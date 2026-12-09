package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.AccessoryDetail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccessoryDetailTest {

    private val types = mapOf(
        "운동화" to "신발",
        "구두" to "신발",
        "가방 (핸드백)" to "액세서리"
    )

    @Test
    fun validated_adoptsTypeOfSameCategory() {
        val detail = AccessoryDetail.validated("구두", "블랙", "무지", "가죽", "신발", types)

        assertEquals("구두", detail.type)
        assertEquals("블랙", detail.color)
        assertEquals(listOf("무지", "가죽"), detail.tags)
    }

    @Test
    fun validated_trustsClipWhenTypeIsFromAnotherCategory() {
        // CLIP은 신발이라고 판정했는데 Gemma가 가방이라고 답한 경우
        assertNull(AccessoryDetail.validated("가방 (핸드백)", "블랙", "", "", "신발", types).type)
    }

    @Test
    fun validated_dropsValuesOutsideVocabulary() {
        val detail = AccessoryDetail.validated("롱부츠", "주황", "물결무늬", "실크", "신발", types)

        assertNull(detail.type)
        assertNull(detail.color)
        assertEquals(emptyList<String>(), detail.tags)
    }
}
