package com.jeoninhighschool.vstyle.community

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import android.content.Context
import com.jeoninhighschool.vstyle.ai.OrtRuntime
import com.jeoninhighschool.vstyle.ai.ResourceManifest
import com.jeoninhighschool.vstyle.ai.ResourceStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.exp

/**
 * 비속어 사전이 잡지 못하는 변형·문맥형 유해 표현을 기기 안에서 판단하는 KcELECTRA-small 모델(int8 ONNX).
 * 유해인지 아닌지만 판단한다 (카테고리는 화면에 보여 주지 않으므로 쓰지 않는다).
 * 학습과 임계값 튜닝은 export_vstyle_android.ipynb가 하고, 그 결과가 kcelectra_small_toxic_config.json에 들어 있다.
 * 모델 파일이 없거나 읽지 못하면 [fromAssets]가 null을 돌려주고, 그때는 사전 검사만 한다 (서버가 다시 검사한다).
 */
class ToxicClassifier private constructor(
    private val config: ToxicConfig,
    private val tokenizer: WordPieceTokenizer,
    private val session: OrtSession
) : AutoCloseable {

    class Result(val toxic: Boolean, val score: Float)

    @Serializable
    class ToxicConfig(
        val format: String,
        val max_len: Int,
        val threshold: Float
    )

    fun isToxic(text: String): Boolean = classify(text).toxic

    fun classify(text: String): Result {
        val cleaned = clean(text)
        if (cleaned.isEmpty()) return Result(false, 0f)
        val toxicProb = softmaxToxic(run(tokenizer.encode(cleaned, config.max_len)))
        return Result(toxicProb >= config.threshold, toxicProb)
    }

    private fun run(ids: LongArray): FloatArray {
        val env = OrtRuntime.environment
        val mask = LongArray(ids.size) { 1L }
        OnnxTensor.createTensor(env, arrayOf(ids)).use { idTensor ->
            OnnxTensor.createTensor(env, arrayOf(mask)).use { maskTensor ->
                session.run(mapOf("input_ids" to idTensor, "attention_mask" to maskTensor)).use { out ->
                    @Suppress("UNCHECKED_CAST")
                    return (out[0].value as Array<FloatArray>)[0]
                }
            }
        }
    }

    private fun softmaxToxic(logits: FloatArray): Float {
        val max = maxOf(logits[0], logits[1])
        val e0 = exp(logits[0] - max)
        val e1 = exp(logits[1] - max)
        return e1 / (e0 + e1)
    }

    override fun close() {
        runCatching { session.close() }
    }

    companion object {
        const val SUPPORTED_FORMAT = "toxic-v1"
        const val MODEL_FILE = ResourceManifest.TOXIC_MODEL_FILE
        const val VOCAB_FILE = ResourceManifest.TOXIC_VOCAB_FILE
        const val CONFIG_FILE = ResourceManifest.TOXIC_CONFIG_FILE

        private val json = Json { ignoreUnknownKeys = true }
        private val MARKING = Regex("'{2,}")
        private val SPACES = Regex("\\s+")

        /** 학습 때와 같은 전처리: 데이터에 섞여 있던 ''강조'' 표시를 지우고 공백을 하나로 맞춘다. */
        fun clean(text: String): String = SPACES.replace(MARKING.replace(text, ""), " ").trim()

        fun parseConfig(text: String): ToxicConfig = json.decodeFromString(ToxicConfig.serializer(), text)

        /** 설정이 이 앱이 아는 형식이고 앞뒤가 맞는지 검사한다. 문제가 없으면 null. */
        fun problemWith(config: ToxicConfig): String? = when {
            config.format != SUPPORTED_FORMAT -> "모르는 형식이에요 (${config.format})"
            config.max_len !in 8..512 -> "max_len이 이상해요 (${config.max_len})"
            config.threshold !in 0f..1f -> "임계값이 이상해요 (${config.threshold})"
            else -> null
        }

        private fun create(configText: String, vocab: List<String>, model: ByteArray): ToxicClassifier {
            val config = parseConfig(configText)
            problemWith(config)?.let { throw IllegalArgumentException(it) }
            val session = OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(2)
                OrtRuntime.environment.createSession(model, options)
            }
            return ToxicClassifier(config, WordPieceTokenizer(vocab), session)
        }

        /**
         * 서버에서 받은 모델을 설치하기 전에 검사한다. 읽을 수 없거나 점수가 이상하면 이유를, 통과하면 null.
         * 잘못 올린 파일을 설치하면 이 모델이 항상 "문제없음"만 내므로 막는다.
         */
        fun problemWith(configText: String, vocab: List<String>, model: ByteArray): String? = try {
            create(configText, vocab, model).use { classifier ->
                val score = classifier.classify("테스트 문장입니다").score
                if (score.isNaN() || score < 0f || score > 1f) "점수가 0~1이 아니에요 ($score)" else null
            }
        } catch (e: Exception) {
            "모델을 읽지 못했어요: ${e.message}"
        }

        private fun fromStore(store: ResourceStore): ToxicClassifier? = try {
            val config = store.file(ResourceManifest.TOXIC, CONFIG_FILE)!!.readText(Charsets.UTF_8)
            val vocab = store.file(ResourceManifest.TOXIC, VOCAB_FILE)!!.readLines(Charsets.UTF_8)
            create(config, vocab, store.file(ResourceManifest.TOXIC, MODEL_FILE)!!.readBytes())
        } catch (e: Exception) {
            null
        }

        /** 앱에 들어 있는 모델을 읽는다. 파일이 없거나 형식이 맞지 않으면 null (사전 검사만 쓴다). */
        fun fromAssets(context: Context): ToxicClassifier? = try {
            val assets = context.assets
            create(
                assets.open(CONFIG_FILE).bufferedReader(Charsets.UTF_8).use { it.readText() },
                assets.open(VOCAB_FILE).bufferedReader(Charsets.UTF_8).use { it.readLines() },
                assets.open(MODEL_FILE).use { it.readBytes() }
            )
        } catch (e: Exception) {
            null
        }

        /** 서버에서 받아 둔 모델이 있고 올바르면 그것을, 아니면 앱에 들어 있는 모델을 쓴다. */
        fun load(context: Context, store: ResourceStore): ToxicClassifier? = fromStore(store) ?: fromAssets(context)
    }
}

/**
 * 앱이 켜진 뒤 백그라운드에서 모델을 한 번 읽어 두고, 글·댓글 검사에 쓴다.
 * 아직 읽는 중이거나 모델이 없으면 "문제없음"을 돌려주므로, 사전 검사와 서버 검사가 그대로 막아 준다.
 */
class ToxicTextCheck(private val context: Context, private val store: ResourceStore) {
    private val lock = Any()
    private var classifier: ToxicClassifier? = null
    @Volatile private var started = false

    fun warmUp() {
        if (started) return
        started = true
        load()
    }

    /** 새 모델이 설치된 뒤 다시 읽는다. 읽는 동안에는 이전 모델로 계속 검사한다. */
    fun reload() = load()

    private fun load() {
        Thread({
            val fresh = ToxicClassifier.load(context.applicationContext, store)
            synchronized(lock) {
                val old = classifier
                classifier = fresh
                runCatching { old?.close() }
            }
        }, "toxic-model-load").start()
    }

    fun isToxic(text: String): Boolean = synchronized(lock) { runCatching { classifier?.isToxic(text) == true }.getOrDefault(false) }
}
