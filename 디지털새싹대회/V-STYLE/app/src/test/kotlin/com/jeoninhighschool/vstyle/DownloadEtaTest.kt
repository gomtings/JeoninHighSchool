package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.DownloadEta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadEtaTest {

    private var now = 0L
    private val eta = DownloadEta { now }

    private fun advanceSeconds(seconds: Long) {
        now += seconds * 1_000_000_000L
    }

    @Test
    fun remainingSeconds_isUnknownUntilThereIsEnoughData() {
        assertNull(eta.remainingSeconds(0, 1000))
        advanceSeconds(1)
        assertNull(eta.remainingSeconds(100, 1000))
    }

    @Test
    fun remainingSeconds_usesTheAverageSpeed() {
        eta.remainingSeconds(0, 1000)
        advanceSeconds(10)

        // 10초에 200바이트 -> 초당 20바이트, 800바이트가 남아 40초
        assertEquals(40L, eta.remainingSeconds(200, 1000))
    }

    @Test
    fun remainingSeconds_ignoresBytesAlreadyDownloadedBeforeTheFirstReport() {
        eta.remainingSeconds(500, 1000) // 이어받기로 시작
        advanceSeconds(10)

        // 이 세션에서는 10초에 100바이트 -> 초당 10바이트, 400바이트가 남아 40초
        assertEquals(40L, eta.remainingSeconds(600, 1000))
    }

    @Test
    fun format_isHoursMinutesSeconds() {
        assertEquals("00:00:00", DownloadEta.format(0))
        assertEquals("00:01:05", DownloadEta.format(65))
        assertEquals("01:02:05", DownloadEta.format(3725))
    }
}
