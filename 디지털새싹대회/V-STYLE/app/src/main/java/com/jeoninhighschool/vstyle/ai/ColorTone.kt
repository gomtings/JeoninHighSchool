package com.jeoninhighschool.vstyle.ai

import kotlin.math.abs

/**
 * 색 이름에 밝기·온도를 글로 덧붙인다. 색각 이상이 있어도 색 이름만으로 어떤 느낌의 색인지 알 수 있게 한다.
 * 큰 분류 이름은 [ColorNamer.Named.tag] 와 같다.
 */
object ColorTone {
    private class Tone(val text: String, val brightness: Int)  // 밝기: 0(가장 어두움) .. 5(가장 밝음)

    private val tones = mapOf(
        "블랙" to Tone("아주 어두운 색", 0),
        "화이트" to Tone("아주 밝은 색", 5),
        "그레이" to Tone("중간 밝기의 무채색", 2),
        "브라운" to Tone("어둡고 따뜻한 색", 1),
        "베이지" to Tone("밝고 따뜻한 색", 4),
        "레드" to Tone("선명하고 따뜻한 색", 2),
        "옐로우" to Tone("밝고 따뜻한 색", 4),
        "오렌지" to Tone("선명하고 따뜻한 색", 3),
        "그린" to Tone("중간 밝기의 자연스러운 색", 2),
        "네이비" to Tone("어둡고 차가운 색", 1),
        "블루" to Tone("밝고 차가운 색", 3),
        "퍼플/핑크" to Tone("부드럽고 화사한 색", 3)
    )

    /** "네이비" → "네이비 (어둡고 차가운 색)". 세부 이름이 있으면 "카키 (…)"처럼 세부 이름을 앞에 쓴다. */
    fun describe(colorTag: String, detail: String = ""): String {
        val tone = tones[colorTag.trim()] ?: return detail.ifBlank { colorTag }
        return "${detail.ifBlank { colorTag }} (${tone.text})"
    }

    /** 0..100 명도 퍼센트를 "어두운/중간/밝은" 말로 바꾼다. 스포이트에서 쓴다. */
    fun brightnessWord(percent: Int): String = when {
        percent < 25 -> "아주 어두운"
        percent < 45 -> "어두운"
        percent < 65 -> "중간 밝기의"
        percent < 85 -> "밝은"
        else -> "아주 밝은"
    }

    /** 두 색의 밝기 차이가 크면 색을 잘 못 보는 사람도 구분하기 쉽다는 설명. 해당 없으면 null. */
    fun pairNote(a: String, b: String): String? {
        val ta = tones[a] ?: return null
        val tb = tones[b] ?: return null
        if (a == b) return null
        return if (abs(ta.brightness - tb.brightness) >= 3)
            "$a(${ta.text})와 $b(${tb.text})는 밝기 차이가 커서 한눈에 구분돼요."
        else null
    }

    /** 밝기가 비슷한 서로 다른 유채색 조합은 색을 구분하기 어려운 사람에게 헷갈릴 수 있다. */
    fun confusableNote(a: String, b: String, neutral: Set<String>): String? {
        val ta = tones[a] ?: return null
        val tb = tones[b] ?: return null
        if (a == b || a in neutral || b in neutral) return null
        return if (ta.brightness == tb.brightness)
            "${a}와 ${b}는 밝기가 비슷해서, 색을 구분하기 어려운 분께는 헷갈릴 수 있어요."
        else null
    }
}
