package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.share.ContactCandidate
import com.jeoninhighschool.vstyle.share.ShareDialog
import com.jeoninhighschool.vstyle.share.ShareRecipient
import com.jeoninhighschool.vstyle.share.ShareStep
import com.jeoninhighschool.vstyle.share.extractShareTarget
import com.jeoninhighschool.vstyle.share.rankContacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactLookupTest {
    @Test
    fun 받는_사람_이름을_뽑는다() {
        assertEquals("엄마", extractShareTarget("엄마에게 공유해줘"))
        assertEquals("아빠", extractShareTarget("코디를 아빠한테 문자로 보내줘"))
        assertEquals("할머니", extractShareTarget("할머니께 보내줘"))
    }

    @Test
    fun 특정한_사람이_아니면_null() {
        assertNull(extractShareTarget("코디 공유해줘"))
        assertNull(extractShareTarget("가족에게 보내줘"))
        assertNull(extractShareTarget("지인한테 문자 보내줘"))
    }

    private val book = listOf(
        ContactCandidate("우리엄마", "010-1111-2222"),
        ContactCandidate("엄마", "010-3333-4444"),
        ContactCandidate("엄마", "010-3333-4444"),
        ContactCandidate("엄마 집", "02-123-4567"),
        ContactCandidate("엄마친구 영희", "010-5555-6666"),
        ContactCandidate("아빠", "010-7777-8888")
    )

    @Test
    fun 이름이_같은_사람이_먼저이고_같은_번호는_한_번만() {
        val r = rankContacts("엄마", book)
        assertEquals("엄마", r.first().name)
        assertEquals(1, r.count { it.number == "01033334444" })
    }

    @Test
    fun 휴대전화가_아닌_번호와_다른_이름은_뺀다() {
        val r = rankContacts("엄마", book)
        assertTrue(r.none { it.name == "엄마 집" })
        assertTrue(r.none { it.name == "아빠" })
        assertEquals(setOf("엄마", "엄마친구 영희", "우리엄마"), r.map { it.name }.toSet())
    }

    @Test
    fun 번호는_숫자만_남기고_끝_네_자리를_말할_수_있다() {
        val c = rankContacts("아빠", book).single()
        assertEquals("01077778888", c.number)
        assertEquals("8888", c.last4)
    }

    @Test
    fun 빈_이름은_아무도_고르지_않는다() {
        assertTrue(rankContacts("", book).isEmpty())
    }

    @Test
    fun 이름을_말하면_받는_사람_질문_없이_바로_확인한다() {
        val mom = ShareRecipient("엄마", "01033334444")
        val dad = ShareRecipient("아빠", "01077778888")
        val dialog = ShareDialog(listOf(mom, dad))
        val step = dialog.start(preselected = mom)
        assertTrue(step is ShareStep.ConfirmSend)
        assertEquals(mom, (step as ShareStep.ConfirmSend).recipient)
        // 확인 없이는 보내지 않고, "네"일 때만 보낸다
        assertEquals(ShareStep.Send(mom), dialog.onAnswer("네"))
    }

    @Test
    fun 연락처_후보는_번호_끝자리를_함께_말해_확인한다() {
        val c = ShareRecipient("엄마", "01033334444")
        val dialog = ShareDialog(listOf(c), nameFor = { "연락처의 ${it.name}(번호 끝자리 ${it.number.takeLast(4)})님" })
        val step = dialog.start(preselected = c) as ShareStep.ConfirmSend
        assertTrue(step.prompt, step.prompt.contains("번호 끝자리 4444"))
    }
}
