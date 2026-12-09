package com.jeoninhighschool.vstyle.ai

import kotlin.math.hypot
import kotlin.math.max

/**
 * 화면에 옷과 소품이 함께 보일 때, 등록할 "주된 항목" 하나를 고른다.
 * 선택 점수 = 검출 점수 x 화면 중앙에 가까운 정도 (가운데면 1, 모서리면 0).
 *
 * Open Images 평가 세트(tools/eval/main_item_select.py, 옷/소품 사진 1,176장)에서 고른 항목이 정답 라벨의 실제 항목과 맞은 비율:
 * 점수 최고 81.7%, 점수 x 중앙 82.1%, 크기 x 중앙 79.0%, 가장 큰 박스 78.7%. 크기를 넣으면 오히려 떨어져서(큰 배경 옷 등) 쓰지 않는다.
 * 이 세트의 사진은 물건을 가운데에 놓고 찍은 것이 아니라서, 앱의 등록 화면에서는 중앙 가중이 더 도움이 될 수 있다.
 */
object MainItemSelector {

    /** 화면 좌표(검출 박스와 같은 좌표계)의 후보 하나. [score]는 검출기 점수다. */
    class Candidate(val score: Float, val left: Float, val top: Float, val right: Float, val bottom: Float)

    // 화면 중심에서 모서리까지의 거리 (너비와 높이를 1로 본 좌표). 이 거리에서 중앙 가중이 0이 된다.
    private const val MAX_CENTER_DISTANCE = 0.7071f

    /** 박스 중심이 화면 가운데에 가까울수록 1에 가깝다. 박스가 없으면(null) 1로 본다. */
    fun centrality(c: Candidate, width: Float, height: Float): Float {
        if (width <= 0f || height <= 0f) return 1f
        val dx = (c.left + c.right) / 2f / width - 0.5f
        val dy = (c.top + c.bottom) / 2f / height - 0.5f
        return max(0f, 1f - hypot(dx, dy) / MAX_CENTER_DISTANCE)
    }

    fun weight(c: Candidate, width: Float, height: Float): Float = c.score * centrality(c, width, height)

    /** 가장 높은 선택 점수의 후보 번호. 점수가 같으면 검출 점수가 높은 쪽. 후보가 없으면 null. */
    fun pickIndex(candidates: List<Candidate>, width: Float, height: Float): Int? {
        if (candidates.isEmpty()) return null
        var best = 0
        for (i in 1 until candidates.size) {
            val w = weight(candidates[i], width, height)
            val bestW = weight(candidates[best], width, height)
            if (w > bestW || (w == bestW && candidates[i].score > candidates[best].score)) best = i
        }
        return best
    }
}
