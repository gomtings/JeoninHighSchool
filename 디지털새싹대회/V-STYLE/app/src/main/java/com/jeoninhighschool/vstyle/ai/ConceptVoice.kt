package com.jeoninhighschool.vstyle.ai

/** 코디 1단계(상황 선택) 화면에서 말로 하는 조작. */
sealed interface ConceptVoice {
    /** 화면의 상황 카드 하나를 고른다. [name]은 화면의 상황 이름("등교/출근" 등). */
    data class Select(val name: String) : ConceptVoice

    /** "선택 완료": 고른 상황으로 코디를 추천받는다. */
    data object Proceed : ConceptVoice
}

/**
 * 상황 선택 화면에서 들은 말을 [ConceptVoice]로 해석한다. 이 화면에서만 쓴다
 * ("운동화 골라줘"의 "운동"이 옷장 검색과 헷갈리지 않도록 화면이 맞을 때만 부른다).
 * 상황이 둘 이상 섞여 있거나 알 수 없으면 null이다.
 */
object ConceptVoiceParser {
    private val SITUATION_WORDS: List<Pair<String, List<String>>> = listOf(
        "등교/출근" to listOf("등교", "출근", "학교", "회사", "직장", "수업", "사무실"),
        "데이트" to listOf("데이트", "소개팅", "애인", "기념일"),
        "운동" to listOf("운동", "야외", "헬스", "러닝", "조깅", "등산", "산책"),
        "일상" to listOf("일상", "편안", "편하게", "평소", "집에서", "동네")
    )
    private val PROCEED_WORDS = listOf("선택완료", "완료", "이대로", "다음단계", "그걸로", "그대로")

    fun parse(spoken: String): ConceptVoice? {
        val compact = spoken.replace(" ", "").lowercase()
        if (compact.isEmpty()) return null
        val matched = SITUATION_WORDS.filter { (_, words) -> words.any { compact.contains(it) } }.map { it.first }
        if (matched.size == 1) return ConceptVoice.Select(matched.first())
        if (matched.isEmpty() && PROCEED_WORDS.any { compact.contains(it) }) return ConceptVoice.Proceed
        return null
    }
}
