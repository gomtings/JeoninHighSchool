package com.jeoninhighschool.vstyle.ai

/** 음성 코디 추천 발화에서 추출한 날씨·상황 슬롯. 감지되지 않은 항목은 null. */
data class StylistSpeechSlots(
    val weather: String? = null,
    val situation: String? = null
)

/**
 * "비 오고 쌀쌀한데 소개팅 갈 때 코디 추천해줘" 같은 발화에서
 * [OutfitPlanner]와 [OnDeviceLlmEngine]이 바로 쓸 수 있는 날씨/상황 문자열을 추출한다.
 */
object StylistUtteranceParser {

    private val NEGATIVE_TEMP_REGEX = Regex("""영하\s*(\d+)\s*(?:도|°\s*c?)""", RegexOption.IGNORE_CASE)
    private val TEMP_REGEX = Regex("""(-?\d+)\s*(?:도|°\s*c?)""", RegexOption.IGNORE_CASE)

    private val PRECIPITATION_RULES = listOf(
        "비" to listOf("비가", "비오", "비올", "빗길", "장마", "소나기", "우천", "비내리"),
        "눈" to listOf("눈이", "눈오", "눈올", "눈길", "폭설", "함박눈")
    )

    private val TEMPERATURE_MOOD_RULES = listOf(
        "매우 춥고 한파 날씨" to listOf("한파", "혹한", "엄청춥", "너무춥", "매우춥", "꽁꽁", "영하"),
        "쌀쌀하고 추운 날씨" to listOf("쌀쌀", "추운", "추워", "춥다", "춥네", "추울", "찬바람", "겨울날씨"),
        "선선한 날씨" to listOf("선선", "서늘", "환절기", "일교차"),
        "포근하고 따뜻한 날씨" to listOf("포근", "따뜻", "따듯", "온화"),
        "무덥고 더운 날씨" to listOf("무덥", "폭염", "더운", "더워", "덥다", "덥네", "더울", "찜통", "시원하게")
    )

    private val SITUATION_RULES: List<Pair<String, List<String>>> = listOf(
        "결혼식 · 하객 룩 (포멀)" to listOf("결혼식", "하객", "식장", "상견례", "돌잔치"),
        "면접 · 비즈니스 미팅 (포멀)" to listOf("면접", "비즈니스", "미팅", "발표", "컨퍼런스", "프레젠테이션", "격식"),
        "출근 · 오피스 룩 (포멀)" to listOf("출근", "회사", "직장", "오피스", "사무실"),
        "데이트 · 소개팅 룩 (미니멀 · 캐주얼)" to listOf("소개팅", "데이트", "기념일", "여친", "남친", "여자친구", "남자친구", "애인"),
        "운동 · 야외 활동 (스포티)" to listOf("운동", "헬스", "러닝", "조깅", "등산", "트레킹", "캠핑", "테니스", "골프", "체육"),
        "등교 · 캠퍼스 룩 (캐주얼)" to listOf("등교", "학교", "수업", "강의", "캠퍼스", "대학", "시험"),
        "여행 · 나들이 일상 룩 (캐주얼)" to listOf("여행", "나들이", "피크닉", "카페", "주말", "마실", "산책", "휴가", "바다", "놀러"),
        "트렌디 스트리트 룩 (스트리트)" to listOf("파티", "페스티벌", "콘서트", "클럽", "힙합", "스트릿", "스트리트")
    )

    fun extract(text: String): StylistSpeechSlots {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return StylistSpeechSlots()
        return StylistSpeechSlots(
            weather = extractWeather(trimmed),
            situation = extractSituation(trimmed)
        )
    }

    internal fun extractWeather(text: String): String? {
        val compact = text.replace(" ", "").lowercase()
        val temp = extractTemperature(text)
        val precip = PRECIPITATION_RULES.firstOrNull { (_, keys) ->
            keys.any { compact.contains(it) } || hasBareWeatherNoun(text, itMatch = keys)
        }?.first
        val mood = TEMPERATURE_MOOD_RULES.firstOrNull { (_, keys) ->
            keys.any { compact.contains(it) }
        }?.first

        if (temp == null && precip == null && mood == null) return null

        val parts = buildList {
            if (temp != null) add("기온 ${temp}°C")
            if (precip != null) add("${precip} 오는")
            if (mood != null) add(mood) else if (precip != null) add("날씨")
        }
        return parts.joinToString(", ").replace(", 날씨", " 날씨").replace("오는, ", "오고 ")
    }

    private fun extractTemperature(text: String): Int? {
        NEGATIVE_TEMP_REGEX.find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { return -it }
        return TEMP_REGEX.find(text)?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun hasBareWeatherNoun(text: String, itMatch: List<String>): Boolean {
        if (itMatch.first().startsWith("비")) {
            return Regex("""(?:^|\s)비\s*(?:도|가|는|만|올|오|내)""").containsMatchIn(text)
        }
        return Regex("""(?:^|\s)눈\s*(?:도|이|은|만|올|오|내)""").containsMatchIn(text)
    }

    internal fun extractSituation(text: String): String? {
        val compact = text.replace(" ", "").lowercase()
        SITUATION_RULES.firstOrNull { (_, keys) -> keys.any { compact.contains(it) } }?.let {
            return it.first
        }
        val styleTag = ClosetQueryParser.matchTags(text).firstOrNull { it in STYLE_TAGS } ?: return null
        return "$styleTag 스타일 룩"
    }

    private val STYLE_TAGS = setOf("캐주얼", "포멀", "스포티", "스트리트", "미니멀", "빈티지")
}
