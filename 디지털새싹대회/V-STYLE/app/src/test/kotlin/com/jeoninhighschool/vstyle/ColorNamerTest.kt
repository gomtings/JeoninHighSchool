package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.ColorNamer
import com.jeoninhighschool.vstyle.ai.ColorTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorNamerTest {
    @Test
    fun `큰 분류는 기존 이름을 유지한다`() {
        assertEquals("블랙", ColorNamer.name(10, 10, 10).tag)
        assertEquals("화이트", ColorNamer.name(250, 250, 250).tag)
        assertEquals("그레이", ColorNamer.name(128, 128, 128).tag)
        assertEquals("레드", ColorNamer.name(220, 30, 40).tag)
        assertEquals("네이비", ColorNamer.name(20, 30, 100).tag)
        assertEquals("블루", ColorNamer.name(60, 120, 230).tag)
        assertEquals("그린", ColorNamer.name(40, 160, 70).tag)
    }

    @Test
    fun `세부 이름은 큰 분류보다 구체적이다`() {
        assertEquals("카키", ColorNamer.name(90, 120, 50).detail)
        assertEquals("버건디", ColorNamer.name(120, 20, 40).detail)
        assertEquals("네이비", ColorNamer.name(20, 30, 100).detail)
        assertEquals("차콜 그레이", ColorNamer.name(80, 80, 80).detail)
        assertEquals("핑크", ColorNamer.name(250, 160, 200).detail)
    }

    @Test
    fun `모든 색에 이름이 나온다`() {
        for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51) {
            assertNotNull(ColorNamer.name(r, g, b).detail.takeIf { it.isNotBlank() })
        }
    }

    @Test
    fun `밝기 차이가 큰 조합은 구분된다고 알리고 비슷하면 알리지 않는다`() {
        assertNotNull(ColorTone.pairNote("네이비", "베이지"))
        assertNull(ColorTone.pairNote("네이비", "브라운"))
        assertNull(ColorTone.pairNote("블랙", "블랙"))
    }

    @Test
    fun `밝기가 비슷한 서로 다른 유채색은 헷갈릴 수 있다고 알린다`() {
        val neutral = setOf("블랙", "화이트", "그레이")
        assertNotNull(ColorTone.confusableNote("레드", "그린", neutral))
        assertNull(ColorTone.confusableNote("레드", "그레이", neutral))
        assertNull(ColorTone.confusableNote("레드", "네이비", neutral))
    }

    @Test
    fun `설명에 밝기와 온도가 붙는다`() {
        assertEquals("네이비 (어둡고 차가운 색)", ColorTone.describe("네이비"))
        assertEquals("카키 (중간 밝기의 자연스러운 색)", ColorTone.describe("그린", "카키"))
        assertEquals("기본", ColorTone.describe("기본"))
    }
}

class ColorNamerPixelsTest {
    private fun rgb(r: Int, g: Int, b: Int) = (r shl 16) or (g shl 8) or b

    @Test
    fun `채도가 높고 밝은 주황빛 색은 베이지나 브라운이 아니라 오렌지다`() {
        // 실제 후드티 사진의 픽셀 값
        for ((r, g, b) in listOf(Triple(182, 101, 74), Triple(172, 104, 81), Triple(225, 146, 116), Triple(216, 126, 81))) {
            assertEquals("오렌지", ColorNamer.name(r, g, b).tag)
        }
        assertEquals("진한 오렌지", ColorNamer.name(182, 101, 74).detail)
        assertEquals("오렌지", ColorNamer.name(216, 126, 81).detail)
        // 채도가 낮은 밝은 따뜻한 색은 그대로 베이지
        assertEquals("베이지", ColorNamer.name(215, 190, 160).tag)
    }

    @Test
    fun `어둡거나 탁한 갈색 계열은 브라운으로 남는다`() {
        assertEquals("브라운", ColorNamer.name(110, 70, 45).tag)
        assertEquals("브라운", ColorNamer.name(194, 154, 108).tag)
        assertEquals("카멜", ColorNamer.name(194, 154, 108).detail)
    }

    @Test
    fun `음영이 섞여도 같은 옷은 한 색으로 나온다`() {
        val shade = rgb(120, 66, 48)
        val base = rgb(182, 101, 74)
        val light = rgb(225, 146, 116)
        val white = rgb(250, 250, 250)
        val pixels = IntArray(400) {
            when {
                it % 10 < 4 -> base
                it % 10 < 6 -> shade
                it % 10 < 9 -> light
                else -> white
            }
        }
        val named = ColorNamer.fromPixels(pixels)
        assertEquals("오렌지", named.tag)
    }

