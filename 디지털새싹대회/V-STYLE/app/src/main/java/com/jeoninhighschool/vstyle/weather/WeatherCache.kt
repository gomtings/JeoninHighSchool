package com.jeoninhighschool.vstyle.weather

import kotlin.math.roundToInt

/**
 * 마지막으로 성공한 날씨. [key]는 대략 같은 지역인지 비교하는 값이다.
 * [fetchedAtMs]는 앱이 서버에서 받은 시각이고, [ageSecAtFetch]는 그때 서버가 알려 준 "값이 만들어진 지 몇 초 지났는지"이다.
 * [serverStale]이 true이면 서버가 새로 받지 못해 낡은 값을 준 것이다.
 */
internal data class WeatherCacheEntry(
    val key: String,
    val text: String,
    val attribution: String,
    val fetchedAtMs: Long,
    val ageSecAtFetch: Int,
    val serverStale: Boolean
)

/**
 * 서버 호출 횟수를 관리하는 규칙(서버에도 하루 한도가 있고, 앱이 켜질 때마다 부르면 낭비다).
 * - 같은 지역이면 [FRESH_MS] 안에는 서버를 부르지 않는다. 직접 새로고침은 [MANUAL_MS].
 * - 서버에서 받지 못하면 [FAILURE_BACKOFF_MS] 동안은 다시 부르지 않는다.
 * - 받지 못했을 때는 값이 만들어진 지 [STALE_MS] 이내의 마지막 값을 "N분 전 정보"라고 밝혀서 쓴다.
 */
internal object WeatherCachePolicy {
    const val FRESH_MS = 30 * 60_000L
    const val MANUAL_MS = 5 * 60_000L
    const val FAILURE_BACKOFF_MS = 2 * 60_000L
    const val STALE_MS = 3 * 60 * 60_000L

    /** 위도·경도를 약 5km 단위로 뭉쳐서, 조금 움직인 정도는 같은 지역으로 본다. */
    fun cacheKey(lat: Double, lon: Double): String = "${(lat * 20).roundToInt()}:${(lon * 20).roundToInt()}"

    /** 같은 지역의 값이 [maxAgeMs] 안에 받은 것이면 그 값. 서버가 낡은 값이라고 한 것은 새 값으로 치지 않는다. */
    fun fresh(entry: WeatherCacheEntry?, key: String, nowMs: Long, maxAgeMs: Long): WeatherCacheEntry? =
        entry?.takeIf { it.key == key && !it.serverStale && nowMs - it.fetchedAtMs in 0 until maxAgeMs }

    /** 새로 받지 못했을 때 쓰는 오래된 값. 값이 만들어진 지 [STALE_MS] 이내일 때만. */
    fun stale(entry: WeatherCacheEntry?, key: String, nowMs: Long): WeatherCacheEntry? {
        if (entry == null || entry.key != key) return null
        val sinceFetch = nowMs - entry.fetchedAtMs
        if (sinceFetch < 0) return null
        return entry.takeIf { entry.ageSecAtFetch * 1000L + sinceFetch < STALE_MS }
    }

    /** 값이 만들어진 지 지금까지 몇 분 지났는지. */
    fun dataAgeMinutes(entry: WeatherCacheEntry, nowMs: Long): Int =
        ((entry.ageSecAtFetch * 1000L + maxOf(0L, nowMs - entry.fetchedAtMs)) / 60_000L).toInt()

    fun agoLabel(minutes: Int): String = if (minutes < 120) "${minutes}분 전" else "${minutes / 60}시간 전"

    fun inBackoff(lastFailureAtMs: Long, nowMs: Long): Boolean =
        lastFailureAtMs > 0 && nowMs - lastFailureAtMs in 0 until FAILURE_BACKOFF_MS

    /** 저장 형식: 여섯 줄(지역 키, 받은 시각 ms, 받을 때의 경과 초, 서버가 낡은 값이라고 했는지 0/1, 출처 문구, 날씨 문장). 읽을 수 없으면 null. */
    fun serialize(entry: WeatherCacheEntry): String = listOf(
        entry.key,
        entry.fetchedAtMs.toString(),
        entry.ageSecAtFetch.toString(),
        if (entry.serverStale) "1" else "0",
        entry.attribution.replace('\n', ' '),
        entry.text.replace('\n', ' ')
    ).joinToString("\n")

    fun deserialize(text: String): WeatherCacheEntry? {
        val lines = text.lines()
        if (lines.size < 6) return null
        val fetchedAt = lines[1].toLongOrNull() ?: return null
        val ageSec = lines[2].toIntOrNull() ?: return null
        val body = lines.drop(5).joinToString("\n").trim()
        if (lines[0].isBlank() || body.isEmpty()) return null
        return WeatherCacheEntry(lines[0], body, lines[4], fetchedAt, ageSec, lines[3] == "1")
    }
}
