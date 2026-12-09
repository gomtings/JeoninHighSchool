package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.ClosetEdit
import com.jeoninhighschool.vstyle.ai.ClosetEditVoiceParser
import com.jeoninhighschool.vstyle.speech.VoiceCommand
import com.jeoninhighschool.vstyle.speech.parseVoiceCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClosetEditVoiceTest {
    @Test
    fun 번호로_삭제() {
        assertEquals(ClosetEdit.Delete("1번"), ClosetEditVoiceParser.parse("1번 옷 삭제해줘"))
    }

    @Test
    fun 설명으로_삭제() {
        assertEquals(ClosetEdit.Delete("파란 청바지"), ClosetEditVoiceParser.parse("파란 청바지 지워줘"))
    }

    @Test
    fun 대상_없이_삭제하면_빈_대상() {
        // "이 옷"은 지시어라 대상이 아니다. 빈 대상이면 하나만 고른 옷을 쓴다
        assertEquals(ClosetEdit.Delete(""), ClosetEditVoiceParser.parse("이 옷 삭제해줘"))
    }

    @Test
    fun 이름_바꾸기() {
        assertEquals(
            ClosetEdit.Rename("2번", "흰 셔츠"),
            ClosetEditVoiceParser.parse("2번 옷 이름을 흰 셔츠로 바꿔줘")
        )
    }

    @Test
    fun 계절_바꾸기() {
        assertEquals(ClosetEdit.SetSeason("3번", "겨울"), ClosetEditVoiceParser.parse("3번 옷 계절을 겨울로 바꿔줘"))
        assertEquals(ClosetEdit.SetSeason("검정 코트", "봄/가을"), ClosetEditVoiceParser.parse("검정 코트 봄 가을용으로 바꿔줘"))
        assertEquals(ClosetEdit.SetSeason("1번", "사계절"), ClosetEditVoiceParser.parse("1번 옷 사계절로 바꿔줘"))
    }

    @Test
    fun 옷_수정이_아닌_말은_null() {
        assertNull(ClosetEditVoiceParser.parse("겨울 옷 찾아줘"))
        assertNull(ClosetEditVoiceParser.parse("댓글 삭제해줘"))
        assertNull(ClosetEditVoiceParser.parse("방금 등록한 거 삭제해줘"))
    }

    @Test
    fun 음성_명령으로_분류된다() {
        listOf("1번 옷 삭제해줘", "파란 청바지 지워줘", "2번 옷 이름을 흰 셔츠로 바꿔줘", "3번 옷 계절을 겨울로 바꿔줘").forEach {
            assertEquals(it, VoiceCommand.EDIT_ITEM, parseVoiceCommand(it))
        }
    }

    @Test
    fun 다른_명령과_섞이지_않는다() {
        assertEquals(VoiceCommand.UNDO_REGISTER, parseVoiceCommand("방금 등록한 거 삭제해"))
        assertFalse(ClosetEditVoiceParser.looksLikeEdit("겨울옷찾아줘"))
        assertTrue(ClosetEditVoiceParser.looksLikeEdit("1번옷삭제해줘"))
    }
}
