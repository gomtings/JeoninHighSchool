package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.KeyValueStore
import com.jeoninhighschool.vstyle.community.CommunityPenaltyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityPenaltyStoreTest {

    private class FakeKeyValueStore : KeyValueStore {
        private val map = HashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putStrings(values: Map<String, String?>) {
            values.forEach { (key, value) ->
                if (value == null) map.remove(key) else map[key] = value
            }
        }
    }

    @Test
    fun `비속어 벌점이 누적되고 3점에 도달하면 24시간 이용 제한이 걸린다`() {
        val store = CommunityPenaltyStore(FakeKeyValueStore())
        val baseNow = 1_700_000_000_000L

        // 1차: 일반 비속어 1.0점
        val first = store.recordStrike(1.0f, nowMs = baseNow)
        assertFalse(first.triggeredRestriction)
        assertEquals(1.0f, first.status.strikeScore, 0.001f)
        assertTrue(first.status.hasActiveStrikes(baseNow))
        assertFalse(first.status.isRestricted(baseNow))
        assertEquals("1", first.status.formattedScore)
        assertEquals("2", first.status.formattedRemainingScore)

        // 2차: 심한 욕설 1.5점 -> 누적 2.5점
        val second = store.recordStrike(1.5f, nowMs = baseNow + 1000L)
        assertFalse(second.triggeredRestriction)
        assertEquals(2.5f, second.status.strikeScore, 0.001f)
        assertEquals("2.5", second.status.formattedScore)
        assertEquals("0.5", second.status.formattedRemainingScore)

        // 3차: 일반 비속어 1.0점 -> 3.5점 >= 3.0점이므로 24시간 제한 발동 & 점수 0으로 초기화
        val third = store.recordStrike(1.0f, nowMs = baseNow + 2000L)
        assertTrue(third.triggeredRestriction)
        assertEquals(0.0f, third.status.strikeScore, 0.001f)
        assertTrue(third.status.isRestricted(baseNow + 2000L))
        assertEquals(
            baseNow + 2000L + CommunityPenaltyStore.RESTRICTION_DURATION_MS,
            third.status.restrictedUntilMs
        )

        // 24시간 경과 후에는 제한이 자동 해제됨
        val afterExpiry = store.status(nowMs = baseNow + 2000L + CommunityPenaltyStore.RESTRICTION_DURATION_MS + 1L)
        assertFalse(afterExpiry.isRestricted(baseNow + 2000L + CommunityPenaltyStore.RESTRICTION_DURATION_MS + 1L))
        assertEquals(0L, afterExpiry.restrictedUntilMs)
    }

    @Test
    fun `앱 재설치 후에도 서버 DB에 저장된 벌점과 제한 상태를 동기화하여 복원한다`() {
        val store = CommunityPenaltyStore(FakeKeyValueStore())
        val now = 1_700_000_000_000L

        val restoredScore = store.syncFromServer(serverScore = 1.5f, serverRestrictedUntilMs = 0L, nowMs = now)
        assertEquals(1.5f, restoredScore.strikeScore, 0.001f)
        assertFalse(restoredScore.isRestricted(now))

        val until = now + 3_600_000L
        val restoredRestriction = store.syncFromServer(serverScore = 0f, serverRestrictedUntilMs = until, nowMs = now)
        assertTrue(restoredRestriction.isRestricted(now))
        assertEquals(0f, restoredRestriction.strikeScore, 0.001f)
        assertEquals(until, restoredRestriction.restrictedUntilMs)
    }
}
