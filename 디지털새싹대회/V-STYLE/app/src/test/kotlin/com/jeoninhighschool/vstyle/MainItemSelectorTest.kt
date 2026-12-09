package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.MainItemSelector
import com.jeoninhighschool.vstyle.ai.MainItemSelector.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MainItemSelectorTest {

    private val w = 1000f
    private val h = 2000f

    /** 중심 (cx, cy)를 가진 박스. 크기는 선택에 쓰이지 않는다. */
    private fun at(score: Float, cx: Float, cy: Float, size: Float = 100f) =
        Candidate(score, cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2)

    @Test
    fun noCandidates_returnsNull() {
        assertNull(MainItemSelector.pickIndex(emptyList(), w, h))
    }

    @Test
    fun singleCandidate_isChosen() {
        assertEquals(0, MainItemSelector.pickIndex(listOf(at(0.6f, 100f, 100f)), w, h))
    }

    @Test
    fun centrality_isOneAtCenterAndZeroAtCorner() {
        assertEquals(1f, MainItemSelector.centrality(at(1f, 500f, 1000f), w, h), 1e-4f)
        assertEquals(0f, MainItemSelector.centrality(Candidate(1f, 0f, 0f, 0f, 0f), w, h), 1e-4f)
    }

    @Test
    fun similarScores_centeredOneWins() {
        val corner = at(0.80f, 150f, 200f)
        val center = at(0.78f, 500f, 1000f)
        assertEquals(1, MainItemSelector.pickIndex(listOf(corner, center), w, h))
    }

    @Test
    fun clearlyHigherScore_beatsSlightlyOffCenter() {
        // 중앙에서 조금 벗어난 높은 점수가, 정확히 가운데지만 점수가 낮은 것보다 이긴다
        val strong = at(0.95f, 560f, 1080f)
        val weak = at(0.55f, 500f, 1000f)
        assertEquals(0, MainItemSelector.pickIndex(listOf(strong, weak), w, h))
    }

    @Test
    fun boxSize_doesNotMatter() {
        // 크기는 선택에 쓰지 않는다: 같은 점수와 같은 중심이면 큰 박스와 작은 박스의 선택 점수가 같다
        val big = at(0.7f, 500f, 1000f, size = 900f)
        val small = at(0.7f, 500f, 1000f, size = 50f)
        assertEquals(MainItemSelector.weight(big, w, h), MainItemSelector.weight(small, w, h), 1e-6f)
    }

    @Test
    fun tie_goesToHigherDetectionScore() {
        // 선택 점수가 같으면(중앙 가중 0) 검출 점수가 높은 쪽
        val a = Candidate(0.6f, 0f, 0f, 0f, 0f)
        val b = Candidate(0.9f, 0f, 0f, 0f, 0f)
        assertEquals(1, MainItemSelector.pickIndex(listOf(a, b), w, h))
    }

    @Test
    fun matchesEvaluationFormula() {
        // tools/eval/main_item_select.py 의 '점수 x 중앙'과 같은 값: 1 - 거리/0.7071, 점수를 곱한다
        val c = at(0.8f, 750f, 1500f)   // 정규화 좌표 (0.75, 0.75) -> 중심에서 거리 hypot(0.25, 0.25)
        val expected = 0.8f * (1f - Math.hypot(0.25, 0.25).toFloat() / 0.7071f)
        assertEquals(expected, MainItemSelector.weight(c, w, h), 1e-4f)
        assertTrue(expected > 0f)
    }

    @Test
    fun invalidFrameSize_fallsBackToScoreOnly() {
        val a = at(0.5f, 10f, 10f)
        val b = at(0.9f, 900f, 900f)
        assertEquals(1, MainItemSelector.pickIndex(listOf(a, b), 0f, 0f))
    }
}
