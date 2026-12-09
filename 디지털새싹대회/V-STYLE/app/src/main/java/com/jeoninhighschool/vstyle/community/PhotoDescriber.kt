package com.jeoninhighschool.vstyle.community

/**
 * 올리는 사진의 설명(화면 읽기용 대체 텍스트)을 만든다. "코디 사진: 베이지 트렌치코트, 검정 슬랙스".
 *
 * LLM을 쓰지 않는다. 앱에 이미 있는 옷 인식 모델이 찾은 옷의 종류와 색을 문장 틀에 채울 뿐이라, 빠르고 항상 같은 결과가 나오며
 * 오프라인에서도 동작한다. 옷을 찾지 못하면 null이고, 그때는 설명 없이 올린다(앱은 "○○ 님이 올린 코디 사진"으로 읽어 준다).
 * 조사(이/가, 을/를)를 쓰지 않는 문장 틀이라 받침에 따른 어색함이 없다.
 */
object PhotoDescriber {
    /** 분석이 찾은 옷 하나. 화면 읽기에 필요한 값만 담는다. */
    class Part(val category: String, val label: String, val colorDetail: String, val colorTag: String)

    private const val MAX_ITEMS = 4
    private const val MAX_LENGTH = 280
    private val CATEGORY_ORDER = listOf("아우터", "상의", "원피스", "하의", "신발", "가방", "모자")

    fun describe(parts: List<Part>): String? {
        val phrases = parts
            .sortedBy { part -> CATEGORY_ORDER.indexOf(part.category).let { if (it < 0) CATEGORY_ORDER.size else it } }
            .map { phrase(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(MAX_ITEMS)
        if (phrases.isEmpty()) return null
        return "코디 사진: ${phrases.joinToString(", ")}".take(MAX_LENGTH)
    }

    /**
     * "긴팔 상의 / 셔츠"처럼 여러 이름이 슬래시로 묶인 라벨은 화면 읽기가 "슬래시"라고 읽으므로 첫 이름만 쓴다.
     * 색 이름의 슬래시("퍼플/핑크")는 "또는"으로 바꾸고, 색을 모르는 "기본"이나 이미 라벨에 들어 있는 색은 붙이지 않는다.
     */
    private fun phrase(part: Part): String {
        val name = part.label.substringBefore(" / ").trim()
        if (name.isEmpty()) return ""
        val color = part.colorDetail.ifBlank { part.colorTag }.trim().replace("/", " 또는 ")
        return if (color.isEmpty() || color == "기본" || name.startsWith(color)) name else "$color $name"
    }
}
