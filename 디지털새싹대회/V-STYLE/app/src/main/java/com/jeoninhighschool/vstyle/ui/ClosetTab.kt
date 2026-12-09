package com.jeoninhighschool.vstyle.ui

import com.jeoninhighschool.vstyle.data.ClothingItem

/** 옷장 목록의 종류별 탭. [categories]가 비어 있는 ALL은 모두, ETC는 나머지 종류(가방, 모자 등)를 보여 준다. */
enum class ClosetTab(val label: String, private val categories: Set<String>) {
    ALL("전체", emptySet()),
    TOP("상의", setOf("상의")),
    BOTTOM("하의", setOf("하의")),
    OUTER("아우터", setOf("아우터")),
    DRESS("원피스", setOf("원피스")),
    SHOES("신발", setOf("신발")),
    ETC("기타", emptySet());

    fun matches(item: ClothingItem): Boolean = when (this) {
        ALL -> true
        ETC -> entries.none { it != ALL && it != ETC && item.category in it.categories }
        else -> item.category in categories
    }

    fun filter(items: List<ClothingItem>): List<ClothingItem> = items.filter { matches(it) }
}
