package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.data.ClothingItem
import com.jeoninhighschool.vstyle.ui.ClosetTab
import org.junit.Assert.assertEquals
import org.junit.Test

class ClosetTabTest {

    private fun item(id: Long, category: String) = ClothingItem(id = id, category = category, label = "옷$id")

    private val items = listOf(
        item(1, "상의"), item(2, "하의"), item(3, "아우터"), item(4, "원피스"), item(5, "신발"), item(6, "가방"), item(7, "모자")
    )

    @Test
    fun filter_eachTabShowsOnlyItsCategory() {
        assertEquals(listOf(1L), ClosetTab.TOP.filter(items).map { it.id })
        assertEquals(listOf(2L), ClosetTab.BOTTOM.filter(items).map { it.id })
        assertEquals(listOf(3L), ClosetTab.OUTER.filter(items).map { it.id })
        assertEquals(listOf(4L), ClosetTab.DRESS.filter(items).map { it.id })
        assertEquals(listOf(5L), ClosetTab.SHOES.filter(items).map { it.id })
    }

    @Test
    fun filter_etcHoldsEverythingElseAndAllHoldsEverything() {
        assertEquals(listOf(6L, 7L), ClosetTab.ETC.filter(items).map { it.id })
        assertEquals(items.size, ClosetTab.ALL.filter(items).size)
    }

    @Test
    fun filter_everyItemBelongsToExactlyOneCategoryTab() {
        val tabs = ClosetTab.entries.filter { it != ClosetTab.ALL }
        items.forEach { item -> assertEquals(1, tabs.count { it.matches(item) }) }
    }
}
