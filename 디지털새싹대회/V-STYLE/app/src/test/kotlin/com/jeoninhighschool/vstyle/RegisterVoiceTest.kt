package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.speech.VoiceCommand
import com.jeoninhighschool.vstyle.speech.parseVoiceCommand
import org.junit.Assert.assertEquals
import org.junit.Test

class RegisterVoiceTest {
    @Test
    fun 옷_등록을_시작하는_자연스러운_말을_알아듣는다() {
        listOf("옷 등록하기", "옷 등록해줘", "새 옷 등록할래", "옷 추가해줘", "스캔해줘", "옷 촬영해줘").forEach {
            val c = parseVoiceCommand(it)
            assert(c == VoiceCommand.REGISTER || c == VoiceCommand.SCAN) { "$it -> $c" }
        }
    }

    @Test
    fun 카메라_열기는_카메라_이동이다() {
        assertEquals(VoiceCommand.GOTO_CAMERA, parseVoiceCommand("카메라 열어줘"))
    }

    @Test
    fun 등록_취소는_되돌리기로_남는다() {
        assertEquals(VoiceCommand.UNDO_REGISTER, parseVoiceCommand("방금 등록한 거 취소해"))
        assertEquals(VoiceCommand.UNDO_REGISTER, parseVoiceCommand("등록 취소"))
    }

    @Test
    fun 커뮤니티_글_등록은_옷_등록이_아니다() {
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand("커뮤니티에 글 올려줘"))
    }
}
