package com.jeoninhighschool.vstyle.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 짧은 안내 소리의 음 정의와 합성. 안드로이드에 의존하지 않아 테스트가 된다.
 * 음성 인식이 시작되는 순간을 말이 아니라 소리로 알려서, 토크백처럼 다른 음성 안내와 겹쳐도 "지금 말하면 된다"를 놓치지 않게 한다.
 */
object EarconTones {
    const val SAMPLE_RATE = 22_050

    data class Note(val freqHz: Int, val ms: Int)

    /** 듣기 시작: 올라가는 두 음("지금 말하세요") */
    val LISTEN_START = listOf(Note(660, 70), Note(880, 100))

    /** 듣기 끝: 내려가는 두 음("들었어요") */
    val LISTEN_END = listOf(Note(740, 60), Note(520, 90))

    fun totalMs(notes: List<Note>): Int = notes.sumOf { it.ms }

    /**
     * 음 목록을 16비트 PCM으로 만든다. 음마다 처음과 끝 [FADE_MS]는 서서히 키우고 줄여서 "딸깍" 하는 잡음이 나지 않게 한다.
     * [amplitude]는 최대 크기(0~1)다.
     */
    fun render(notes: List<Note>, amplitude: Float = 0.45f, sampleRate: Int = SAMPLE_RATE): ShortArray {
        val peak = amplitude.coerceIn(0f, 1f) * Short.MAX_VALUE
        val out = ArrayList<Short>()
        for (note in notes) {
            val count = (sampleRate * note.ms / 1000f).roundToInt().coerceAtLeast(1)
            val fade = (sampleRate * FADE_MS / 1000f).roundToInt().coerceAtLeast(1).coerceAtMost(count / 2)
            for (i in 0 until count) {
                val env = when {
                    i < fade -> i / fade.toFloat()
                    i >= count - fade -> (count - 1 - i) / fade.toFloat()
                    else -> 1f
                }
                out.add((sin(2.0 * PI * note.freqHz * i / sampleRate) * peak * env).roundToInt().toShort())
            }
        }
        return out.toShortArray()
    }

    private const val FADE_MS = 8
}

/** 짧은 안내 소리를 낸다. 접근성 안내 소리 채널로 내서 시스템의 접근성 볼륨을 따른다. */
class Earcon(@Suppress("unused") private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())

    /** 듣기 시작 소리가 끝나는 데 걸리는 시간. 이 뒤에 마이크를 열어야 소리가 녹음되지 않는다. */
    val listenStartMs: Long = EarconTones.totalMs(EarconTones.LISTEN_START).toLong()

    fun listenStart() = play(EarconTones.LISTEN_START)

    fun listenEnd() = play(EarconTones.LISTEN_END)

    private fun play(notes: List<EarconTones.Note>) {
        try {
            val pcm = EarconTones.render(notes)
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(EarconTones.SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val track = AudioTrack(attributes, format, pcm.size * 2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE)
            track.write(pcm, 0, pcm.size)
            track.play()
            handler.postDelayed({
                runCatching { track.stop() }
                runCatching { track.release() }
            }, EarconTones.totalMs(notes) + 200L)
        } catch (_: Throwable) {
            // 소리를 못 내도 음성 인식은 그대로 진행한다
        }
    }
}
