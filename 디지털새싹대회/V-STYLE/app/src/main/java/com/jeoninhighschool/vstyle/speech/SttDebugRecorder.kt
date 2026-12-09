package com.jeoninhighschool.vstyle.speech

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 디버그 빌드에서만, 음성 인식 모델에 넘긴 음성 구간을 WAV로 남긴다.
 * 인식이 틀릴 때 소리가 깨졌는지(입력 문제) 소리는 정상인지(모델 문제)를 귀로 확인하고,
 * 같은 녹음으로 여러 모델을 PC에서 비교하기 위한 것이다. 음성은 개인정보라 릴리스 빌드에서는 아무것도 하지 않는다.
 *
 * 저장 위치: `Android/data/<패키지>/files/stt_debug/` (adb pull 로 꺼낼 수 있다). 최근 [KEEP_LAST]개만 남긴다.
 */
internal object SttDebugRecorder {
    private const val TAG = "SttDebugRecorder"
    private const val DIR_NAME = "stt_debug"
    private const val KEEP_LAST = 20

    fun isEnabled(context: Context): Boolean =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** [samples](16kHz, -1..1)를 WAV로 저장한다. 저장하지 않았거나 실패하면 null. */
    fun save(context: Context, samples: FloatArray, sampleRate: Int, recognized: String): File? {
        if (!isEnabled(context) || samples.isEmpty()) return null
        return runCatching {
            val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, DIR_NAME).apply { mkdirs() }
            val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss_SSS", java.util.Locale.US).format(java.util.Date())
            val file = File(dir, "stt_$stamp.wav")
            writeWav(file, samples, sampleRate)
            // 인식 결과를 옆에 적어 두면 나중에 어떤 녹음이 어떤 결과였는지 바로 안다
            File(dir, "stt_$stamp.txt").writeText(recognized, Charsets.UTF_8)
            prune(dir)
            Log.d(TAG, "STT 입력 저장: ${file.absolutePath}")
            file
        }.onFailure { Log.w(TAG, "STT 입력 저장 실패", it) }.getOrNull()
    }

    private fun prune(dir: File) {
        val wavs = dir.listFiles { f -> f.extension == "wav" }?.sortedBy { it.name }.orEmpty()
        wavs.dropLast(KEEP_LAST).forEach { wav ->
            wav.delete()
            File(wav.parentFile, wav.nameWithoutExtension + ".txt").delete()
        }
    }

    private fun writeWav(file: File, samples: FloatArray, sampleRate: Int) {
        val dataBytes = samples.size * 2
        val buffer = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
        buffer.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        buffer.put("data".toByteArray()).putInt(dataBytes)
        for (s in samples) {
            buffer.putShort((s.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        }
        RandomAccessFile(file, "rw").use { it.setLength(0); it.write(buffer.array()) }
    }
}
