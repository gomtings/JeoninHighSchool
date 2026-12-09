package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.weather.WeatherCacheEntry
import com.jeoninhighschool.vstyle.weather.WeatherCachePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherCachePolicyTest {

    private val minute = 60_000L
    private val seoul = WeatherCachePolicy.cacheKey(37.5665, 126.9780)
    private val busan = WeatherCachePolicy.cacheKey(35.1796, 129.0756)
    private val entry = WeatherCacheEntry(
        key = seoul,
        text = "기온 11°C, 선선함 (구름 조금 / 흐림)",
        attribution = "출처: 기상청",
        fetchedAtMs = 1_000_000L,
        ageSecAtFetch = 0,
        serverStale = false
    )

    @Test
    fun nearbyLocationsShareACacheKeyAndFarOnesDoNot() {
        assertEquals(seoul, WeatherCachePolicy.cacheKey(37.5700, 126.9800))
        assertFalse(seoul == busan)
    }

    @Test
    fun freshValueIsReusedOnlyWithinTheAllowedAgeAndSameArea() {
        val t0 = entry.fetchedAtMs
        assertEquals(entry, WeatherCachePolicy.fresh(entry, seoul, t0 + 29 * minute, WeatherCachePolicy.FRESH_MS))
        assertNull(WeatherCachePolicy.fresh(entry, seoul, t0 + 31 * minute, WeatherCachePolicy.FRESH_MS))
        // 직접 새로고침은 5분만 믿는다
        assertNotNull(WeatherCachePolicy.fresh(entry, seoul, t0 + 4 * minute, WeatherCachePolicy.MANUAL_MS))
        assertNull(WeatherCachePolicy.fresh(entry, seoul, t0 + 6 * minute, WeatherCachePolicy.MANUAL_MS))
        // 다른 지역, 저장된 값 없음, 시계가 거꾸로 간 경우
        assertNull(WeatherCachePolicy.fresh(entry, busan, t0 + minute, WeatherCachePolicy.FRESH_MS))
        assertNull(WeatherCachePolicy.fresh(null, seoul, t0, WeatherCachePolicy.FRESH_MS))
        assertNull(WeatherCachePolicy.fresh(entry, seoul, t0 - minute, WeatherCachePolicy.FRESH_MS))
    }

    @Test
    fun aValueTheServerCalledStaleIsNeverTreatedAsFresh() {
        val staleFromServer = entry.copy(serverStale = true, ageSecAtFetch = 3000)
        assertNull(WeatherCachePolicy.fresh(staleFromServer, seoul, entry.fetchedAtMs + minute, WeatherCachePolicy.FRESH_MS))
        // 그래도 받지 못했을 때의 대체 값으로는 쓸 수 있다
        assertNotNull(WeatherCachePolicy.stale(staleFromServer, seoul, entry.fetchedAtMs + minute))
    }

    @Test
    fun staleValueCountsTheAgeOfTheDataNotJustTheTimeSinceTheFetch() {
        val t0 = entry.fetchedAtMs
        assertNotNull(WeatherCachePolicy.stale(entry, seoul, t0 + 179 * minute))
        assertNull(WeatherCachePolicy.stale(entry, seoul, t0 + 181 * minute))
        // 서버가 이미 2시간 지난 값을 주었다면 앱이 받은 지 1시간 뒤에는 3시간이 지난 값이다
        val old = entry.copy(ageSecAtFetch = 2 * 3600)
        assertNotNull(WeatherCachePolicy.stale(old, seoul, t0 + 59 * minute))
        assertNull(WeatherCachePolicy.stale(old, seoul, t0 + 61 * minute))
        assertNull(WeatherCachePolicy.stale(entry, busan, t0 + minute))
        assertNull(WeatherCachePolicy.stale(null, seoul, t0))
    }

    @Test
    fun dataAgeAndLabelsAreReadableInKorean() {
        val old = entry.copy(ageSecAtFetch = 30 * 60)
        assertEquals(75, WeatherCachePolicy.dataAgeMinutes(old, old.fetchedAtMs + 45 * minute))
        assertEquals("45분 전", WeatherCachePolicy.agoLabel(45))
        assertEquals("2시간 전", WeatherCachePolicy.agoLabel(125))
    }

    @Test
    fun backoffAfterFailureLastsTwoMinutes() {
        assertFalse(WeatherCachePolicy.inBackoff(0L, 5_000L))
        assertTrue(WeatherCachePolicy.inBackoff(10_000L, 10_000L + minute))
        assertFalse(WeatherCachePolicy.inBackoff(10_000L, 10_000L + 3 * minute))
    }

    @Test
    fun cacheEntryRoundTripsThroughItsFileFormatAndRejectsGarbage() {
        val withStale = entry.copy(ageSecAtFetch = 412, serverStale = true)
        assertEquals(withStale, WeatherCachePolicy.deserialize(WeatherCachePolicy.serialize(withStale)))
        assertEquals(entry, WeatherCachePolicy.deserialize(WeatherCachePolicy.serialize(entry)))
        // 출처 문구가 비어 있어도 읽힌다
        val noAttribution = entry.copy(attribution = "")
        assertEquals(noAttribution, WeatherCachePolicy.deserialize(WeatherCachePolicy.serialize(noAttribution)))
        // 이전 형식(세 줄)이나 깨진 파일은 무시한다
        assertNull(WeatherCachePolicy.deserialize(""))
        assertNull(WeatherCachePolicy.deserialize("키\n123\n문장"))
        assertNull(WeatherCachePolicy.deserialize("키\n숫자아님\n0\n0\n출처\n문장"))
        assertNull(WeatherCachePolicy.deserialize("키\n123\n0\n0\n출처\n"))
    }
}
