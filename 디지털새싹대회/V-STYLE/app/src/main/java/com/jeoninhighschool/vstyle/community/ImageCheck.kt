package com.jeoninhighschool.vstyle.community

import android.content.Context
import com.jeoninhighschool.vstyle.ai.ResourceManifest
import com.jeoninhighschool.vstyle.ai.ResourceStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.exp
import kotlin.math.sqrt

enum class PhotoVerdict {
    /** 올려도 된다 */
    OK,
    /** 코디 사진이 아닌 것 같다. 사용자가 확인하면 올릴 수 있다. */
    OFF_TOPIC,
    /** 올릴 수 없다 (선정적, 폭력) */
    BLOCKED
}

/** [reason]은 사용자에게 읽어 줄 이름("음식 사진")이다. 모를 때는 null. */
class PhotoCheck(val verdict: PhotoVerdict, val reason: String? = null) {
    companion object {
        val OK = PhotoCheck(PhotoVerdict.OK)
    }
}

/** 올리기 전에 기기에서 한 번에 얻는 사진 분석 결과: 화면 읽기용 설명과 검사 결과 */
class PhotoInspection(val alt: String?, val check: PhotoCheck) {
    companion object {
        /** 분석하지 못했을 때. 사용자를 막거나 번거롭게 하지 않고 설명 없이 올린다. */
        val UNKNOWN = PhotoInspection(null, PhotoCheck.OK)
    }
}

/**
 * 올리는 사진이 코디 사진인지, 올려도 되는 사진인지 판단한다 (CLIP 제로샷 분류).
 *
 * 앱에는 CLIP 이미지 인코더만 있어서, 사진 임베딩과 미리 계산해 둔 분류 문구 임베딩(image_check.json)의 유사도로 고른다.
 * 파일은 tools/clip/generate_image_check.py가 만든다. 임계값도 파일에 있어서 앱을 다시 배포하지 않고 서버에서 조정할 수 있다.
 *
 * 판정 순서:
 *  1. 위험 점수가 unsafe 임계값 이상이면 막는다. 임계값이 1을 넘으면 꺼진 것이다.
 *  2. 옷 인식이 옷을 찾았으면 통과한다. 옷 인식이 CLIP보다 정확하므로 이쪽을 믿는다.
 *  3. 옷을 못 찾았을 때만, 코디/비주제 분류 중 비주제 확률이 offTopic 임계값 이상이면 "주제 아님"으로 본다. 애매하면 통과시킨다.
 *  4. CLIP이 없어서 판단할 근거가 없고 옷도 못 찾았으면 "주제 아님"(확인 후 올리기)으로 본다.
 */
