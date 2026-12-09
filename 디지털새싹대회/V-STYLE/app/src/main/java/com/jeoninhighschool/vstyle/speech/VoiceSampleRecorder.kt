package com.jeoninhighschool.vstyle.speech

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * "호출어 학습 돕기"에서 사용자가 직접 한 번 말한 짧은 소리를 녹음한다. 호출어 감지와 같은 마이크 설정(16kHz, 모노)을 쓴다.
 * 앞뒤의 조용한 부분은 잘라 내고 말한 부분만 남긴다. 마이크를 쓰므로 호출어 감지가 멈춰 있을 때만 부른다.
 */
class VoiceSampleRecorder {

    sealed interface Result {
        class Ok(val pcm: ShortArray) : Result
        /** 소리가 거의 녹음되지 않음 */
        data object TooQuiet : Result
        /** 마이크를 열지 못함 */
        data object Failed : Result
    }

    @SuppressLint("MissingPermission")
    suspend fun record(durationMs: Int = RECORD_MS): Result = withContext(Dispatchers.IO) {
        val total = SAMPLE_RATE * durationMs / 1000
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            max(minBuffer, 8192)
        )
        try {
            if (record.state != AudioRecord.STATE_INITIALIZED) return@withContext Result.Failed
            val pcm = ShortArray(total)
            record.startRecording()
            var filled = 0
            while (filled < total) {
                coroutineContext.ensureActive()
                val read = record.read(pcm, filled, min(2048, total - filled))
                if (read < 0) return@withContext Result.Failed
                filled += read
            }
            trim(pcm)
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }

    /** 소리 나는 부분만 남기고 앞뒤에 조금 여유를 둔다. 너무 작으면 [Result.TooQuiet]. */
    internal fun trim(pcm: ShortArray): Result {
        val peak = pcm.maxOf { abs(it.toInt()) }
        if (peak < MIN_PEAK) return Result.TooQuiet

        val threshold = max(400, peak / 12)
        val first = pcm.indexOfFirst { abs(it.toInt()) >= threshold }
        val last = pcm.indexOfLast { abs(it.toInt()) >= threshold }
        var start = max(0, first - MARGIN)
        var end = min(pcm.size, last + 1 + MARGIN)
        // 서버는 0.3초 이상을 받는다. 아주 짧게 끊긴 소리는 앞뒤로 넓혀서 보낸다
        if (end - start < MIN_SAMPLES) {
            val extra = (MIN_SAMPLES - (end - start) + 1) / 2
            start = max(0, start - extra)
            end = min(pcm.size, end + extra)
        }
        return Result.Ok(pcm.copyOfRange(start, end))
    }

    /** [pcm]을 한 번 들려준다. 끝날 때까지 기다린다. */
    suspend fun play(pcm: ShortArray) = withContext(Dispatchers.IO) {
        val bytes = pcm.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            delay(pcm.size * 1000L / SAMPLE_RATE + 200)
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    }

    companion object {
        const val SAMPLE_RATE = 16000
        const val RECORD_MS = 3500
        private const val MIN_PEAK = 1000
        private const val MARGIN = SAMPLE_RATE * 15 / 100          // 앞뒤 0.15초
        private const val MIN_SAMPLES = SAMPLE_RATE * 4 / 10        // 0.4초

        /** 16kHz 모노 16bit PCM을 WAV 파일 바이트로 만든다. */
        fun toWav(pcm: ShortArray): ByteArray {
            val dataSize = pcm.size * 2
            val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
            buffer.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
                .putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
            buffer.put("data".toByteArray()).putInt(dataSize)
            pcm.forEach { buffer.putShort(it) }
            return buffer.array()
        }
    }
}
