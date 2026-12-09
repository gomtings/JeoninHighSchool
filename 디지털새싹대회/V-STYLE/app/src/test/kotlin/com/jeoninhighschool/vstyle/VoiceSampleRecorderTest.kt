package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.speech.VoiceSampleRecorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VoiceSampleRecorderTest {
    private val recorder = VoiceSampleRecorder()

    @Test
    fun toWav_writesA16kMono16bitHeaderTheServerAccepts() {
        val wav = VoiceSampleRecorder.toWav(shortArrayOf(1, -2, 3))
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)

        assertEquals(44 + 6, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
        assertEquals("fmt ", String(wav, 12, 4))
        assertEquals(1, b.getShort(20).toInt())      // PCM
        assertEquals(1, b.getShort(22).toInt())      // 모노
        assertEquals(16000, b.getInt(24))
        assertEquals(16, b.getShort(34).toInt())
        assertEquals("data", String(wav, 36, 4))
        assertEquals(6, b.getInt(40))
        assertEquals(-2, b.getShort(46).toInt())
    }

    @Test
    fun trim_keepsTheSpokenPartWithSomeMargin() {
        val pcm = ShortArray(56000)                              // 3.5초
        for (i in 16000 until 32000) pcm[i] = (if (i % 2 == 0) 8000 else -8000).toShort()
        val r = recorder.trim(pcm) as VoiceSampleRecorder.Result.Ok

        // 말한 1초 + 앞뒤 0.15초씩
        assertEquals(16000 + 2 * 2400, r.pcm.size)
    }

    @Test
    fun trim_rejectsAlmostSilentRecordings() {
        val pcm = ShortArray(56000) { 200 }
        assertTrue(recorder.trim(pcm) is VoiceSampleRecorder.Result.TooQuiet)
    }

    @Test
    fun trim_widensVeryShortSoundsToTheServerMinimum() {
        val pcm = ShortArray(56000)
        pcm[30000] = 9000
        val r = recorder.trim(pcm) as VoiceSampleRecorder.Result.Ok
        assertTrue(r.pcm.size >= 16000 * 4 / 10)
    }
}
