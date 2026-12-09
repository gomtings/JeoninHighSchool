package com.jeoninhighschool.vstyle.speech

import kotlin.math.min

/**
 * 512샘플(32ms) 단위로 읽은 PCM16 오디오를 호출어 분류기 입력 단위(1280샘플, 80ms)로
 * 손실 없이 이어 붙여 전달하는 순수 코틀린 프레이머.
 */
internal class WakeAudioFramer(
    private val frameSize: Int = WakeWordClassifier.CHUNK_SAMPLES
) {
    init {
        require(frameSize > 0) { "frameSize must be positive: $frameSize" }
    }

    private val buffer = ShortArray(frameSize)
    private var filled = 0

    fun reset() {
        filled = 0
    }

    /**
     * [samples]의 앞 [length]개 샘플을 채우고, [frameSize]가 찰 때마다 [onFrame]을 호출한다.
     * [onFrame]이 `false`를 돌려주면(예: 호출어 감지) 즉시 중단하고 누적 버퍼를 비운다.
     */
    fun feed(samples: ShortArray, length: Int = samples.size, onFrame: (ShortArray) -> Boolean) {
        var srcPos = 0
        val count = min(length, samples.size)
        while (srcPos < count) {
            val toCopy = min(frameSize - filled, count - srcPos)
            System.arraycopy(samples, srcPos, buffer, filled, toCopy)
            filled += toCopy
            srcPos += toCopy
            if (filled == frameSize) {
                filled = 0
                if (!onFrame(buffer)) {
                    reset()
                    return
                }
            }
        }
    }

    companion object {
        private const val PCM16_SCALE = 32768f

        /** PCM16 샘플을 -1.0..1.0 float 배열로 정규화한다. */
        fun pcm16ToFloat(samples: ShortArray, length: Int = samples.size): FloatArray {
            val count = min(length, samples.size)
            return FloatArray(count) { i -> samples[i] / PCM16_SCALE }
        }
    }
}
