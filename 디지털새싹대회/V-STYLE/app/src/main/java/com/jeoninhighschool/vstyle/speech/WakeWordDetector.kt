package com.jeoninhighschool.vstyle.speech

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * "헤이 스타일"을 계속 들으며 기다린다. openWakeWord로 한국어 호출어만 학습시킨 작은 모델을 쓴다([WakeWordClassifier]).
 * 점수가 [threshold] 이상인 상태가 [CONFIRM_CHUNKS]번 연속(약 0.16초) 이어져야 호출어로 본다. 한 번 튀는 점수에 반응하는 것을 막는다.
 *
 * 온디바이스 STT가 활성화되어 [continuous]가 `true`이면 `AudioRecord`(16kHz Mono PCM)를 닫지 않고 계속 재활용한다:
 * - 일반 대기: openWakeWord 분류기로 1280샘플씩 점수 판정
 * - TTS 재생 / 안내 대기([paused]): 마이크 버퍼만 비우고 판정은 멈춤(자기 목소리 오탐 차단)
 * - 음성 명령 수음([attachCaptureSink]): 512샘플 float 청크를 그대로 Silero VAD + SenseVoice로 전달
 *
 * 시스템 `SpeechRecognizer` 모드([continuous] == false)에서는 호출어 감지 즉시 마이크를 완전히 놓고 [onWake]를 부른다.
 */
