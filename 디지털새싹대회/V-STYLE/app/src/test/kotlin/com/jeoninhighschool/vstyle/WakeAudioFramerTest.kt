package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.speech.WakeAudioFramer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class WakeAudioFramerTest {

    @Test
    fun feed_reframes512SamplesIntoExact1280FramesWithoutDroppingSamples() {
        val framer = WakeAudioFramer(frameSize = 1280)
        val emitted = mutableListOf<ShortArray>()

        // 512 * 5 = 2560 samples == 2 * 1280 frames
        var nextVal = 0
        repeat(5) {
            val chunk = ShortArray(512) { (nextVal++).toShort() }
            framer.feed(chunk) { frame ->
                emitted.add(frame.copyOf())
                true
            }
        }

        assertEquals(2, emitted.size)
        assertEquals(1280, emitted[0].size)
        assertEquals(1280, emitted[1].size)
        assertArrayEquals(ShortArray(1280) { it.toShort() }, emitted[0])
        assertArrayEquals(ShortArray(1280) { (1280 + it).toShort() }, emitted[1])
    }

    @Test
    fun feed_stopsEarlyAndResetsBufferWhenCallbackReturnsFalse() {
        val framer = WakeAudioFramer(frameSize = 1280)
        var calls = 0

        // Feed 1536 samples at once: first 1280 triggers false, trailing 256 must be discarded on reset
        val firstBatch = ShortArray(1536) { 7 }
        framer.feed(firstBatch) {
            calls++
            false
        }
        assertEquals(1, calls)

        // Next 1280 samples should contain only new samples (42), not leftover 7s
        val captured = mutableListOf<ShortArray>()
        val secondBatch = ShortArray(1280) { 42 }
        framer.feed(secondBatch) { frame ->
            captured.add(frame.copyOf())
            true
        }
        assertEquals(1, captured.size)
        assertEquals(42.toShort(), captured[0][0])
        assertEquals(42.toShort(), captured[0][1279])
    }

    @Test
    fun pcm16ToFloat_scalesWithinNormalizedRange() {
        val input = shortArrayOf(Short.MIN_VALUE, -16384, 0, 16384, Short.MAX_VALUE)
        val floats = WakeAudioFramer.pcm16ToFloat(input)

        assertEquals(-1.0f, floats[0], 1e-4f)
        assertEquals(-0.5f, floats[1], 1e-4f)
        assertEquals(0.0f, floats[2], 1e-6f)
        assertEquals(0.5f, floats[3], 1e-4f)
        assertEquals(1.0f, floats[4], 1e-4f)
    }
}
