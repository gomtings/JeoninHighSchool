package com.jeoninhighschool.vstyle.weather

import android.content.Context
import android.util.Log
import com.jeoninhighschool.vstyle.community.ApiResult
import com.jeoninhighschool.vstyle.community.RemoteWeather
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** 날씨 정보를 가져오지 못했을 때 화면과 코디 추천에 쓰는 문구 */
const val WEATHER_UNAVAILABLE = "날씨를 불러오지 못했습니다"

/**
 * 화면과 코디 추천에 쓰는 날씨. [text]는 "기온 11°C, 선선함 (구름 조금 / 흐림)" 같은 문장이고,
 * [attribution]은 제공처 출처 문구(비어 있을 수 있음), [staleMinutes]는 새로 받지 못해 낡은 값을 쓸 때 값이 만들어진 지 몇 분 지났는지이다.
 */
data class WeatherResult(val text: String, val attribution: String, val staleMinutes: Int?) {
    /** 날씨 문장 아래에 작게 보여 주는 안내. 예: "45분 전 정보 · 출처: 기상청". 보여 줄 것이 없으면 빈 문자열. */
    val note: String
        get() = listOfNotNull(
            staleMinutes?.let { "${WeatherCachePolicy.agoLabel(it)} 정보" },
            attribution.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
}

/**
 * 현재 날씨를 우리 서버(api.php?r=weather)에서 받는다. 서버가 기상청과 Open-Meteo에서 받아 오므로 앱에는 날씨 제공처의 키가 없다.
 *
 * 요청 제한을 아끼려고 호출 횟수도 관리한다([WeatherCachePolicy]): 같은 지역이면 30분 안에는 저장된 값을 쓰고,
 * 동시에 여러 곳에서 불러도 한 번만 요청하며, 받지 못하면 잠시 쉬고, 그때는 3시간 이내의 마지막 값을 "N분 전 정보"로 쓴다.
 * 서버 주소가 없거나, 받지 못했는데 쓸 값도 없으면 null이다.
 */
class WeatherManager(
    private val context: Context,
    /** 서버에 날씨를 묻는다. 서버 주소가 설정되지 않았으면 null을 돌려준다. */
    private val relay: suspend (lat: Double, lon: Double) -> ApiResult<RemoteWeather>?
) {
    private val mutex = Mutex()
    private var lastFailureAtMs = 0L
    private val cacheFile: File by lazy { File(context.noBackupFilesDir, "weather_cache.txt") }

    /** [manual]이 true이면(사용자가 직접 새로고침) 저장된 값을 5분만 믿고, 아니면 30분 믿는다. 위치를 모르면 서울 기준이다. */
    suspend fun fetchCurrentWeather(
        lat: Double = 37.5665,
        lon: Double = 126.9780,
        manual: Boolean = false
    ): WeatherResult? = withContext(Dispatchers.IO) {
        // 한 번에 하나만 요청한다. 먼저 온 요청이 끝나면 기다리던 요청은 방금 저장된 값을 그대로 쓴다
        mutex.withLock {
            val now = System.currentTimeMillis()
            val key = WeatherCachePolicy.cacheKey(lat, lon)
            val cached = loadCache()

            val maxAge = if (manual) WeatherCachePolicy.MANUAL_MS else WeatherCachePolicy.FRESH_MS
            WeatherCachePolicy.fresh(cached, key, now, maxAge)?.let {
                Log.i(TAG, "날씨: 저장된 값 사용")
                return@withLock it.toResult(now, stale = false)
            }
            if (WeatherCachePolicy.inBackoff(lastFailureAtMs, now)) {
                Log.i(TAG, "날씨: 방금 받지 못해 잠시 쉬는 중")
                return@withLock WeatherCachePolicy.stale(cached, key, now)?.toResult(now, stale = true)
            }

            val fetched = fetchFromServer(lat, lon, key, now)
            if (fetched != null) {
                lastFailureAtMs = 0L
                saveCache(fetched)
                fetched.toResult(now, stale = fetched.serverStale)
            } else {
                lastFailureAtMs = now
                WeatherCachePolicy.stale(cached, key, now)?.toResult(now, stale = true)
            }
        }
    }

    private suspend fun fetchFromServer(lat: Double, lon: Double, key: String, now: Long): WeatherCacheEntry? {
        return when (val r = relay(lat, lon)) {
            null -> {
                Log.w(TAG, "날씨: 서버 주소가 설정되지 않음")
                null
            }
            is ApiResult.Ok -> {
                val w = r.value
                Log.i(TAG, "날씨 받음: 서버(${sourceLabel(w.source)})${if (w.stale) ", 낡은 값" else ""}")
                WeatherCacheEntry(
                    key = key,
                    text = buildText(w),
                    attribution = w.attribution,
                    fetchedAtMs = now,
                    ageSecAtFetch = w.ageSec,
                    serverStale = w.stale
                )
            }
            is ApiResult.Rejected -> {
                Log.w(TAG, "날씨: 서버가 거절함 (${r.code})")
                null
            }
            is ApiResult.Failed -> {
                Log.w(TAG, "날씨: 서버에 연결하지 못함")
                null
            }
        }
    }

    private fun WeatherCacheEntry.toResult(nowMs: Long, stale: Boolean): WeatherResult = WeatherResult(
        text = text,
        attribution = attribution,
        staleMinutes = if (stale) WeatherCachePolicy.dataAgeMinutes(this, nowMs) else null
    )

    private fun loadCache(): WeatherCacheEntry? =
        runCatching { cacheFile.takeIf { it.isFile }?.readText(Charsets.UTF_8)?.let(WeatherCachePolicy::deserialize) }.getOrNull()

    private fun saveCache(entry: WeatherCacheEntry) {
        runCatching { cacheFile.writeText(WeatherCachePolicy.serialize(entry), Charsets.UTF_8) }
            .onFailure { Log.w(TAG, "날씨 저장 실패: ${it.javaClass.simpleName}") }
    }

    companion object {
        private const val TAG = "WeatherManager"

        private fun sourceLabel(source: String): String = when (source) {
            "kma" -> "기상청"
            "open_meteo" -> "Open-Meteo"
            else -> source
        }

        /** 서버가 준 기온과 날씨 상태로 화면에 쓰는 날씨 문장을 만든다. */
        internal fun buildText(w: RemoteWeather): String = describe(w.temp, conditionPhrase(w.condition))

        internal fun describe(temp: Int, phrase: String): String {
            val feeling = when {
                temp < 0 -> "매우 춥고 쌀쌀함"
                temp in 0..8 -> "쌀쌀함"
                temp in 9..17 -> "선선함"
                temp in 18..24 -> "포근함"
                else -> "무덥고 더움"
            }
            return "기온 ${temp}°C, $feeling ($phrase)"
        }

        /** 서버의 날씨 상태(clear, cloudy, rain, snow, fog, thunder)를 문구로. 모르는 값은 "구름 조금"이다. */
        internal fun conditionPhrase(condition: String): String = when (condition) {
            "clear" -> "맑고 화창함"
            "cloudy" -> "구름 조금 / 흐림"
            "rain" -> "비 옴, 습함"
            "snow" -> "눈 내림, 추움"
            "fog" -> "안개 낌"
            "thunder" -> "소나기 / 뇌우"
            else -> "구름 조금"
        }
    }
}