class ImageCheckModel(
    private val unsafeThreshold: Float,
    private val offTopicThreshold: Float,
    private val classes: List<Class>
) {
    enum class Kind { ONTOPIC, OFFTOPIC, UNSAFE }

    class Class(val id: String, val kind: Kind, val label: String, val embedding: FloatArray)

    private val topicClasses = classes.filter { it.kind != Kind.UNSAFE }

    /**
     * [views]는 사진의 임베딩들이다 (전체를 맞춘 것, 가운데를 자른 것). 위험 점수는 어느 쪽이든 높으면 높게 본다.
     * CLIP을 쓸 수 없어서 임베딩이 없으면 null.
     */
    fun decide(views: List<FloatArray>?, hasClothes: Boolean): PhotoCheck {
        if (views.isNullOrEmpty()) {
            return if (hasClothes) PhotoCheck.OK else PhotoCheck(PhotoVerdict.OFF_TOPIC)
        }

        val unsafe = views.map { unsafeScore(it) }.maxBy { it.first }
        if (unsafe.first >= unsafeThreshold) return PhotoCheck(PhotoVerdict.BLOCKED, unsafe.second)

        if (hasClothes) return PhotoCheck.OK

        val probabilities = topicProbabilities(views.first())
        var offTopic = 0f
        var best: Class? = null
        var bestProbability = 0f
        topicClasses.forEachIndexed { i, cls ->
            if (cls.kind == Kind.OFFTOPIC) {
                offTopic += probabilities[i]
                if (probabilities[i] > bestProbability) { bestProbability = probabilities[i]; best = cls }
            }
        }
        return if (offTopic >= offTopicThreshold) PhotoCheck(PhotoVerdict.OFF_TOPIC, best?.label) else PhotoCheck.OK
    }

    /** 코디/비주제 분류끼리만 softmax를 계산한다. 위험 분류가 섞이면 "그 밖의 것"을 끌어당겨 비주제 점수가 낮아진다. */
    private fun topicProbabilities(embedding: FloatArray): FloatArray = softmax(topicClasses, embedding)

    /** 전체 분류로 softmax를 계산해 위험 분류의 확률 합과, 가장 높은 위험 분류의 이름을 돌려준다 */
    private fun unsafeScore(embedding: FloatArray): Pair<Float, String?> {
        val probabilities = softmax(classes, embedding)
        var sum = 0f
        var best: Class? = null
        var bestProbability = 0f
        classes.forEachIndexed { i, cls ->
            if (cls.kind == Kind.UNSAFE) {
                sum += probabilities[i]
                if (probabilities[i] > bestProbability) { bestProbability = probabilities[i]; best = cls }
            }
        }
        return sum to best?.label
    }

    private fun softmax(list: List<Class>, embedding: FloatArray): FloatArray {
        val logits = FloatArray(list.size) { LOGIT_SCALE * dot(embedding, list[it].embedding) }
        val max = logits.max()
        val exps = FloatArray(logits.size) { exp(logits[it] - max) }
        val total = exps.sum()
        return FloatArray(exps.size) { exps[it] / total }
    }

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var sum = 0f
        for (i in a.indices) sum += a[i] * b[i]
        return sum
    }

    companion object {
        private const val LOGIT_SCALE = 100f

        /**
         * 서버에서 받은 파일을 설치하기 전에 검사한다. 읽을 수 없거나 판단할 수 없는 파일이면 이유를, 통과하면 null.
         * 잘못된 파일을 설치하면 정상 사진이 막히거나 아무것도 걸러지지 않으므로 엄격하게 본다.
         */
        fun problemWith(json: String): String? = try {
            val model = fromJson(json)
            val kinds = model.classes.map { it.kind }.toSet()
            when {
                Kind.ONTOPIC !in kinds -> "코디 분류가 없어요"
                Kind.OFFTOPIC !in kinds -> "비주제 분류가 없어요"
                model.classes.map { it.embedding.size }.toSet().size != 1 -> "임베딩 길이가 서로 달라요"
                model.classes.first().embedding.size < 4 -> "임베딩이 너무 짧아요"
                model.offTopicThreshold !in 0f..1f -> "offTopic 임계값은 0~1 사이여야 해요"
                model.unsafeThreshold < 0f -> "unsafe 임계값이 올바르지 않아요"
                else -> null
            }
        } catch (e: Exception) {
            "읽지 못했어요: ${e.message}"
        }

        fun fromJson(json: String): ImageCheckModel {
            val root = Json.parseToJsonElement(json).jsonObject
            val thresholds: JsonObject = root.getValue("thresholds").jsonObject
            val classes = root.getValue("classes").jsonArray.map { element ->
                val o = element.jsonObject
                Class(
                    id = o.getValue("id").jsonPrimitive.content,
                    kind = when (o.getValue("kind").jsonPrimitive.content) {
                        "ontopic" -> Kind.ONTOPIC
                        "offtopic" -> Kind.OFFTOPIC
                        "unsafe" -> Kind.UNSAFE
                        else -> error("알 수 없는 분류 종류")
                    },
                    label = o.getValue("label").jsonPrimitive.content,
                    embedding = normalize(o.getValue("embedding").jsonArray.map { it.jsonPrimitive.float }.toFloatArray())
                )
            }
            return ImageCheckModel(
                unsafeThreshold = thresholds.getValue("unsafe").jsonPrimitive.float,
                offTopicThreshold = thresholds.getValue("offTopic").jsonPrimitive.float,
                classes = classes
            )
        }

        private fun normalize(v: FloatArray): FloatArray {
            var sum = 0f
            for (x in v) sum += x * x
            val norm = sqrt(sum).takeIf { it > 0f } ?: return v
            return FloatArray(v.size) { v[it] / norm }
        }

        /** 앱에 들어 있는 기본 파일을 읽는다. 읽지 못하면 null이라 사진 검사를 건너뛴다 (사용자를 막지 않는다). */
        fun fromAssets(context: Context): ImageCheckModel? = runCatching {
            fromJson(context.assets.open("image_check.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
        }.getOrNull()
    }
}

/**
 * 지금 쓸 사진 검사 파일을 가져온다. 서버에서 받아 설치해 둔 최신본이 있으면 그것을, 없거나 쓸 수 없으면 앱에 내장된 파일을 쓴다.
 * 받는 것은 ResourceUpdater가 하고(설치 전에 [ImageCheckModel.problemWith]로 검사), 새로 설치되면 [reload]를 불러 다시 읽게 한다.
 */
class ImageCheckRepository(private val context: Context, private val store: ResourceStore) {
    private val lock = Any()
    private var cached: ImageCheckModel? = null
    private var loaded = false

    fun current(): ImageCheckModel? = synchronized(lock) {
        if (!loaded) { cached = load(); loaded = true }
        cached
    }

    fun reload() = synchronized(lock) { loaded = false }

    private fun load(): ImageCheckModel? {
        store.file(ResourceManifest.IMAGE_CHECK, ResourceManifest.IMAGE_CHECK_FILE)?.let { file ->
            val text = file.readText(Charsets.UTF_8)
            if (ImageCheckModel.problemWith(text) == null) return ImageCheckModel.fromJson(text)
        }
        return ImageCheckModel.fromAssets(context)
    }
}
