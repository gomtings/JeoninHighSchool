package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.data.ClothingItem
import com.jeoninhighschool.vstyle.ui.editSavedMessage
import com.jeoninhighschool.vstyle.ui.resultAnnouncement
import com.jeoninhighschool.vstyle.ui.shareSentMessage
import com.jeoninhighschool.vstyle.ui.withEuro
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenMessagesTest {
    private val shirt = ClothingItem(id = 1, category = "상의", label = "흰 반팔 티셔츠", season = "여름")

    @Test
    fun 조사_으로와_로를_받침에_맞춘다() {
        assertEquals("사계절로", withEuro("사계절"))
        assertEquals("여름으로", withEuro("여름"))
        assertEquals("겨울로", withEuro("겨울"))      // ㄹ 받침은 "로"
        assertEquals("봄/가을로", withEuro("봄/가을"))
        assertEquals("면으로", withEuro("면"))
    }

    @Test
    fun 계절만_바꾸면_무엇이_바뀌었는지_말한다() {
        val msg = editSavedMessage(shirt, shirt.copy(season = "사계절"))
        assertEquals("흰 반팔 티셔츠의 착용 계절을 사계절로 저장했어요.", msg)
    }

    @Test
    fun 이름만_바꾸면_이전_이름으로_알린다() {
        val msg = editSavedMessage(shirt, shirt.copy(label = "하얀 티"))
        assertTrue(msg, msg.contains("이름을 하얀 티로 저장했어요"))
    }

    @Test
    fun 여러_개를_바꾸면_모두_말한다() {
        val msg = editSavedMessage(shirt, shirt.copy(season = "겨울", material = "울"))
        assertTrue(msg, msg.contains("착용 계절을 겨울로") && msg.contains("소재를 울로"))
    }

    @Test
    fun 바뀐_게_없거나_옛_값이_없을_때() {
        assertTrue(editSavedMessage(shirt, shirt).contains("바뀐 내용은 없어요"))
        assertEquals("흰 반팔 티셔츠의 정보를 저장했어요.", editSavedMessage(null, shirt))
    }

    @Test
    fun 날씨를_못_불러오면_결과_안내가_먼저_알린다() {
        assertTrue(resultAnnouncement(true).contains("현재 날씨를 확인하지 못했어요"))
        assertTrue(resultAnnouncement(true).contains("오른쪽으로 밀어"))
        assertEquals(false, resultAnnouncement(false).contains("날씨를 확인하지 못"))
    }

    @Test
    fun 문자를_보낸_뒤_의견_보는_곳을_알려_준다() {
        val msg = shareSentMessage("엄마")
        assertTrue(msg, msg.contains("엄마님께 문자를 보냈어요") && msg.contains("가족 공유") && msg.contains("받은 의견 보기"))
    }
}
