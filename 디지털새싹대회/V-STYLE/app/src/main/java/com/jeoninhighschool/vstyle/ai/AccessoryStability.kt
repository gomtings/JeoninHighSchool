package com.jeoninhighschool.vstyle.ai

/**
 * 소품이 여러 개 보일 때의 깜빡임을 줄인다. 확인할 때마다 종류별 결과를 [update]에 넣으면,
 * 같은 종류가 연속 [required]번 확인된 것만 돌려준다. 확인 한 번에 한 번씩 부른다.
 * 종류 이름은 CLIP이 고른 품목 이름이고, [T]는 그 종류의 결과(판정과 박스)다.
 */
class AccessoryStability<T>(private val required: Int) {
    private val history = ArrayDeque<Set<String>>()

    /** [current]: 이번 확인에서 나온 종류 이름 -> 결과. 연속으로 확인된 종류의 결과만 이번 값으로 돌려준다. */
    fun update(current: Map<String, T>): List<T> {
        history.addLast(current.keys.toSet())
        while (history.size > required) history.removeFirst()
        if (history.size < required) return emptyList()
        return current.filterKeys { key -> history.all { key in it } }.values.toList()
    }

    /** 소품이 보이지 않을 때 기록을 지운다. */
    fun clear() {
        history.clear()
    }
}