class WakeWordDetector(
    private val context: Context,
    private val wakeModel: () -> ByteArray,
    private val continuous: () -> Boolean = { false },
    private val threshold: Float = DEFAULT_THRESHOLD,
    private val onError: (Throwable) -> Unit = {},
    private val onWake: () -> Unit
) {
    @Volatile private var running = false
    @Volatile private var recordReady = false
    @Volatile var paused: Boolean = false
    @Volatile private var activeSink: QueueSink? = null
    @Volatile private var wakeCooldownUntilMs: Long = 0L

    private var thread: Thread? = null
    private val sinkLock = Any()

    @Synchronized
    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "WakeWordDetector").also { it.start() }
    }

    /** 마이크를 완전히 놓을 때까지 잠깐 기다린다 (앱 백그라운드, 호출어 끄기, 시스템 STT 전환 등). */
    @Synchronized
    fun stop() {
        running = false
        synchronized(sinkLock) {
            activeSink?.signalEnd()
            activeSink = null
        }
        thread?.let { if (it !== Thread.currentThread()) runCatching { it.join(JOIN_TIMEOUT_MS) } }
        thread = null
        recordReady = false
    }

    /**
     * 이미 열려 있는 연속 `AudioRecord` 스트림을 온디바이스 STT 수음에 연결한다.
     * 감지기가 실행 중이지 않거나 아직 마이크 초기화 전이면 null을 반환한다(호출 측에서 단발 AudioRecord로 폴백).
     */
    internal fun attachCaptureSink(): SpeechManager.SharedAudioCapture? = synchronized(sinkLock) {
        if (!running || !recordReady) return null
        activeSink?.signalEnd()
        val sink = QueueSink { closed ->
            synchronized(sinkLock) {
                if (activeSink === closed) {
                    activeSink = null
                    wakeCooldownUntilMs = SystemClock.elapsedRealtime() + POST_CAPTURE_COOLDOWN_MS
                }
            }
        }
        activeSink = sink
        sink
    }

    @SuppressLint("MissingPermission")
    private fun loop() {
        var record: AudioRecord? = null
        var classifier: WakeWordClassifier? = null
        var wokeForHandoff = false
        try {
            classifier = WakeWordClassifier(readAsset(MEL_ASSET), readAsset(EMBEDDING_ASSET), wakeModel())
            if (!running) return

            val minBuffer = AudioRecord.getMinBufferSize(
                WakeWordClassifier.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                WakeWordClassifier.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                max(minBuffer, WakeWordClassifier.CHUNK_SAMPLES * 8)
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "마이크를 열지 못했습니다")
                return
            }
            record.startRecording()
            recordReady = true

            val readChunk = ShortArray(SherpaOnnxSttEngine.VAD_WINDOW_SAMPLES)
            val framer = WakeAudioFramer(WakeWordClassifier.CHUNK_SAMPLES)
            var hits = 0

            while (running) {
                var filled = 0
                while (running && filled < readChunk.size) {
                    val read = record.read(readChunk, filled, readChunk.size - filled)
                    if (read < 0) return
                    filled += read
                }
                if (!running || filled < readChunk.size) break

                val sink = activeSink
                if (sink != null) {
                    hits = 0
                    framer.reset()
                    sink.offerPcm16(readChunk, filled)
                    continue
                }

                val nowMs = SystemClock.elapsedRealtime()
                if (paused || nowMs < wakeCooldownUntilMs) {
                    hits = 0
                    framer.reset()
                    continue
                }

                framer.feed(readChunk, filled) { wakeFrame ->
                    hits = if (classifier.score(wakeFrame) >= threshold) hits + 1 else 0
                    if (hits >= CONFIRM_CHUNKS) {
                        hits = 0
                        if (continuous()) {
                            // 연속 모드: AudioRecord를 닫지 않고 즉시 명령 수음 상태로 넘긴다
                            wakeCooldownUntilMs = SystemClock.elapsedRealtime() + WAKE_HANDOFF_GRACE_MS
                            onWake()
                        } else {
                            // 시스템 SpeechRecognizer fallback: 마이크를 완전히 닫은 뒤 onWake() 호출
                            running = false
                            wokeForHandoff = true
                        }
                        false
                    } else {
                        true
                    }
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "호출어 감지 중 오류", e)
            onError(e)
        } finally {
            running = false
            recordReady = false
            synchronized(sinkLock) {
                activeSink?.signalEnd()
                activeSink = null
            }
            runCatching { record?.stop() }
            runCatching { record?.release() }
            runCatching { classifier?.close() }
        }
        if (wokeForHandoff) onWake()
    }

    private fun readAsset(name: String): ByteArray = context.assets.open(name).use { it.readBytes() }

    private class QueueSink(
        private val onClose: (QueueSink) -> Unit
    ) : SpeechManager.SharedAudioCapture {
        private val queue = LinkedBlockingQueue<FloatArray>(MAX_QUEUED_CHUNKS)
        @Volatile private var closed = false

        fun offerPcm16(samples: ShortArray, length: Int) {
            if (closed) return
            val floatSamples = WakeAudioFramer.pcm16ToFloat(samples, length)
            if (!queue.offer(floatSamples)) {
                queue.poll()
                queue.offer(floatSamples)
            }
        }

        fun signalEnd() {
            closed = true
            queue.clear()
            queue.offer(END_SENTINEL)
        }

        override fun pollFloatChunk(timeoutMs: Long): FloatArray? {
            if (closed && queue.isEmpty()) return null
            val item = queue.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: return if (closed) null else EMPTY_WAIT
            return if (item === END_SENTINEL) null else item
        }

        override fun close() {
            if (!closed) {
                closed = true
                queue.clear()
                queue.offer(END_SENTINEL)
            }
            onClose(this)
        }

        companion object {
            private const val MAX_QUEUED_CHUNKS = 256
            private val END_SENTINEL = FloatArray(0)
            val EMPTY_WAIT = FloatArray(0)
        }
    }

    companion object {
        private const val TAG = "WakeWordDetector"
        const val WAKE_PHRASE = "헤이 스타일"
        private const val MEL_ASSET = "melspectrogram.onnx"
        private const val EMBEDDING_ASSET = "embedding_model.onnx"
        private const val JOIN_TIMEOUT_MS = 800L
        private const val CONFIRM_CHUNKS = 2
        private const val WAKE_HANDOFF_GRACE_MS = 2000L
        private const val POST_CAPTURE_COOLDOWN_MS = 250L

        /** 모델 점수가 이 값 이상이면 호출어로 본다. 높을수록 오작동은 줄고 못 알아듣는 경우가 늘어난다. */
        const val DEFAULT_THRESHOLD = 0.72f
    }
}
