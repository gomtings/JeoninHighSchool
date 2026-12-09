package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.DetectedFashionItem
import com.jeoninhighschool.vstyle.data.ClothingItem
import org.junit.Assert.assertEquals
import org.junit.Test

class ClothingItemTest {

    @Test
    fun detectedFashionItem_toClothingItem_conversionSuccess() {
        val detected = DetectedFashionItem(
            category = "상의",
            label = "셔츠",
            confidence = 0.95f,
            colorTag = "화이트"
        )

        val clothingItem: ClothingItem = detected.toClothingItem(seasonOverride = "봄/가을")

        assertEquals("상의", clothingItem.category)
        assertEquals("셔츠", clothingItem.label)
        assertEquals("화이트", clothingItem.colorTag)
        assertEquals("봄/가을", clothingItem.season)
        assertEquals(0.95f, clothingItem.confidence, 0.01f)
    }
}
