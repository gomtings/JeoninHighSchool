package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.AccessoryStability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessoryStabilityTest {

    @Test
    fun nothingIsReturned_untilEnoughChecksHaveHappened() {
        val s = AccessoryStability<String>(3)
        assertTrue(s.update(mapOf("모자" to "a")).isEmpty())
        assertTrue(s.update(mapOf("모자" to "b")).isEmpty())
    }

    @Test
    fun aKindSeenInARowIsReturned_withTheLatestResult() {
        val s = AccessoryStability<String>(3)
        s.update(mapOf("모자" to "1"))
        s.update(mapOf("모자" to "2"))
        assertEquals(listOf("3"), s.update(mapOf("모자" to "3")))
    }

    @Test
    fun aKindThatWasMissingOnce_isNotReturnedUntilItIsSeenInARowAgain() {
        val s = AccessoryStability<String>(3)
        s.update(mapOf("모자" to "1", "신발" to "x"))
        s.update(mapOf("모자" to "2"))
        // 신발은 가운데 확인에서 빠졌으므로 아직 인정하지 않는다
        assertEquals(listOf("3"), s.update(mapOf("모자" to "3", "신발" to "y")))
        s.update(mapOf("모자" to "4", "신발" to "z"))
        assertEquals(listOf("5", "w").sorted(), s.update(mapOf("모자" to "5", "신발" to "w")).sorted())
    }

    @Test
    fun onlyKindsSeenInEveryRecentCheckAreReturned() {
        val s = AccessoryStability<String>(2)
        s.update(mapOf("모자" to "a", "안경" to "b"))
        val result = s.update(mapOf("모자" to "c", "시계" to "d"))
        assertEquals(listOf("c"), result)
    }

    @Test
    fun clearForgetsTheHistory() {
        val s = AccessoryStability<String>(2)
        s.update(mapOf("모자" to "a"))
        s.clear()
        assertTrue(s.update(mapOf("모자" to "b")).isEmpty())
        assertEquals(listOf("c"), s.update(mapOf("모자" to "c")))
    }

    @Test
    fun noKindsAtAll_returnsEmptyList() {
        val s = AccessoryStability<String>(2)
        s.update(emptyMap())
        assertTrue(s.update(emptyMap()).isEmpty())
    }
}
