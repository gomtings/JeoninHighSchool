package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.ClosetQueryParser
import com.jeoninhighschool.vstyle.data.ClothingItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClosetQueryParserTest {

    private val blueJeans = ClothingItem(
        category = "하의",
        label = "블루 슬랙스 / 팬츠 / 청바지",
        colorTag = "블루",
        season = "사계절",
        tags = "무지,데님,캐주얼"
    )

    @Test
    fun parse_colorCategoryAndTag() {
        val filter = ClosetQueryParser.parse("파란 청바지 찾아줘")

        assertEquals("블루", filter.color)
        assertEquals("하의", filter.category)
        assertEquals(setOf("데님"), filter.tags)
    }

    @Test
    fun parse_colorAndCategory() {
        val filter = ClosetQueryParser.parse("검정 아우터")

        assertEquals("블랙", filter.color)
        assertEquals("아우터", filter.category)
        assertTrue(filter.tags.isEmpty())
    }

    @Test
    fun parse_patternAndSleeveLength() {
        val filter = ClosetQueryParser.parse("줄무늬 반팔 셔츠")

        assertEquals("상의", filter.category)
        assertEquals(setOf("스트라이프"), filter.tags)
        assertEquals(setOf("반팔"), filter.labelKeywords)
    }

    @Test
    fun parse_interviewDoesNotMatchCottonTag() {
        val filter = ClosetQueryParser.parse("면접 볼 때 입을 옷")

        assertEquals(setOf("포멀"), filter.tags)
    }

    @Test
    fun parse_season() {
        assertEquals("여름", ClosetQueryParser.parse("여름에 입을 시원한 옷").season)
        assertEquals("겨울", ClosetQueryParser.parse("따뜻한 옷").season)
        assertEquals("봄/가을", ClosetQueryParser.parse("가을 재킷").season)
    }

    @Test
    fun parse_firstColorInSentenceWins() {
        assertEquals("레드", ClosetQueryParser.parse("빨간 원피스").color)
        assertEquals("원피스", ClosetQueryParser.parse("빨간 원피스").category)
        assertEquals("화이트", ClosetQueryParser.parse("하얀 티셔츠에 검정 바지").color)
    }

    @Test
    fun parse_unknownSentenceIsEmpty() {
        assertTrue(ClosetQueryParser.parse("아무말 대잔치").isEmpty)
    }

    @Test
    fun matches_requiresAllConditions() {
        assertTrue(ClosetQueryParser.parse("파란 청바지").matches(blueJeans))
        assertFalse(ClosetQueryParser.parse("검정 청바지").matches(blueJeans))
        assertFalse(ClosetQueryParser.parse("파란 아우터").matches(blueJeans))
    }

    @Test
    fun matches_tagsCanBeIgnored() {
        val untagged = blueJeans.copy(tags = "")
        val filter = ClosetQueryParser.parse("파란 청바지")

        assertFalse(filter.matches(untagged))
        assertTrue(filter.matches(untagged, includeTags = false))
        assertTrue(filter.withoutTags().tags.isEmpty())
    }

    @Test
    fun matches_allSeasonItemsMatchAnySeason() {
        assertTrue(ClosetQueryParser.parse("여름 바지").matches(blueJeans))
        assertFalse(ClosetQueryParser.parse("여름 바지").matches(blueJeans.copy(season = "겨울/봄가을")))
        assertTrue(ClosetQueryParser.parse("가을 바지").matches(blueJeans.copy(season = "겨울/봄가을")))
    }

    @Test
    fun parse_shoesAndBags() {
        val shoes = ClosetQueryParser.parse("흰 운동화 찾아줘")
        assertEquals("화이트", shoes.color)
        assertEquals("신발", shoes.category)
        assertEquals(setOf("운동화"), shoes.labelKeywords)

        val bag = ClosetQueryParser.parse("검정 가방")
        assertEquals("블랙", bag.color)
        assertEquals("액세서리", bag.category)
        assertEquals(setOf("가방"), bag.labelKeywords)
    }

    @Test
    fun parse_newAccessories() {
        val watch = ClosetQueryParser.parse("검정 시계 보여줘")
        assertEquals("액세서리", watch.category)
        assertEquals(setOf("시계"), watch.labelKeywords)

        assertEquals("액세서리", ClosetQueryParser.parse("선글라스").category)
        assertEquals("액세서리", ClosetQueryParser.parse("목도리").category)
    }

    @Test
    fun matches_registeredAccessory() {
        val bag = ClothingItem(category = "액세서리", label = "블랙 가방 (핸드백)", colorTag = "블랙")

        assertTrue(ClosetQueryParser.parse("검정 가방").matches(bag))
        assertFalse(ClosetQueryParser.parse("검정 모자").matches(bag))
        assertFalse(ClosetQueryParser.parse("흰 가방").matches(bag))
    }

    @Test
    fun parseLlmJson_dropsValuesOutsideVocabulary() {
        // org.json은 단위 테스트(JVM)에서 동작하지 않으므로 JSON이 아닌 입력만 검증한다
        assertNull(ClosetQueryParser.parseLlmJson("죄송합니다, 이해하지 못했어요."))
    }

    @Test
    fun parse_detailColorWordsMapToLargeColors() {
        assertEquals("그린", ClosetQueryParser.parse("카키 바지 찾아줘").color)
        assertEquals("그린", ClosetQueryParser.parse("올리브색 셔츠").color)
        assertEquals("레드", ClosetQueryParser.parse("버건디 니트").color)
        assertEquals("베이지", ClosetQueryParser.parse("크림색 코트").color)
        assertEquals("오렌지", ClosetQueryParser.parse("주황색 후드").color)
        assertEquals("퍼플/핑크", ClosetQueryParser.parse("라벤더 셔츠").color)
        // "자주"는 색이 아니라 "자주 입는"이라는 뜻일 수 있다
        assertNull(ClosetQueryParser.parse("자주 입는 옷").color)
    }

    @Test
    fun followUpFilter_mergesAndModifiesWithoutStaleKeywords() {
        val initial = ClosetQueryParser.parse("파란 청바지")
        assertEquals("하의", initial.category)
        assertEquals("블루", initial.color)
        assertEquals(setOf("데님"), initial.tags)

        // 추가 색상 조건만 발화 -> 직전 카테고리·태그 유지하고 색만 교체
        val colorUpdateText = "검정색으로"
        val colorIncoming = ClosetQueryParser.parse(colorUpdateText)
        assertTrue(ClosetQueryParser.shouldMergeFollowUp(colorUpdateText, initial, colorIncoming))
        val recolored = ClosetQueryParser.merge(initial, colorUpdateText, colorIncoming)
        assertEquals("하의", recolored.category)
        assertEquals("블랙", recolored.color)
        assertEquals(setOf("데님"), recolored.tags)

        // 색상 빼고 여름 조건 추가
        val removeColorText = "색상 빼고 여름용"
        val seasonIncoming = ClosetQueryParser.parse(removeColorText)
        assertTrue(ClosetQueryParser.shouldMergeFollowUp(removeColorText, recolored, seasonIncoming))
        val summerUpdated = ClosetQueryParser.merge(recolored, removeColorText, seasonIncoming)
        assertNull(summerUpdated.color)
        assertEquals("하의", summerUpdated.category)
        assertEquals("여름", summerUpdated.season)

        // 카테고리 교체 시 기존 슬랙스/스커트 등 labelKeywords와 태그가 남지 않아야 함
        val skirtBase = ClosetQueryParser.parse("검정 치마")
        val outerUpdateText = "아우터로 바꿔줘"
        val outerIncoming = ClosetQueryParser.parse(outerUpdateText)
        assertTrue(ClosetQueryParser.shouldMergeFollowUp(outerUpdateText, skirtBase, outerIncoming))
        val outerMerged = ClosetQueryParser.merge(skirtBase, outerUpdateText, outerIncoming)
        assertEquals("아우터", outerMerged.category)
        assertEquals("블랙", outerMerged.color)
        assertTrue(outerMerged.labelKeywords.isEmpty())

        // 완전한 새 품목 검색은 이어 붙이지 않고 새로 검색
        val freshText = "흰 티셔츠 찾아줘"
        assertFalse(ClosetQueryParser.shouldMergeFollowUp(freshText, initial, ClosetQueryParser.parse(freshText)))
    }
}
