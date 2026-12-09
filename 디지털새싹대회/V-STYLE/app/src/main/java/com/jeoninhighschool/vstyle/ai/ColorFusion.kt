package com.jeoninhighschool.vstyle.ai

/** CLIP이 옷 이미지를 보고 고른 색. [label]은 화면에 쓰는 이름, [coarse]는 코디 규칙표가 쓰는 큰 분류다. */
class ClipColor(val label: String, val coarse: String, val probability: Float)

/**
 * 픽셀로 구한 색과 CLIP의 색 판단을 합친다. 기본은 픽셀 판단이고, 다음 경우에만 CLIP이 고친다.
 *
 * - CLIP이 충분히 확신할 때 ([MIN_CLIP_PROBABILITY] 이상)
 * - 픽셀 판단이 불확실할 때 (색이 한 덩어리로 모이지 않았거나 음영이 커서 [PIXEL_SURE] 미만).
 *   픽셀이 확실한데도 CLIP이 다르게 말하면, 아주 높은 확신([OVERRIDE_SURE] 이상)일 때만 따른다.
 */
object ColorFusion {
    const val MIN_CLIP_PROBABILITY = 0.6f
    const val PIXEL_SURE = 0.75f
    const val OVERRIDE_SURE = 0.9f

    /** CLIP 라벨 → 큰 분류. 규칙표에 없는 이름(퍼플, 핑크)만 바꾼다. */
    private val coarseOf = mapOf("퍼플" to "퍼플/핑크", "핑크" to "퍼플/핑크")

    fun coarseFor(label: String): String = coarseOf[label] ?: label

    /** 픽셀 판단을 CLIP으로 바꿔야 하면 CLIP의 색을, 그대로 두면 null을 돌려준다. */
    fun correction(pixelTag: String, pixelConfidence: Float, clip: ClipColor?): ClipColor? {
        if (clip == null) return null
        if (clip.coarse == pixelTag) return null
        if (clip.probability < MIN_CLIP_PROBABILITY) return null
        val required = if (pixelConfidence >= PIXEL_SURE) OVERRIDE_SURE else MIN_CLIP_PROBABILITY
        return if (clip.probability >= required) clip else null
    }
}
