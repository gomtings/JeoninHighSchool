package com.jeoninhighschool.vstyle.ai

/**
 * 옷 안쪽 케어 라벨의 글자(OCR 결과)에서 혼용률을 읽는다. 예: "COTTON 80% POLYESTER 20%", "면 60 폴리에스터 40"
 *
 * 혼용률은 합이 100%여야 하므로, 합이 100이 되는 묶음만 인정한다. 글자를 한두 글자 잘못 읽었을 때
 * 틀린 값을 저장하지 않게 하는 검증이기도 하다. 겉감/안감처럼 묶음이 여러 개면 처음(겉감) 묶음을 쓴다.
 */
object CompositionParser {

    data class Part(val fiber: String, val percent: Int)

    data class Result(val parts: List<Part>) {
        /** 예: "울 80% + 캐시미어 20%" */
        fun text(): String = parts.joinToString(" + ") { "${it.fiber} ${it.percent}%" }

        /** 가장 비중이 큰 섬유에 해당하는 앱의 소재 태그(기온 계산에 쓴다). 맞는 태그가 없으면 null. */
        fun materialTag(): String? = TAG_OF_FIBER[parts.maxBy { it.percent }.fiber]
    }

    // 표시 이름 -> 라벨에 적힌 여러 표기 (한글, 영문)
    private val FIBERS: Map<String, List<String>> = linkedMapOf(
        "면" to listOf("면", "코튼", "cotton"),
        "폴리에스터" to listOf("폴리에스터", "폴리에스테르", "폴리", "polyester"),
        "나일론" to listOf("나일론", "폴리아미드", "nylon", "polyamide"),
        "아크릴" to listOf("아크릴", "acrylic"),
        "울" to listOf("울", "양모", "메리노", "wool", "merino"),
        "캐시미어" to listOf("캐시미어", "cashmere"),
        "레이온" to listOf("레이온", "비스코스", "rayon", "viscose"),
        "스판덱스" to listOf("스판덱스", "스판", "폴리우레탄", "엘라스탄", "라이크라", "spandex", "elastane", "polyurethane", "lycra"),
        "린넨" to listOf("린넨", "리넨", "마", "linen"),
        "실크" to listOf("실크", "견", "silk"),
        "모달" to listOf("모달", "modal"),
        "텐셀" to listOf("텐셀", "리오셀", "tencel", "lyocell"),
        "가죽" to listOf("천연가죽", "가죽", "leather")
    )

    private val TAG_OF_FIBER = mapOf(
        "울" to "울/트위드",
        "캐시미어" to "울/트위드",
        "면" to "면",
        "린넨" to "린넨",
        "가죽" to "가죽"
    )

    private val ALIAS_TO_FIBER: Map<String, String> =
        FIBERS.flatMap { (fiber, aliases) -> aliases.map { it.lowercase() to fiber } }.toMap()

    private val REGEX: Regex = run {
        // 긴 표기부터 시도해야 "폴리"보다 "폴리에스터"가 먼저 잡힌다
        val alias = ALIAS_TO_FIBER.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        Regex(
            // 숫자% 섬유 (80% cotton)  |  섬유 숫자% (cotton 80%, cotton 80)
            "(?:(\\d{1,3})\\s*%\\s*($alias))|(?:($alias)\\s*[:：]?\\s*(\\d{1,3})\\s*%?)",
            RegexOption.IGNORE_CASE
        )
    }

    fun parse(raw: String): Result? {
        val text = raw.replace('％', '%')
        val entries = REGEX.findAll(text).mapNotNull { match ->
            val g = match.groupValues
            val (aliasText, number) = if (g[1].isNotEmpty()) g[2] to g[1] else g[3] to g[4]
            val fiber = ALIAS_TO_FIBER[aliasText.lowercase()] ?: return@mapNotNull null
            val percent = number.toIntOrNull()?.takeIf { it in 1..100 } ?: return@mapNotNull null
            Part(fiber, percent)
        }.toList()

        // 합이 100이 되는 첫 묶음을 찾는다. 100을 넘으면 그 항목부터 새 묶음으로 본다
        var group = mutableListOf<Part>()
        var sum = 0
        for (part in entries) {
            if (sum + part.percent > 100) {
                group = mutableListOf()
                sum = 0
            }
            group += part
            sum += part.percent
            if (sum == 100) return Result(merge(group))
        }
        return null
    }

    // 같은 섬유가 두 번 적혀 있으면 합친다
    private fun merge(parts: List<Part>): List<Part> {
        val order = LinkedHashMap<String, Int>()
        parts.forEach { order[it.fiber] = (order[it.fiber] ?: 0) + it.percent }
        return order.map { (fiber, percent) -> Part(fiber, percent) }
    }
}
