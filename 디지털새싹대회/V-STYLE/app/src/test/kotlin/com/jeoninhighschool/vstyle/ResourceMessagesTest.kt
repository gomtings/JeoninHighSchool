package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ui.ResourceMessages
import org.junit.Assert.assertEquals
import org.junit.Test

class ResourceMessagesTest {
    @Test
    fun spokenDurationDropsZeroUnits() {
        assertEquals("1시간 2분", ResourceMessages.spokenDuration("01:02:05"))
        assertEquals("12분 30초", ResourceMessages.spokenDuration("00:12:30"))
        assertEquals("45초", ResourceMessages.spokenDuration("00:00:45"))
        assertEquals("곧 끝남", ResourceMessages.spokenDuration("00:00:00"))
    }

    @Test
    fun progressLineIsTheSameWordingEverywhere() {
        assertEquals(
            "전체 약 3.3GB, 5개 중 2번째 파일, 40퍼센트, 남은 시간 12분 30초",
            ResourceMessages.progressLine(2, 5, 40, "3.3GB", "00:12:30")
        )
        assertEquals(
            "3개 중 1번째 파일, 0퍼센트, 남은 시간 계산 중",
            ResourceMessages.progressLine(1, 3, 0, "", null)
        )
    }
}
