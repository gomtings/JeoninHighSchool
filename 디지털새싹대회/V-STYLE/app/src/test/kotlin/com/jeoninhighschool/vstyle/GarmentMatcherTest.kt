package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.GarmentMatcher
import com.jeoninhighschool.vstyle.ai.GarmentMatcher.Candidate
import com.jeoninhighschool.vstyle.ai.GarmentMatcher.Status
import com.jeoninhighschool.vstyle.data.ClothingItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GarmentMatcherTest {

    private fun unitVec(x: Float, y: Float, z: Float): FloatArray {
        val norm = kotlin.math.sqrt(x * x + y * y + z * z)
        return floatArrayOf(x / norm, y / norm, z / norm)
    }

    private val targetSlacks = ClothingItem(
        id = 1,
        category = "하의",
        label = "슬랙스",
        colorTag = "네이비",
        material = "울"
    )

    @Test
    fun emptyCandidatesReturnsSearching() {
        val result = GarmentMatcher.match(targetSlacks, unitVec(1f, 0f, 0f), emptyList())
        assertEquals(Status.SEARCHING, result.status)
    }

    @Test
    fun matchingEmbeddingCategoryAndSoftColorReturnsMatch() {
        val targetEmb = unitVec(1f, 0f, 0f)
        // 네이비 target과 어두운 조명에서 블랙으로 보인 경우, 임베딩이 높으면 일치 판정
        val seen = Candidate(
            category = "하의",
            label = "슬랙스",
            colorTag = "블랙",
            embedding = unitVec(0.95f, 0.31f, 0f) // cos ≈ 0.95
        )
        val result = GarmentMatcher.match(targetSlacks, targetEmb, listOf(seen))
        assertEquals(Status.MATCH, result.status)
        assertTrue((result.similarity ?: 0f) >= GarmentMatcher.MATCH_COSINE_THRESHOLD)
    }

    @Test
    fun midSimilarityReturnsClose() {
        val targetEmb = unitVec(1f, 0f, 0f)
        val seen = Candidate(
            category = "하의",
            label = "청바지",
            colorTag = "네이비",
            embedding = unitVec(0.72f, 0.69f, 0f) // cos ≈ 0.72
        )
        val result = GarmentMatcher.match(targetSlacks, targetEmb, listOf(seen))
        assertEquals(Status.CLOSE, result.status)
    }

    @Test
    fun starkColorMismatchRejectsEvenHighSimilarity() {
        val targetEmb = unitVec(1f, 0f, 0f)
        val seen = Candidate(
            category = "하의",
            label = "슬랙스",
            colorTag = "화이트",
            embedding = unitVec(0.99f, 0.1f, 0f)
        )
        val result = GarmentMatcher.match(targetSlacks, targetEmb, listOf(seen))
        assertEquals(Status.DIFFERENT, result.status)
    }

    @Test
    fun attributeFallbackMatchesCategoryAndExactColorWhenNoEmbedding() {
        val seenMatch = Candidate(category = "하의", label = "팬츠", colorTag = "네이비")
        val seenOther = Candidate(category = "하의", label = "팬츠", colorTag = "블랙")

        assertEquals(Status.ATTRIBUTE_MATCH, GarmentMatcher.match(targetSlacks, null, listOf(seenMatch)).status)
        assertEquals(Status.DIFFERENT, GarmentMatcher.match(targetSlacks, null, listOf(seenOther)).status)
    }

    @Test
    fun matchWinsOverDifferentWhenMultipleGarmentsInFrame() {
        val targetEmb = unitVec(1f, 0f, 0f)
        val top = Candidate(category = "상의", label = "화이트 셔츠", colorTag = "화이트", embedding = unitVec(0.9f, 0.4f, 0f))
        val slacks = Candidate(category = "하의", label = "슬랙스", colorTag = "네이비", embedding = unitVec(0.95f, 0.3f, 0f))

        val result = GarmentMatcher.match(targetSlacks, targetEmb, listOf(top, slacks))
        assertEquals(Status.MATCH, result.status)
    }
}