    @Test
    fun `무채색 옷은 무채색으로 나온다`() {
        assertEquals("블랙", ColorNamer.fromPixels(IntArray(100) { rgb(15, 15, 18) }).tag)
        assertEquals("화이트", ColorNamer.fromPixels(IntArray(100) { rgb(248, 248, 250) }).tag)
        assertEquals("그레이", ColorNamer.fromPixels(IntArray(100) { rgb(130, 130, 132) }).tag)
    }

    @Test
    fun `두 색이 섞인 옷은 더 많은 색을 고르고 확신도가 낮다`() {
        val navy = rgb(20, 30, 100)
        val red = rgb(210, 30, 40)
        val mixed = ColorNamer.fromPixels(IntArray(100) { if (it < 60) navy else red })
        assertEquals("네이비", mixed.tag)
        assertTrue(mixed.confidence < 0.7f)
        val pure = ColorNamer.fromPixels(IntArray(100) { navy })
        assertTrue(pure.confidence > 0.95f)
    }
}

class ColorNamerCoverageTest {
    /** 세부 이름이 속해야 하는 큰 분류. 이름과 분류가 어긋나면 옷 이름은 한 색인데 코디 규칙은 다른 색으로 보게 된다. */
    private val expectedTag = mapOf(
        "블랙" to "블랙", "화이트" to "화이트",
        "그레이" to "그레이", "차콜 그레이" to "그레이", "라이트 그레이" to "그레이",
        "브라운" to "브라운", "다크 브라운" to "브라운", "카멜" to "브라운", "테라코타" to "브라운", "더스티 로즈" to "브라운",
        "베이지" to "베이지", "아이보리 베이지" to "베이지", "크림" to "베이지",
        "오렌지" to "오렌지", "진한 오렌지" to "오렌지", "살구색" to "오렌지",
        "레드" to "레드", "버건디" to "레드", "코랄 핑크" to "레드",
        "옐로우" to "옐로우", "머스터드" to "옐로우",
        "그린" to "그린", "다크 그린" to "그린", "라이트 그린" to "그린", "라임 그린" to "그린", "에메랄드" to "그린",
        "카키" to "그린", "올리브" to "그린", "다크 틸" to "그린",
        "블루" to "블루", "라이트 블루" to "블루", "스카이 블루" to "블루", "라벤더 블루" to "블루", "민트" to "블루", "청록" to "블루",
        "네이비" to "네이비",
        "퍼플" to "퍼플/핑크", "다크 퍼플" to "퍼플/핑크", "라벤더" to "퍼플/핑크", "와인" to "퍼플/핑크",
        "자주" to "퍼플/핑크", "핑크" to "퍼플/핑크", "핫 핑크" to "퍼플/핑크", "연한 핑크" to "퍼플/핑크"
    )

    @Test
    fun `어떤 색도 기본으로 빠지지 않고 세부 이름이 큰 분류와 어긋나지 않는다`() {
        val problems = ArrayList<String>()
        loop@ for (r in 0..255 step 5) for (g in 0..255 step 5) for (b in 0..255 step 5) {
            val named = ColorNamer.name(r, g, b)
            val want = expectedTag[named.detail]
            when {
                named.tag == ColorNamer.DEFAULT || named.detail == ColorNamer.DEFAULT -> problems += "기본: ($r,$g,$b)"
                want == null -> problems += "이름표에 없는 세부 이름 ${named.detail}: ($r,$g,$b)"
                want != named.tag -> problems += "${named.detail}는 ${want}여야 하는데 ${named.tag}: ($r,$g,$b)"
            }
            if (problems.size > 20) break@loop
        }
        assertTrue(problems.take(20).joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun `색상각 경계값도 빠지지 않는다`() {
        // 예전에는 색상각 9.5, 40.5, 70.5, 160.5, 260.5, 340.5도가 "기본"이 됐다
        for (hue in listOf(9.5f, 40.5f, 70.5f, 160.5f, 260.5f, 340.5f)) {
            val c = java.awt.Color.getHSBColor(hue / 360f, 0.7f, 0.7f)
            val named = ColorNamer.name(c.red, c.green, c.blue)
            assertTrue("색상각 $hue → ${named.tag}", named.tag != ColorNamer.DEFAULT)
        }
    }

    @Test
    fun `올리브 크림 연한 핑크 어두운 청록이 알맞은 분류로 간다`() {
        assertEquals("그린", ColorNamer.name(110, 110, 40).tag)       // 올리브
        assertEquals("베이지", ColorNamer.name(235, 225, 185).tag)    // 크림
        assertEquals("퍼플/핑크", ColorNamer.name(235, 190, 195).tag) // 연한 핑크
        assertEquals("그린", ColorNamer.name(0, 85, 75).tag)          // 어두운 청록
    }
}
