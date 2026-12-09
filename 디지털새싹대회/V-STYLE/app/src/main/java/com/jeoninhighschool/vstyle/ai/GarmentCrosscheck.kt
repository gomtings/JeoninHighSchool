package com.jeoninhighschool.vstyle.ai

/**
 * YOLO(DeepFashion2)는 재킷/코트를 긴팔 상의로 자주 착각한다 (Open Images 평가 세트에서 아우터 재현율 43%).
 * 검출한 옷을 잘라 CLIP이 "아우터(재킷/코트) 쪽일 확률"을 구하면, 그 확률로 상의/아우터 판정을 바로잡는다.
 * 같은 평가에서 아우터 재현율이 43%에서 76%로 올랐고 상의는 86%로 그대로였다 (tools/eval/crosscheck_clothing.py).
 *
 * 기준에 여유를 둔다: 상의를 아우터로 바꾸려면 [TO_OUTER] 이상, 아우터를 상의로 바꾸려면 [TO_TOP] 이하여야 한다.
 */
object GarmentCrosscheck {
    const val TO_OUTER = 0.6f
    const val TO_TOP = 0.4f

    class Target(val category: String, val label: String, val season: String)

    // YOLO가 낸 이름 -> 바꿀 때의 이름. 소매 길이는 그대로 두고 상의/아우터만 바꾼다. 조끼, 민소매 같은 것은 대상이 아니다.
    private val TARGETS = mapOf(
        "반팔 상의 / 티셔츠" to Target("아우터", "반팔 아우터", "봄/가을"),
        "긴팔 상의 / 셔츠" to Target("아우터", "긴팔 아우터 / 재킷", "겨울/봄가을"),
        "반팔 아우터" to Target("상의", "반팔 상의 / 티셔츠", "여름"),
        "긴팔 아우터 / 재킷" to Target("상의", "긴팔 상의 / 셔츠", "봄/가을")
    )

    /** 이 이름의 옷이 재판정 대상인지. */
    fun applies(label: String): Boolean = label in TARGETS

    /** 아우터일 확률 [outerProbability]로 볼 때 바꿔야 하면 바꿀 이름, 아니면 null. */
    fun retarget(label: String, outerProbability: Float): Target? {
        val target = TARGETS[label] ?: return null
        val isTop = target.category == "아우터"  // 대상이 아우터면 지금은 상의다
        return when {
            isTop && outerProbability >= TO_OUTER -> target
            !isTop && outerProbability <= TO_TOP -> target
            else -> null
        }
    }
}
