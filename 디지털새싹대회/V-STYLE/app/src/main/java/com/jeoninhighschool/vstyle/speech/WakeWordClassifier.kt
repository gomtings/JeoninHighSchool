package com.jeoninhighschool.vstyle.speech

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.nio.FloatBuffer

/**
 * openWakeWord 방식의 호출어 판별. 소리 80ms(1280샘플)씩 받아 다음 순서로 점수(0~1)를 낸다.
 *  1) 멜 스펙트로그램 모델: 최근 1760샘플 -> 8프레임
 *  2) 임베딩 모델: 최근 76프레임 -> 96개 숫자
 *  3) 호출어 모델: 최근 임베딩 16개 -> 점수
 * 1), 2)는 openWakeWord가 정해 둔 고정 모델이고, 3)만 학습한 호출어 모델(ko_wakeword.onnx)이라 서버에서 바꿀 수 있다.
 * 여러 스레드에서 함께 쓰지 않는다.
 */
class WakeWordClassifier(melModel: ByteArray, embeddingModel: ByteArray, wakeModel: ByteArray) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(1) }
    private val mel = env.createSession(melModel, options)
    private val embedding = env.createSession(embeddingModel, options)
    private val wake = env.createSession(wakeModel, options)

    private val samples = FloatArray(WINDOW_SAMPLES)          // 최근 소리 (처음에는 무음)
    private val melFrames = ArrayDeque<FloatArray>()          // 최근 멜 프레임
    private val embeddings = ArrayDeque<FloatArray>()         // 최근 임베딩

    init {
        repeat(EMBED_FRAMES) { melFrames.addLast(FloatArray(MEL_BINS) { 1f }) }
    }

    /** [chunk]는 정확히 [CHUNK_SAMPLES]개의 16kHz 소리다. 점수를 낼 만큼 쌓이지 않았으면 0을 돌려준다. */
    fun score(chunk: ShortArray): Float {
        require(chunk.size == CHUNK_SAMPLES) { "소리 조각은 ${CHUNK_SAMPLES}샘플이어야 합니다" }

        System.arraycopy(samples, CHUNK_SAMPLES, samples, 0, WINDOW_SAMPLES - CHUNK_SAMPLES)
        for (i in 0 until CHUNK_SAMPLES) samples[WINDOW_SAMPLES - CHUNK_SAMPLES + i] = chunk[i].toFloat()

        OnnxTensor.createTensor(env, FloatBuffer.wrap(samples), longArrayOf(1, WINDOW_SAMPLES.toLong())).use { input ->
            mel.run(mapOf(mel.inputNames.first() to input)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val frames = (out[0].value as Array<Array<Array<FloatArray>>>)[0][0]
                for (frame in frames) {
                    melFrames.addLast(FloatArray(MEL_BINS) { frame[it] / 10f + 2f })
                    if (melFrames.size > EMBED_FRAMES) melFrames.removeFirst()
                }
            }
        }

        val flat = FloatArray(EMBED_FRAMES * MEL_BINS)
        melFrames.forEachIndexed { i, frame -> System.arraycopy(frame, 0, flat, i * MEL_BINS, MEL_BINS) }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(flat), longArrayOf(1, EMBED_FRAMES.toLong(), MEL_BINS.toLong(), 1)).use { input ->
            embedding.run(mapOf(embedding.inputNames.first() to input)).use { out ->
                @Suppress("UNCHECKED_CAST")
                embeddings.addLast((out[0].value as Array<Array<Array<FloatArray>>>)[0][0][0].copyOf())
                if (embeddings.size > WAKE_EMBEDDINGS) embeddings.removeFirst()
            }
        }
        if (embeddings.size < WAKE_EMBEDDINGS) return 0f

        return predict(wake, embeddings.toList())
    }

    override fun close() {
        runCatching { mel.close() }
        runCatching { embedding.close() }
        runCatching { wake.close() }
        runCatching { options.close() }
    }

    companion object {
        const val SAMPLE_RATE = 16000
        const val CHUNK_SAMPLES = 1280              // 80ms
        private const val WINDOW_SAMPLES = CHUNK_SAMPLES + 480
        private const val MEL_BINS = 32
        private const val EMBED_FRAMES = 76
        private const val EMBED_SIZE = 96
        private const val WAKE_EMBEDDINGS = 16

        private fun predict(session: OrtSession, window: List<FloatArray>): Float {
            val env = OrtEnvironment.getEnvironment()
            val flat = FloatArray(WAKE_EMBEDDINGS * EMBED_SIZE)
            window.forEachIndexed { i, e -> System.arraycopy(e, 0, flat, i * EMBED_SIZE, EMBED_SIZE) }
            OnnxTensor.createTensor(env, FloatBuffer.wrap(flat), longArrayOf(1, WAKE_EMBEDDINGS.toLong(), EMBED_SIZE.toLong())).use { input ->
                session.run(mapOf(session.inputNames.first() to input)).use { out ->
                    @Suppress("UNCHECKED_CAST")
                    return (out[0].value as Array<FloatArray>)[0][0]
                }
            }
        }

        /**
         * 서버에서 받은 호출어 모델을 설치하기 전에 확인한다. 문제가 있으면 이유를, 괜찮으면 null을 돌려준다.
         * 입력이 임베딩 16개(16x96)이고 점수 하나를 내는 모델이어야 하며, 점수가 0~1이어야 한다.
         */
        fun problemWith(model: ByteArray): String? {
            return try {
                val env = OrtEnvironment.getEnvironment()
                env.createSession(model, OrtSession.SessionOptions()).use { session ->
                    val shape = (session.inputInfo.values.singleOrNull()?.info as? TensorInfo)?.shape
                        ?: return "입력이 하나인 모델이 아니에요"
                    if (shape.size != 3 || shape[1] != WAKE_EMBEDDINGS.toLong() || shape[2] != EMBED_SIZE.toLong()) {
                        return "입력 모양이 ${shape.toList()}예요 (필요: [배치, 16, 96])"
                    }
                    val score = predict(session, List(WAKE_EMBEDDINGS) { FloatArray(EMBED_SIZE) })
                    if (score.isNaN() || score < 0f || score > 1f) "점수가 0~1이 아니에요 ($score)" else null
                }
            } catch (e: Exception) {
                "모델을 읽지 못했어요: ${e.message}"
            }
        }
    }
}
