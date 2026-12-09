package com.jeoninhighschool.vstyle.ai

import java.util.Locale

/**
 * 받는 속도로 남은 시간을 어림한다. 첫 보고 이후 평균 속도를 쓰므로 이어받기로 이미 받아 둔 양은 속도에 섞이지 않는다.
 * 속도를 믿을 만큼 시간이 지나기 전에는 null을 돌려준다.
 */
class DownloadEta(private val nanoTime: () -> Long = System::nanoTime) {
    private var startBytes = -1L
    private var startNanos = 0L

    /** [doneBytes]까지 받았을 때 [totalBytes]까지 남은 초. 아직 알 수 없으면 null. */
    fun remainingSeconds(doneBytes: Long, totalBytes: Long): Long? {
        if (startBytes < 0) {
            startBytes = doneBytes
            startNanos = nanoTime()
            return null
        }
        val seconds = (nanoTime() - startNanos) / 1_000_000_000.0
        val received = doneBytes - startBytes
        if (seconds < MIN_SECONDS || received <= 0) return null
        val bytesPerSecond = received / seconds
        return ((totalBytes - doneBytes).coerceAtLeast(0) / bytesPerSecond).toLong()
    }

    companion object {
        private const val MIN_SECONDS = 2.0

        /** 예: 3725 -> "01:02:05" */
        fun format(seconds: Long): String {
            val s = seconds.coerceAtLeast(0)
            return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
        }
    }
}
