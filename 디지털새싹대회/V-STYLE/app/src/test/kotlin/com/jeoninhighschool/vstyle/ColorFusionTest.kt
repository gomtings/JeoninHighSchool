package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.ClipColor
import com.jeoninhighschool.vstyle.ai.ColorFusion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ColorFusionTest {
    private fun clip(label: String, p: Float) = ClipColor(label, ColorFusion.coarseFor(label), p)

    @Test
    fun `CLIP 정보가 없으면 픽셀 판단을 그대로 쓴다`() {
        assertNull(ColorFusion.correction("베이지", 0.5f, null))
    }

    @Test
    fun `같은 색이면 고치지 않는다`() {
        assertNull(ColorFusion.correction("오렌지", 0.4f, clip("오렌지", 0.95f)))
    }

    @Test
    fun `픽셀이 불확실하고 CLIP이 확신하면 CLIP을 따른다`() {
        assertEquals("레드", ColorFusion.correction("브라운", 0.5f, clip("레드", 0.7f))?.label)
    }

    @Test
    fun `CLIP이 확신하지 못하면 따르지 않는다`() {
        assertNull(ColorFusion.correction("브라운", 0.5f, clip("레드", 0.5f)))
    }

    @Test
    fun `픽셀이 확실하면 CLIP이 아주 확신할 때만 따른다`() {
        assertNull(ColorFusion.correction("네이비", 0.9f, clip("블랙", 0.8f)))
        assertEquals("블랙", ColorFusion.correction("네이비", 0.9f, clip("블랙", 0.95f))?.label)
    }

    @Test
    fun `규칙표에 없는 CLIP 색 이름은 큰 분류로 바꾼다`() {
        assertEquals("오렌지", ColorFusion.coarseFor("오렌지"))
        assertEquals("퍼플/핑크", ColorFusion.coarseFor("퍼플"))
        assertEquals("퍼플/핑크", ColorFusion.coarseFor("핑크"))
        assertEquals("네이비", ColorFusion.coarseFor("네이비"))
    }
}
