package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.ConceptVoice
import com.jeoninhighschool.vstyle.ai.ConceptVoiceParser
import com.jeoninhighschool.vstyle.ui.situations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConceptVoiceTest {
    @Test
    fun 상황_이름을_말하면_그_카드를_고른다() {
        assertEquals(ConceptVoice.Select("데이트"), ConceptVoiceParser.parse("데이트로 골라줘"))
        assertEquals(ConceptVoice.Select("등교/출근"), ConceptVoiceParser.parse("출근할 때 입을 거야"))
        assertEquals(ConceptVoice.Select("운동"), ConceptVoiceParser.parse("운동으로 할래"))
        assertEquals(ConceptVoice.Select("일상"), ConceptVoiceParser.parse("편안한 일상"))
    }

    @Test
    fun 고르는_이름은_화면의_상황_카드와_같다() {
        val names = situations.map { it.name }.toSet()
        listOf("출근", "데이트", "운동", "일상").forEach {
            val result = ConceptVoiceParser.parse(it) as ConceptVoice.Select
            assertTrue("${result.name}가 화면에 없음", result.name in names)
        }
    }

    @Test
    fun 두_상황이_섞이면_고르지_않는다() {
        assertNull(ConceptVoiceParser.parse("데이트나 운동"))
    }

    @Test
    fun 선택_완료는_진행이다() {
        assertEquals(ConceptVoice.Proceed, ConceptVoiceParser.parse("선택 완료"))
        assertEquals(ConceptVoice.Proceed, ConceptVoiceParser.parse("이대로 해줘"))
    }

    @Test
    fun 상관없는_말은_null() {
        assertNull(ConceptVoiceParser.parse("파란 청바지 찾아줘"))
        assertNull(ConceptVoiceParser.parse(""))
    }
}
