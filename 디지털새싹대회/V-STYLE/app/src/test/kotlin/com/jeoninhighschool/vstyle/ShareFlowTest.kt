package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.share.ShareDialog
import com.jeoninhighschool.vstyle.share.ShareRecipient
import com.jeoninhighschool.vstyle.share.ShareStep
import com.jeoninhighschool.vstyle.share.allowSms
import com.jeoninhighschool.vstyle.share.deserializeRecipients
import com.jeoninhighschool.vstyle.share.matchRecipient
import com.jeoninhighschool.vstyle.share.normalizeKoreanMobile
import com.jeoninhighschool.vstyle.share.serializeRecipients
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareFlowTest {
    private val mom = ShareRecipient("엄마", "01011112222")
    private val dad = ShareRecipient("아빠", "01033334444")
    private val momFriend = ShareRecipient("엄마친구", "01055556666")

    // ---------- 전화번호 ----------

    @Test
    fun 휴대전화_번호를_숫자만_남겨_정리한다() {
        assertEquals("01012345678", normalizeKoreanMobile("010-1234-5678"))
        assertEquals("01012345678", normalizeKoreanMobile("010 1234 5678"))
        assertEquals("0111234567", normalizeKoreanMobile("011-123-4567"))
        assertEquals("01012345678", normalizeKoreanMobile("+82 10-1234-5678"))
        assertEquals("01012345678", normalizeKoreanMobile("82010-1234-5678"))
    }

    @Test
    fun 휴대전화가_아니거나_짧으면_거절한다() {
        assertNull(normalizeKoreanMobile("02-123-4567"))
        assertNull(normalizeKoreanMobile("1234"))
        assertNull(normalizeKoreanMobile("010-12-34"))
        assertNull(normalizeKoreanMobile(""))
        assertNull(normalizeKoreanMobile("010-1234-56789012"))
    }

    // ---------- 수신자 고르기 ----------

    @Test
    fun 말한_이름으로_수신자를_고른다() {
        val list = listOf(mom, dad)
        assertEquals(mom, matchRecipient("엄마한테 보내줘", list))
        assertEquals(dad, matchRecipient("아빠", list))
        assertEquals(mom, matchRecipient("엄 마", list))
    }

    @Test
    fun 이름이_둘_다_들어_있으면_고르지_않는다() {
        assertNull(matchRecipient("엄마 아빠", listOf(mom, dad)))
    }

    @Test
    fun 한_이름이_다른_이름을_품으면_더_긴_이름을_고른다() {
        assertEquals(momFriend, matchRecipient("엄마친구한테", listOf(mom, momFriend)))
        assertEquals(mom, matchRecipient("엄마한테", listOf(mom, momFriend)))
    }

    @Test
    fun 없는_이름이나_빈_말은_null() {
        assertNull(matchRecipient("삼촌", listOf(mom, dad)))
        assertNull(matchRecipient("", listOf(mom, dad)))
    }

    // ---------- 확인 대화: 명확한 "네"일 때만 보낸다 ----------

    @Test
    fun 한_명이면_누구에게인지_묻지_않고_바로_확인한다() {
        val step = ShareDialog(listOf(mom)).start()
        assertTrue(step is ShareStep.ConfirmSend)
        assertEquals(mom, (step as ShareStep.ConfirmSend).recipient)
    }

    @Test
    fun 여럿이면_먼저_누구에게인지_묻는다() {
        val step = ShareDialog(listOf(mom, dad)).start()
        assertTrue(step is ShareStep.AskRecipient)
        assertTrue((step as ShareStep.AskRecipient).prompt.contains("엄마"))
    }

    @Test
    fun 등록된_사람이_없으면_보내지_않고_그만둔다() {
        assertTrue(ShareDialog(emptyList()).start() is ShareStep.GiveUp)
    }

    @Test
    fun 이름을_말하고_네라고_해야_발송한다() {
        val dialog = ShareDialog(listOf(mom, dad))
        dialog.start()
        val confirm = dialog.onAnswer("엄마")
        assertTrue(confirm is ShareStep.ConfirmSend)
        assertEquals(ShareStep.Send(mom), dialog.onAnswer("네"))
    }

    @Test
    fun 수신자를_말한_것만으로는_발송하지_않는다() {
        val dialog = ShareDialog(listOf(mom, dad))
        dialog.start()
        assertFalse(dialog.onAnswer("엄마") is ShareStep.Send)
    }

    @Test
    fun 아니요라고_하면_취소하지_않고_다시_묻는다() {
        val dialog = ShareDialog(listOf(mom, dad))
        dialog.start()
        dialog.onAnswer("엄마")
        val again = dialog.onAnswer("아니요")
        assertTrue(again is ShareStep.AskRecipient)
        assertTrue((again as ShareStep.AskRecipient).prompt.contains("취소"))
        assertEquals(1, dialog.rejections)
        // 이어서 다른 사람을 골라 보낼 수 있다
        dialog.onAnswer("아빠")
        assertEquals(ShareStep.Send(dad), dialog.onAnswer("응"))
    }

    @Test
    fun 한_명뿐일_때_아니요라고_하면_같은_질문을_다시_한다() {
        val dialog = ShareDialog(listOf(mom))
        dialog.start()
        repeat(5) {
            val step = dialog.onAnswer("아니")
            assertTrue(step is ShareStep.ConfirmSend)
            assertTrue((step as ShareStep.ConfirmSend).prompt.contains("취소"))
        }
        assertEquals(5, dialog.rejections)
        assertEquals(ShareStep.Send(mom), dialog.onAnswer("네"))
    }

    @Test
    fun 취소나_그만이라고_하면_멈춘다() {
        for (word in listOf("취소", "그만", "하지마")) {
            val dialog = ShareDialog(listOf(mom))
            dialog.start()
            assertTrue("$word", dialog.onAnswer(word) is ShareStep.Cancelled)
        }
    }

    @Test
    fun 수신자를_묻는_중에도_취소할_수_있다() {
        val dialog = ShareDialog(listOf(mom, dad))
        dialog.start()
        assertTrue(dialog.onAnswer("취소") is ShareStep.Cancelled)
    }

    @Test
    fun 알아듣지_못하면_세_번까지_다시_묻고_그다음엔_보내지_않고_그만둔다() {
        val dialog = ShareDialog(listOf(mom))
        dialog.start()
        assertTrue(dialog.onAnswer("웅얼웅얼") is ShareStep.ConfirmSend)
        assertTrue(dialog.onAnswer("") is ShareStep.ConfirmSend)
        assertTrue(dialog.onAnswer("음...") is ShareStep.GiveUp)
    }

    @Test
    fun 알아듣지_못한_횟수는_알아들으면_다시_센다() {
        val dialog = ShareDialog(listOf(mom, dad))
        dialog.start()
        dialog.onAnswer("웅얼")
        dialog.onAnswer("웅얼")
        assertTrue(dialog.onAnswer("엄마") is ShareStep.ConfirmSend)
        assertTrue(dialog.onAnswer("웅얼") is ShareStep.ConfirmSend)
        assertTrue(dialog.onAnswer("웅얼") is ShareStep.ConfirmSend)
        assertEquals(ShareStep.Send(mom), dialog.onAnswer("네"))
    }

    @Test
    fun 부정과_긍정이_섞이면_부정이_우선이라_보내지_않는다() {
        val dialog = ShareDialog(listOf(mom))
        dialog.start()
        assertFalse(dialog.onAnswer("아니요 보내지 마") is ShareStep.Send)
    }

    @Test
    fun 확인_문구에_코디_요약이_들어간다() {
        val step = ShareDialog(listOf(mom), summary = "흰 셔츠와 청바지").start() as ShareStep.ConfirmSend
        assertTrue(step.prompt.contains("흰 셔츠와 청바지"))
        assertTrue(step.prompt.contains("엄마"))
    }

    // ---------- 발송 한도 ----------

    @Test
    fun 같은_번호에_30초_안에_다시_보내지_못한다() {
        val now = 1_000_000L
        val history = listOf(now - 10_000L to "01011112222")
        assertFalse(allowSms(history, "01011112222", now))
        assertTrue(allowSms(history, "01033334444", now))
        assertTrue(allowSms(history, "01011112222", now + 30_000L))
    }

    @Test
    fun 하루_열_통을_넘으면_막는다() {
        val now = 100L * 24 * 60 * 60 * 1000
        val ten = (1..10).map { (now - it * 60_000L) to "010000000$it" }
        assertFalse(allowSms(ten, "01099998888", now))
        // 24시간이 지난 기록은 세지 않는다
        val old = (1..10).map { (now - 25L * 60 * 60 * 1000) to "010000000$it" }
        assertTrue(allowSms(old, "01099998888", now))
    }

    // ---------- 수신자 저장 ----------

    @Test
    fun 수신자_목록을_저장하고_다시_읽는다() {
        val text = serializeRecipients(listOf(mom, dad))
        assertEquals(listOf(mom, dad), deserializeRecipients(text))
    }

    @Test
    fun 잘못된_줄은_건너뛴다() {
        val text = "엄마\t01011112222\n이상한줄\n\t01033334444\n아빠\t123"
        assertEquals(listOf(mom), deserializeRecipients(text))
    }

    @Test
    fun 이름에_탭이나_줄바꿈이_있어도_저장_형식이_깨지지_않는다() {
        val tricky = ShareRecipient("엄\t마\n", "01011112222")
        val back = deserializeRecipients(serializeRecipients(listOf(tricky)))
        assertEquals(1, back.size)
        assertEquals("01011112222", back[0].number)
    }
}
