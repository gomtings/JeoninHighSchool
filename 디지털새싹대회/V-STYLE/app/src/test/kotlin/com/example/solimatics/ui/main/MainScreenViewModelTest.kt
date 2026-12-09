package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.LlmStylistRequest
import com.jeoninhighschool.vstyle.data.ClothingItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class StyleAiUnitTest {

    @Test
    fun llmStylistRequest_creationValid() {
        val items = listOf(
            ClothingItem(id = 1, category = "상의", label = "셔츠"),
            ClothingItem(id = 2, category = "하의", label = "청바지")
        )
        val request = LlmStylistRequest(
            weatherInfo = "기온 5°C, 쌀쌀함",
            situation = "출근 룩",
            closetItems = items
        )

        assertNotNull(request)
        assertEquals(2, request.closetItems.size)
    }
}
