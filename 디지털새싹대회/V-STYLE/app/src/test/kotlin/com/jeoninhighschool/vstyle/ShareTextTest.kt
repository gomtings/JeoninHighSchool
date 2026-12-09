package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.community.ShareComment
import com.jeoninhighschool.vstyle.community.ShareEntry
import com.jeoninhighschool.vstyle.community.ShareInbox
import com.jeoninhighschool.vstyle.data.ClothingItem
import com.jeoninhighschool.vstyle.share.buildShareSms
import com.jeoninhighschool.vstyle.share.buildShareSummary
import com.jeoninhighschool.vstyle.share.formatKoreanMobile
import com.jeoninhighschool.vstyle.share.shareItemLine
import com.jeoninhighschool.vstyle.share.speakShareComment
import com.jeoninhighschool.vstyle.share.speakShareInbox
import com.jeoninhighschool.vstyle.share.speakShareSummary
import com.jeoninhighschool.vstyle.speech.VoiceCommand
import com.jeoninhighschool.vstyle.speech.parseVoiceCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareTextTest {
    private fun item(category: String, label: String, color: String = "기본") =
        ClothingItem(category = category, label = label, colorTag = color)

    private fun comment(id: Long, name: String, reaction: String?, content: String, isNew: Boolean) =
        ShareComment(id, name, reaction, content, "2026-11-20 10:00:00", isNew)

    // ---------- 음성 명령 ----------

    @Test
    fun 코디_공유해줘는_코디_추천이_아니라_공유로_해석한다() {
        assertEquals(VoiceCommand.SHARE_OUTFIT, parseVoiceCommand("코디 공유해 줘"))
        assertEquals(VoiceCommand.SHARE_OUTFIT, parseVoiceCommand("이 코디 가족에게 보내줘"))
        assertEquals(VoiceCommand.SHARE_OUTFIT, parseVoiceCommand("엄마한테 문자 보내줘"))
        assertEquals(VoiceCommand.SHARE_OUTFIT, parseVoiceCommand("가족한테 의견 물어봐 줘"))
        assertEquals(VoiceCommand.SHARE_OUTFIT, parseVoiceCommand("코디 문자로 공유해 줘"))
    }

    @Test
    fun 받은_의견_읽기_명령() {
        assertEquals(VoiceCommand.READ_SHARE_COMMENTS, parseVoiceCommand("받은 의견 읽어 줘"))
        assertEquals(VoiceCommand.READ_SHARE_COMMENTS, parseVoiceCommand("가족 의견 알려 줘"))
        assertEquals(VoiceCommand.READ_SHARE_COMMENTS, parseVoiceCommand("의견 확인해 줘"))
    }

    @Test
    fun 커뮤니티_글쓰기와_기존_명령은_그대로다() {
        assertEquals(VoiceCommand.RECOMMEND, parseVoiceCommand("코디 추천해 줘"))
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand("내일 데이트때 입을 옷 추천을 받고 싶거든? 커뮤니티에 글 올려줘."))
        assertEquals(VoiceCommand.GOTO_COMMUNITY, parseVoiceCommand("커뮤니티 가줘"))
        assertEquals(VoiceCommand.NEXT_OUTFIT, parseVoiceCommand("다른 코디 보여 줘"))
        assertEquals(VoiceCommand.STOP, parseVoiceCommand("그만"))
    }

    @Test
    fun 커뮤니티에_공유는_가족_공유로_보지_않는다() {
        assertFalse(parseVoiceCommand("커뮤니티에 공유해 줘") == VoiceCommand.SHARE_OUTFIT)
    }

    // ---------- 문구 ----------

    @Test
    fun 옷_한_줄_요약은_기본_색을_뺀다() {
        assertEquals("상의: 흰색 셔츠", shareItemLine(item("상의", "셔츠", "흰색")))
        assertEquals("하의: 청바지", shareItemLine(item("하의", "청바지")))
        assertEquals("하의: 청바지", shareItemLine(item("하의", "청바지", "  ")))
    }

    @Test
    fun 서버에_올릴_요약은_옷마다_한_줄이다() {
        val text = buildShareSummary(listOf(item("상의", "셔츠", "흰색"), item("하의", "청바지", "파란색")))
        assertEquals("• 상의: 흰색 셔츠\n• 하의: 파란색 청바지", text)
    }

    @Test
    fun 요약이_길면_줄_단위로_자른다() {
        val many = (1..100).map { item("상의", "아주긴이름의옷$it", "빨간색") }
        val text = buildShareSummary(many, maxChars = 100)
        assertTrue(text.length <= 100)
        assertTrue(text.lines().all { it.startsWith("• ") && it.contains("아주긴이름의옷") })
    }

    @Test
    fun 읽어_주는_요약은_세_벌까지만() {
        val items = listOf(item("상의", "셔츠", "흰색"), item("하의", "청바지"), item("신발", "운동화"), item("아우터", "코트"), item("액세서리", "시계"))
        assertEquals("상의 흰색 셔츠, 하의 청바지, 신발 운동화 외 2벌", speakShareSummary(items))
        assertEquals("상의 셔츠", speakShareSummary(listOf(item("상의", "셔츠"))))
    }

    @Test
    fun 문자_본문에는_링크와_안내만_담는다() {
        val url = "https://example.com/style/s.php?t=0123456789abcdef0123456789abcdef"
        val sms = buildShareSms(url)
        assertTrue(sms.contains(url))
        assertTrue(sms.startsWith("[V-STYLE]"))
        // 옷 이름·사람 이름 같은 내용은 들어가지 않는다
        assertFalse(sms.contains("셔츠"))
    }

    @Test
    fun 번호를_화면용으로_꾸민다() {
        assertEquals("010-1234-5678", formatKoreanMobile("01012345678"))
        assertEquals("011-123-4567", formatKoreanMobile("0111234567"))
        assertEquals("123", formatKoreanMobile("123"))
    }

    // ---------- 받은 의견 읽기 ----------

    @Test
    fun 의견_한_개를_읽어_준다() {
        assertEquals("엄마님이 잘 어울려요, 색이 예뻐요", speakShareComment(comment(1, "엄마", "잘 어울려요", "색이 예뻐요", true)))
        assertEquals("가족·지인님이 다른 옷이 좋겠어요", speakShareComment(comment(2, "", "다른 옷이 좋겠어요", "", true)))
        assertEquals("아빠님이 바지가 길어요", speakShareComment(comment(3, "아빠", null, "바지가 길어요", true)))
    }

    private fun inbox(vararg comments: ShareComment) = ShareInbox(
        comments.count { it.isNew },
        listOf(ShareEntry(1, "• 상의: 셔츠", "2026-11-20 09:00:00", "2026-11-27 09:00:00", true, comments.toList()))
    )

    @Test
    fun 새_의견이_없으면_그렇게_알린다() {
        assertEquals("아직 받은 의견이 없어요.", speakShareInbox(inbox()))
        assertTrue(speakShareInbox(inbox(comment(1, "엄마", "잘 어울려요", "", false))).contains("새로 받은 의견은 없어요"))
    }

    @Test
    fun 새_의견은_최근_것부터_세_개까지_읽고_나머지는_화면으로_안내한다() {
        val text = speakShareInbox(
            inbox(
                comment(1, "엄마", "잘 어울려요", "", true),
                comment(2, "아빠", null, "좋아", true),
                comment(3, "이모", null, "예뻐", true),
                comment(4, "삼촌", null, "멋져", true)
            )
        )
        assertTrue(text.startsWith("코디 공유에 새 의견이 4개 도착했어요."))
        assertTrue(text.contains("삼촌님이 멋져"))
        assertFalse(text.contains("엄마님"))
        assertTrue(text.endsWith("나머지는 화면에서 확인해 주세요."))
    }
}
