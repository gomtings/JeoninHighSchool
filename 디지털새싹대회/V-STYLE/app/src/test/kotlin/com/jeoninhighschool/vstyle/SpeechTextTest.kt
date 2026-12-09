package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.speech.VoiceCommand
import com.jeoninhighschool.vstyle.speech.parseVoiceCommand
import com.jeoninhighschool.vstyle.speech.isVoiceCancel
import com.jeoninhighschool.vstyle.speech.parseVoiceCommunityPost
import com.jeoninhighschool.vstyle.speech.parseVoiceYesNo
import com.jeoninhighschool.vstyle.ui.withoutEmoji
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {
    @Test
    fun `이모지와 장식 기호를 뺀다`() {
        assertEquals("댓글 전체 읽어주기", "🔊 댓글 전체 읽어주기".withoutEmoji())
        assertEquals("앱 정보 · AI 모듈 관리", "ℹ️ 앱 정보 · AI 모듈 관리".withoutEmoji())
        assertEquals("위치 경기도 화성시", "위치 경기도 화성시".withoutEmoji())
        assertEquals("봄 · 가을", "🍂 봄 · 가을".withoutEmoji())
        assertEquals("선택 완료하고 코디 추천받기", "선택 완료하고 코디 추천받기  →".withoutEmoji())
    }

    @Test
    fun `이모지뿐이면 원래 문구를 쓴다`() {
        assertEquals("🎙️", "🎙️".withoutEmoji())
    }

    @Test
    fun `커뮤니티 글 등록 구어체 명령을 인식하고 투표 선택지를 추출한다`() {
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand("커뮤니티에 글 쓸게"))
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand("커뮤니티에 글 하나만 올려줘"))
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand("오늘 코디 커뮤니티에 올리고 싶어"))

        val draft = parseVoiceCommunityPost("내일 데이트인데 트렌치코트 vs 패딩 중에 뭐 입을까 커뮤니티에 투표 올려줘")
        assertNotNull(draft)
        assertEquals("데이트", draft?.situation)
        assertEquals(true, draft?.wantsVote)
        assertEquals("트렌치코트", draft?.pollA)
        assertEquals("패딩", draft?.pollB)
    }

    @Test
    fun `내용 없이 글쓰기만 요청하면 초안이 없어 받아쓰기로 이어진다`() {
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand("커뮤니티에 글 올려줘"))
        assertNull(parseVoiceCommunityPost("커뮤니티에 글 올려줘"))
    }

    @Test
    fun `받아쓰기로 들은 내용만으로도 초안을 만든다`() {
        val draft = parseVoiceCommunityPost("내일 데이트 때 입을 옷")
        assertNotNull(draft)
        assertEquals("데이트", draft?.situation)
        assertEquals(true, draft?.wantsRecommendation)
    }

    @Test
    fun `등록 확인 질문의 대답을 해석한다`() {
        assertEquals(true, parseVoiceYesNo("네"))
        assertEquals(true, parseVoiceYesNo("응 올려줘"))
        assertEquals(true, parseVoiceYesNo("등록해 주세요."))
        assertEquals(false, parseVoiceYesNo("아니요"))
        assertEquals(false, parseVoiceYesNo("아니 등록하지 마"))
        assertEquals(false, parseVoiceYesNo("올리지마"))
        assertEquals(false, parseVoiceYesNo("잠깐만 수정할게"))
        assertNull(parseVoiceYesNo("음"))
        assertNull(parseVoiceYesNo(""))
    }

    @Test
    fun `짧은 취소 대답만 취소로 본다`() {
        assertTrue(isVoiceCancel("취소"))
        assertTrue(isVoiceCancel("그만할래."))
        assertFalse(isVoiceCancel("내일 데이트 때 입을 옷 추천해줘"))
        assertFalse(isVoiceCancel("오늘 산 옷 그만큼 예쁜지 물어봐줘"))
    }
}
