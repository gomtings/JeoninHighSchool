package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.CompositionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompositionParserTest {

    private fun text(raw: String) = CompositionParser.parse(raw)?.text()

    @Test
    fun parsesPercentBeforeFiber() {
        assertEquals("면 80% + 폴리에스터 20%", text("80% cotton 20% polyester"))
    }

    @Test
    fun parsesFiberBeforePercent() {
        assertEquals("면 60% + 폴리에스터 40%", text("COTTON 60% POLYESTER 40%"))
    }

    @Test
    fun parsesKoreanLabelWithoutPercentSigns() {
        assertEquals("울 80% + 캐시미어 20%", text("겉감 : 울 80 캐시미어 20"))
    }

    @Test
    fun parsesSingleFiber() {
        assertEquals("면 100%", text("면 100%"))
        assertEquals("면 100%", text("Cotton 100%"))
    }

    @Test
    fun acceptsFullWidthPercentAndColons() {
        assertEquals("나일론 70% + 스판덱스 30%", text("나일론：70％ 스판덱스：30％"))
    }

    @Test
    fun rejectsWhenTheTotalIsNot100() {
        // 글자를 잘못 읽어 합이 100이 아니면 저장하지 않는다
        assertNull(text("cotton 80% polyester 10%"))
        assertNull(text("세탁 시 중성세제를 사용하세요"))
    }

    @Test
    fun usesTheFirstCompleteGroupWhenShellAndLiningAreBothPrinted() {
        assertEquals("울 70% + 나일론 30%", text("SHELL wool 70% nylon 30% LINING polyester 100%"))
    }

    @Test
    fun longerNamesWinOverShorterOnes() {
        assertEquals("폴리에스터 100%", text("폴리에스터 100%"))
        assertEquals("폴리에스터 100%", text("Polyester 100%"))
    }

    @Test
    fun materialTagFollowsTheDominantFiber() {
        assertEquals("울/트위드", CompositionParser.parse("울 80% 캐시미어 20%")!!.materialTag())
        assertEquals("면", CompositionParser.parse("면 60% 폴리에스터 40%")!!.materialTag())
        assertNull(CompositionParser.parse("폴리에스터 100%")!!.materialTag())
    }
}
