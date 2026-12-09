package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.community.PhotoDescriber
import com.jeoninhighschool.vstyle.community.PhotoDescriber.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoDescriberTest {

    private fun part(category: String, label: String, color: String = "기본", detail: String = "") =
        Part(category, label, detail, color)

    @Test
    fun `옷이 없으면 설명을 만들지 않는다`() {
        assertNull(PhotoDescriber.describe(emptyList()))
    }

    @Test
    fun `종류와 색으로 문장을 만든다`() {
        val text = PhotoDescriber.describe(
            listOf(part("아우터", "긴팔 아우터 / 재킷", "베이지"), part("하의", "슬랙스 / 팬츠 / 청바지", "블랙"))
        )
        assertEquals("코디 사진: 베이지 긴팔 아우터, 블랙 슬랙스", text)
    }

    @Test
    fun `슬래시로 묶인 라벨은 첫 이름만 쓴다`() {
        val text = PhotoDescriber.describe(listOf(part("상의", "반팔 상의 / 티셔츠")))!!
        assertEquals("코디 사진: 반팔 상의", text)
        assertFalse(text.contains("/"))
    }

    @Test
    fun `세부 색 이름이 있으면 그것을 쓴다`() {
        val text = PhotoDescriber.describe(listOf(part("상의", "긴팔 상의 / 셔츠", color = "그린", detail = "카키")))
        assertEquals("코디 사진: 카키 긴팔 상의", text)
    }

    @Test
    fun `색 이름의 슬래시는 또는으로 바꾼다`() {
        val text = PhotoDescriber.describe(listOf(part("상의", "민소매 / 나시", color = "퍼플/핑크")))!!
        assertEquals("코디 사진: 퍼플 또는 핑크 민소매", text)
        assertFalse(text.contains("/"))
    }

    @Test
    fun `색을 모르거나 라벨에 이미 있으면 색을 붙이지 않는다`() {
        assertEquals("코디 사진: 스커트", PhotoDescriber.describe(listOf(part("하의", "스커트", "기본"))))
        assertEquals("코디 사진: 스커트", PhotoDescriber.describe(listOf(part("하의", "스커트", color = ""))))
        assertEquals("코디 사진: 카키 스커트", PhotoDescriber.describe(listOf(part("하의", "카키 스커트", color = "그린", detail = "카키"))))
    }

    @Test
    fun `위에서 아래로 겉옷부터 신발 순으로 말한다`() {
        val text = PhotoDescriber.describe(
            listOf(part("신발", "스니커즈", "화이트"), part("하의", "스커트", "블랙"), part("아우터", "긴팔 아우터", "그레이"), part("상의", "긴팔 상의", "화이트"))
        )
        assertEquals("코디 사진: 그레이 긴팔 아우터, 화이트 긴팔 상의, 블랙 스커트, 화이트 스니커즈", text)
    }

    @Test
    fun `같은 문장은 한 번만 말하고 최대 4개까지만 말한다`() {
        val same = PhotoDescriber.describe(listOf(part("상의", "긴팔 상의", "블랙"), part("상의", "긴팔 상의", "블랙")))
        assertEquals("코디 사진: 블랙 긴팔 상의", same)

        val many = PhotoDescriber.describe(
            listOf(
                part("아우터", "긴팔 아우터"), part("상의", "긴팔 상의"), part("하의", "스커트"),
                part("신발", "스니커즈"), part("가방", "토트백"), part("모자", "캡")
            )
        )!!
        assertEquals(4, many.removePrefix("코디 사진: ").split(", ").size)
    }

    @Test
    fun `서버 한도(300자) 안에 들어온다`() {
        val long = List(4) { part("상의", "아주".repeat(60) + "긴 이름 $it", "블랙") }
        assertTrue(PhotoDescriber.describe(long)!!.length <= 300)
    }

    @Test
    fun `알 수 없는 종류도 말하고 맨 뒤에 둔다`() {
        val text = PhotoDescriber.describe(listOf(part("액세서리", "벨트", "브라운"), part("상의", "긴팔 상의", "블랙")))
        assertEquals("코디 사진: 블랙 긴팔 상의, 브라운 벨트", text)
    }
}
