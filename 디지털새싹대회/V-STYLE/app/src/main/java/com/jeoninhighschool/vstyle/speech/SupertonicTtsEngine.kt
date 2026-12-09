package com.jeoninhighschool.vstyle.speech

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import com.jeoninhighschool.vstyle.ai.OrtRuntime
import com.jeoninhighschool.vstyle.ai.ResourceManifest
import com.jeoninhighschool.vstyle.ai.ResourceStore
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Supertonic-3 온디바이스 신경망 TTS 엔진.
 * [ResourceStore]에 설치된 4개의 ONNX 모델(duration_predictor, text_encoder, vector_estimator, vocoder)과
 * 설정·인덱서·음성 스타일 파일로 한국어 음성을 44.1kHz PCM으로 합성한다.
 */
class SupertonicTtsEngine private constructor(
    private val config: SupertonicConfig,
    private val indexer: IntArray,
    private val styleTtlTensor: OnnxTensor,
    private val styleDpTensor: OnnxTensor,
    private val options: OrtSession.SessionOptions,
    private val dpSession: OrtSession,
    private val textEncSession: OrtSession,
    private val vectorEstSession: OrtSession,
    private val vocoderSession: OrtSession
) : AutoCloseable {

    val sampleRate: Int get() = config.ae.sample_rate
    private val baseChunkSize: Int get() = config.ae.base_chunk_size
    private val chunkCompress: Int get() = config.ttl.chunk_compress_factor
    private val ldim: Int get() = config.ttl.latent_dim

    /** 문장 청크 하나를 16-bit PCM 모노 오디오로 합성한다. 중간에 취소되면 null을 돌려준다. */
    @Synchronized
    fun synthesizeChunk(
        chunkText: String,
        speed: Float = 1.05f,
        totalStep: Int = DEFAULT_STEPS,
        isCancelled: () -> Boolean = { false }
    ): ShortArray? {
        if (isCancelled()) return null
        val preprocessed = SupertonicTextProcessor.preprocessText(chunkText, "ko")
        if (preprocessed.isEmpty()) return ShortArray(0)
        val ids = SupertonicTextProcessor.encode(preprocessed, indexer)
        if (ids.isEmpty()) return ShortArray(0)

        val env = OrtRuntime.environment
        val seqLen = ids.size.toLong()
        val maskFlat = FloatArray(ids.size) { 1.0f }

        OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1L, seqLen)).use { textIdsTensor ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(maskFlat), longArrayOf(1L, 1L, seqLen)).use { textMaskTensor ->
                val rawDuration = dpSession.run(
                    mapOf(
                        "text_ids" to textIdsTensor,
                        "style_dp" to styleDpTensor,
                        "text_mask" to textMaskTensor
                    )
                ).use { dpResult ->
                    when (val v = dpResult[0].value) {
                        is Array<*> -> (v[0] as FloatArray)[0]
                        is FloatArray -> v[0]
                        else -> throw IllegalStateException("예상치 못한 duration 출력 형식: ${v?.javaClass}")
                    }
                }
                if (isCancelled()) return null

                val effectiveSpeed = speed.coerceIn(0.6f, 2.0f)
                val safeRawDuration = if (rawDuration.isFinite()) rawDuration else 1.0f
                val duration = (safeRawDuration / effectiveSpeed).coerceIn(0.15f, 30f)

                textEncSession.run(
                    mapOf(
                        "text_ids" to textIdsTensor,
                        "style_ttl" to styleTtlTensor,
                        "text_mask" to textMaskTensor
                    )
                ).use { textEncResult ->
                    if (isCancelled()) return null
                    val textEmbTensor = textEncResult[0] as OnnxTensor

                    val latentLen = SupertonicTextProcessor.latentLength(
                        duration,
                        sampleRate,
                        baseChunkSize,
                        chunkCompress
                    )
                    val latentDim = ldim * chunkCompress
                    var xtFlat = SupertonicTextProcessor.sampleNoisyLatent(latentDim, latentLen)
                    val latentMaskFlat = FloatArray(latentLen) { 1.0f }

                    OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(latentMaskFlat),
                        longArrayOf(1L, 1L, latentLen.toLong())
                    ).use { latentMaskTensor ->
                        OnnxTensor.createTensor(env, floatArrayOf(totalStep.toFloat())).use { totalStepTensor ->
                            for (step in 0 until totalStep) {
                                if (isCancelled()) return null
                                OnnxTensor.createTensor(
                                    env,
                                    FloatBuffer.wrap(xtFlat),
                                    longArrayOf(1L, latentDim.toLong(), latentLen.toLong())
                                ).use { noisyLatentTensor ->
                                    OnnxTensor.createTensor(env, floatArrayOf(step.toFloat())).use { currentStepTensor ->
                                        vectorEstSession.run(
                                            mapOf(
                                                "noisy_latent" to noisyLatentTensor,
                                                "text_emb" to textEmbTensor,
                                                "style_ttl" to styleTtlTensor,
                                                "latent_mask" to latentMaskTensor,
                                                "text_mask" to textMaskTensor,
                                                "current_step" to currentStepTensor,
                                                "total_step" to totalStepTensor
                                            )
                                        ).use { estResult ->
                                            @Suppress("UNCHECKED_CAST")
                                            val denoised = (estResult[0].value as Array<Array<FloatArray>>)[0]
                                            var idx = 0
                                            for (d in 0 until latentDim) {
                                                System.arraycopy(denoised[d], 0, xtFlat, idx, latentLen)
                                                idx += latentLen
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isCancelled()) return null
                    val wavFloat = OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(xtFlat),
                        longArrayOf(1L, latentDim.toLong(), latentLen.toLong())
                    ).use { finalLatentTensor ->
                        vocoderSession.run(mapOf("latent" to finalLatentTensor)).use { vocResult ->
                            @Suppress("UNCHECKED_CAST")
                            (vocResult[0].value as Array<FloatArray>)[0]
                        }
                    }

                    val wavLen = (sampleRate * duration).toInt().coerceIn(0, wavFloat.size)
                    val pcm = ShortArray(wavLen)
                    for (i in 0 until wavLen) {
                        val s = wavFloat[i].coerceIn(-1.0f, 1.0f)
                        pcm[i] = (s * 32767.0f).toInt().toShort()
                    }
                    return pcm
                }
            }
        }
    }

    override fun close() {
        runCatching { dpSession.close() }
        runCatching { textEncSession.close() }
        runCatching { vectorEstSession.close() }
        runCatching { vocoderSession.close() }
        runCatching { styleTtlTensor.close() }
        runCatching { styleDpTensor.close() }
        runCatching { options.close() }
    }

    companion object {
        const val DEFAULT_STEPS = 5

        /** [ResourceStore]에 Supertonic 파일 7개가 모두 설치되어 있는지 확인한다. */
        fun isInstalled(store: ResourceStore): Boolean =
            REQUIRED_FILES.all { store.file(ResourceManifest.TTS, it) != null }

        /** [ResourceUpdater] 설치 전 유효성 검사. 문제가 있으면 이유 문자열, 통과면 null. */
        fun problemWith(files: Map<String, File>): String? = try {
            for (name in REQUIRED_FILES) {
                val f = files[name] ?: return "$name 파일이 없습니다"
                if (!f.isFile || f.length() <= 0L) return "$name 파일이 비어 있습니다"
            }
            SupertonicTextProcessor.parseConfig(files.getValue(ResourceManifest.TTS_CONFIG).readText(Charsets.UTF_8))
            SupertonicTextProcessor.parseIndexer(files.getValue(ResourceManifest.TTS_UNICODE_INDEXER).readText(Charsets.UTF_8))
            SupertonicTextProcessor.parseVoiceStyle(files.getValue(ResourceManifest.TTS_VOICE_STYLE).readText(Charsets.UTF_8))
            null
        } catch (e: Exception) {
            e.message ?: e.toString()
        }

        /** [ResourceStore]에서 Supertonic-2 엔진을 연다. 미설치거나 파일이 손상되었으면 null. */
        fun fromStore(store: ResourceStore): SupertonicTtsEngine? {
            if (!isInstalled(store)) return null
            val configFile = store.file(ResourceManifest.TTS, ResourceManifest.TTS_CONFIG) ?: return null
            val indexerFile = store.file(ResourceManifest.TTS, ResourceManifest.TTS_UNICODE_INDEXER) ?: return null
            val styleFile = store.file(ResourceManifest.TTS, ResourceManifest.TTS_VOICE_STYLE) ?: return null
            val dpFile = store.file(ResourceManifest.TTS, ResourceManifest.TTS_DURATION_PREDICTOR) ?: return null
            val textEncFile = store.file(ResourceManifest.TTS, ResourceManifest.TTS_TEXT_ENCODER) ?: return null
            val vectorEstFile = store.file(ResourceManifest.TTS, ResourceManifest.TTS_VECTOR_ESTIMATOR) ?: return null
            val vocoderFile = store.file(ResourceManifest.TTS, ResourceManifest.TTS_VOCODER) ?: return null

            var options: OrtSession.SessionOptions? = null
            var ttlTensor: OnnxTensor? = null
            var dpTensor: OnnxTensor? = null
            var dpSession: OrtSession? = null
            var textEncSession: OrtSession? = null
            var vectorEstSession: OrtSession? = null
            var vocoderSession: OrtSession? = null

            return try {
                val config = SupertonicTextProcessor.parseConfig(configFile.readText(Charsets.UTF_8))
                val indexer = SupertonicTextProcessor.parseIndexer(indexerFile.readText(Charsets.UTF_8))
                val style = SupertonicTextProcessor.parseVoiceStyle(styleFile.readText(Charsets.UTF_8))
                val env = OrtRuntime.environment

                ttlTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(style.ttlFlat), style.ttlDims)
                dpTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(style.dpFlat), style.dpDims)
                options = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(2)
                    setInterOpNumThreads(1)
                }
                dpSession = env.createSession(dpFile.absolutePath, options)
                textEncSession = env.createSession(textEncFile.absolutePath, options)
                vectorEstSession = env.createSession(vectorEstFile.absolutePath, options)
                vocoderSession = env.createSession(vocoderFile.absolutePath, options)

                SupertonicTtsEngine(
                    config = config,
                    indexer = indexer,
                    styleTtlTensor = ttlTensor,
                    styleDpTensor = dpTensor,
                    options = options,
                    dpSession = dpSession,
                    textEncSession = textEncSession,
                    vectorEstSession = vectorEstSession,
                    vocoderSession = vocoderSession
                )
            } catch (_: Throwable) {
                runCatching { dpSession?.close() }
                runCatching { textEncSession?.close() }
                runCatching { vectorEstSession?.close() }
                runCatching { vocoderSession?.close() }
                runCatching { ttlTensor?.close() }
                runCatching { dpTensor?.close() }
                runCatching { options?.close() }
                null
            }
        }

        private val REQUIRED_FILES = listOf(
            ResourceManifest.TTS_CONFIG,
            ResourceManifest.TTS_UNICODE_INDEXER,
            ResourceManifest.TTS_VOICE_STYLE,
            ResourceManifest.TTS_DURATION_PREDICTOR,
            ResourceManifest.TTS_TEXT_ENCODER,
            ResourceManifest.TTS_VECTOR_ESTIMATOR,
            ResourceManifest.TTS_VOCODER
        )
    }
}
