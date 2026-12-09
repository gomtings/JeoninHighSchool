package com.jeoninhighschool.vstyle.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * MobileCLIP-S2 이미지 인코더로 옷 이미지의 임베딩을 만들고, 미리 계산해 둔 태그 임베딩(clip_tag_embeddings.json)과의
 * 코사인 유사도로 스타일 태그(패턴, 소재, 스타일)를 붙인다. 텍스트 인코더는 앱에 포함하지 않는다.
 *
 * - 입력:  pixel_values [1, 3, 256, 256] float32, RGB, 0~1 (별도 정규화 없음)
 * - 출력:  image_embeds [1, 512]
 * 태그 후보를 바꾸려면 tools/clip/generate_tag_embeddings.py 로 JSON을 다시 만든다.
 */
class ClipTagger(private val resources: ClipResources) {

    class Result(val tags: List<String>, val embedding: FloatArray, val color: ClipColor? = null)

    /** 옷 세부 종류(예: "반팔 상의 / 티셔츠"). 검출기는 상의/하의만 알려 주므로 CLIP이 오려 낸 옷을 보고 붙인다. */
    class Subtype(val label: String, val season: String)

    /** 오려 낸 옷 박스 하나를 CLIP으로 본 결과. [notClothing]은 일반 물체/가구일 확률, [subtype]은 확신할 때만 있다. */
    class GarmentCheck(val notClothing: Float?, val subtype: Subtype?, val recategory: String? = null)

    private class SubtypeEntry(val subtype: Subtype, val embedding: FloatArray)

    private class TagGroup(val labels: List<String>, val embeddings: List<FloatArray>)

    /** 색 후보. 임베딩 파일에 "colors"가 없으면(예전 파일) 비어 있고, 색 판단은 픽셀만 쓴다. */
    private class ColorSet(val labels: List<String>, val embeddings: List<FloatArray>)

    /**
     * 신발/가방/모자 후보. [none]이 true이면 "아무것도 아님" 후보(방, 바닥, 옷 등)다.
     * [isObject]는 그중에서도 옷이 아닌 일반 물체/자연 사진(동물, 병, 자동차 등) 후보다.
     * [isFurniture]는 의자/탁자 후보다. 프레임 전체의 물체 거르기에는 쓰지 않고, 옷 박스 하나를 볼 때만 물체와 함께 센다.
     */
    private class ItemType(
        val label: String,
        val category: String,
        val season: String,
        val none: Boolean,
        val isObject: Boolean,
        val isFurniture: Boolean,
        val embedding: FloatArray
    )

    companion object {
        private const val TAG = "ClipTagger"
        private const val FRAME_CROP_SIZE = 384
        private const val ZOOM_RATIO = 0.6f
        // Open Images 평가 세트(tools/eval)에서 훑은 값. 0.7에서 0.6으로 내리면 소품 분류가 75.3%에서 77.5%로 오르고
        // 옷이 없는 장면의 소품 오탐은 50장 중 1장(2%)이 생긴다. 0.5는 오탐이 4%라 여기서 멈췄다.
        // 같은 판정이 연속으로 나와야 인정하는 안정화(OnDeviceAiAnalyzer.ITEM_STABLE_FRAMES)가 따로 있어 일시적인 오판은 한 번 더 걸러진다.
        private const val ITEM_MIN_PROBABILITY = 0.6f
        private const val INPUT_SIZE = 256
        private const val LOGIT_SCALE = 100f
        // 그룹 안에서 1등 태그의 softmax 확률이 이 값 이상일 때만 태그로 붙인다 (애매하면 붙이지 않는다)
        private const val MIN_PROBABILITY = 0.5f
        // 세부 종류는 이 확률 이상일 때만 쓴다. 평가(Open Images 하의 86개, Fashionpedia 상의 소매 138개)에서
        // 0.7 이상이면 하의 93%에 적용되어 90%, 소매 91%에 적용되어 96%가 맞았다. 그보다 낮으면 "상의"/"하의"만 쓴다.
        const val SUBTYPE_MIN_PROBABILITY = 0.7f
        // 검출기 카테고리 -> 임베딩 파일의 세부 종류 묶음 이름
        private val SUBTYPE_GROUPS = mapOf("상의" to "top", "하의" to "bottom")
        // 검출기가 원피스/아우터로 찾은 박스는 CLIP이 원피스 vs 아우터 둘만 비교해 한쪽을 이 확률 이상으로 확신할 때만 뒤집는다.
        // Open Images 시험 세트(tools/eval, dress_outer_clip_eval.py --app)에서 원피스/아우터 232개의 구분이 검출기 92% -> 94.4%였다
        // (뒤집은 7개 중 6개가 맞음). 코트형 원피스처럼 정답도 애매한 경우가 있어 확신할 때만 쓴다.
        const val DRESS_OUTER_MIN_PROBABILITY = 0.7f
        private const val CATEGORY_DRESS = "원피스"
        private const val CATEGORY_OUTER = "아우터"

        fun embeddingToBytes(embedding: FloatArray): ByteArray {
            val buffer = ByteBuffer.allocate(embedding.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            embedding.forEach { buffer.putFloat(it) }
            return buffer.array()
        }

        fun embeddingFromBytes(bytes: ByteArray): FloatArray {
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            return FloatArray(bytes.size / 4) { buffer.getFloat() }
        }
    }

    private val env: OrtEnvironment = OrtRuntime.environment
    private val mutex = Mutex()
    @Volatile private var tagGroupsCache: List<TagGroup>? = null
    @Volatile private var itemTypesCache: List<ItemType>? = null
    @Volatile private var colorSetCache: ColorSet? = null
    private val colorSet: ColorSet get() = colorSetCache ?: loadColorSet().also { colorSetCache = it }
    private val tagGroups: List<TagGroup> get() = tagGroupsCache ?: loadTagGroups().also { tagGroupsCache = it }
    private val itemTypes: List<ItemType> get() = itemTypesCache ?: loadItemTypes().also { itemTypesCache = it }
    /** [dress]는 예전 임베딩 파일에 없을 수 있다. 없으면 원피스/아우터 재판정은 건너뛴다. */
    private class GarmentSet(val outer: FloatArray, val top: FloatArray, val dress: FloatArray?)
    @Volatile private var garmentSetCache: GarmentSet? = null
    @Volatile private var garmentSetLoaded = false
    @Volatile private var subtypesCache: Map<String, List<SubtypeEntry>>? = null
    private val subtypes: Map<String, List<SubtypeEntry>> get() = subtypesCache ?: loadSubtypes().also { subtypesCache = it }
    private val garmentSet: GarmentSet?
        get() {
            if (!garmentSetLoaded) {
                garmentSetCache = loadGarmentSet()
                garmentSetLoaded = true
            }
            return garmentSetCache
        }
    private val sessionLock = Any()
    private var residentSession: OrtSession? = null

    /**
     * 누끼 이미지(투명 배경 정사각형)를 분석한다. 모델이 클 때(약 72MB)의 상주 메모리를 아끼려고
     * 세션은 호출할 때만 만들고 끝나면 닫는다. 실패하면 null.
     */
    suspend fun analyze(cutout: Bitmap): Result? = withContext(Dispatchers.Default) {
        // 모델을 아직 받지 못했다면 태그 없이 넘어간다 (옷 인식 자체는 영향이 없다)
        if (!resources.isReady()) return@withContext null
        mutex.withLock {
            try {
                val embedding = embed(toInput(cutout))
                Result(selectTags(embedding), embedding, guessColor(embedding))
            } catch (e: Throwable) {
                Log.e(TAG, "CLIP 분석 실패", e)
                null
            }
        }
    }

    private fun embed(input: FloatArray): FloatArray = synchronized(sessionLock) {
        val resident = residentSession
        if (resident != null) return@synchronized runModel(resident, input)
        createSession().use { runModel(it, input) }
    }

    /** 카메라 화면이 열려 있는 동안 계속 쓰는 세션. 처음 부를 때 만들고 [release]까지 유지한다. */
    private fun embedResident(input: FloatArray): FloatArray = synchronized(sessionLock) {
        val session = residentSession ?: createSession().also { residentSession = it }
        runModel(session, input)
    }

    /**
     * 실물 옷 찾기 화면에서 카메라가 오려 낸 옷 조각([cutout])의 상주 CLIP 임베딩을 구한다.
     * 모델이 아직 없거나 실패하면 null.
     */
    fun embedCutout(cutout: Bitmap): FloatArray? {
        if (!resources.isReady()) return null
        return try {
            embedResident(toInput(cutout))
        } catch (e: Throwable) {
            Log.e(TAG, "옷 조각 임베딩 실패", e)
            null
        }
    }

    private fun createSession(): OrtSession {
        val modelFile = resources.modelFile
        return OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(4)
            env.createSession(modelFile.absolutePath, options)
        }
    }

    private fun runModel(session: OrtSession, input: FloatArray): FloatArray {
        val shape = longArrayOf(1, 3, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
            session.run(mapOf("pixel_values" to tensor)).use { outputs ->
                @Suppress("UNCHECKED_CAST")
                normalize((outputs[0].value as Array<FloatArray>)[0])
            }
        }
    }

    /**
     * 서버에서 새 CLIP 리소스를 설치한 뒤 부른다. 모델 세션과 읽어 둔 임베딩을 버려서, 다음 사용부터 새 묶음을 함께 읽는다.
     * (모델과 임베딩이 서로 다른 버전으로 섞이지 않게 한다)
     */
    fun reload() {
        release()
        tagGroupsCache = null
        itemTypesCache = null
        colorSetCache = null
        garmentSetCache = null
        garmentSetLoaded = false
        subtypesCache = null
    }

    /** 상주 세션을 닫아 메모리를 돌려준다. 카메라 화면을 떠날 때 부른다. */
    fun release() {
        synchronized(sessionLock) {
            residentSession?.close()
            residentSession = null
        }
    }

    /** 품목 이름 -> 카테고리 (예: "운동화" -> "신발"). Gemma의 답을 CLIP의 분류와 대조할 때 쓴다. */
    fun itemCategories(): Map<String, String> =
        if (!resources.isReady()) emptyMap() else itemTypes.filter { !it.none }.associate { it.label to it.category }

    /**
     * 카메라 프레임에서 신발/가방/모자를 찾는다. 옷이 보이지 않을 때 YOLO 대신 쓴다.
     * "아무것도 아님" 후보가 가장 가깝거나 확률이 [ITEM_MIN_PROBABILITY] 미만이면 [FrameVerdict.guess]가 null이다.
     * 판정과 별개로, 프레임이 옷이 아닌 일반 물체 사진일 확률을 함께 돌려줘서 YOLO의 옷 오탐을 거르는 데 쓴다.
     * 분석 스레드에서 부르는 동기 함수이고, 상주 세션을 쓰므로 처음 한 번은 모델을 읽느라 느리다. 실패하면 null.
     */
    fun classifyFrame(frame: Bitmap, rotationDegrees: Int): FrameVerdict? {
        if (!resources.isReady()) return null
        return try {
            val wide = centerCrop(frame, rotationDegrees)
            // 안경/시계/목걸이처럼 작은 물건은 넓은 장면에서는 묻히므로, 가운데를 확대한 장면도 함께 보고 더 확신하는 쪽을 쓴다
            val tight = zoomCenter(wide)
            val wideView = scoreItems(embedResident(toInput(wide)))
            val tightView = scoreItems(embedResident(toInput(tight)))
            val objectProbability = max(wideView.objectProbability, tightView.objectProbability)
            val useTight = tightView.probability > wideView.probability
            val view = if (useTight) tightView else wideView
            val crop = if (useTight) tight else wide
            (if (useTight) wide else tight).recycle()
            val embedding = view.embedding
            val probability = view.probability
            val best = itemTypes[view.index]

            if (best.none || probability < ITEM_MIN_PROBABILITY) {
                crop.recycle()
                return FrameVerdict(null, objectProbability)
            }
            val color = GarmentColor.dominantCenter(crop)
            FrameVerdict(
                ItemGuess(
                    label = best.label,
                    category = best.category,
                    season = best.season,
                    confidence = probability,
                    colorTag = color.tag,
                    colorDetail = color.detail,
                    embedding = embedding,
                    image = crop
                ),
                objectProbability
            )
        } catch (e: Throwable) {
            Log.e(TAG, "품목 분류 실패", e)
            null
        }
    }

    private class ItemScore(val embedding: FloatArray, val index: Int, val probability: Float, val objectProbability: Float)

    private fun scoreItems(embedding: FloatArray): ItemScore {
        val logits = FloatArray(itemTypes.size) { LOGIT_SCALE * dot(embedding, itemTypes[it].embedding) }
        val maxLogit = logits.max()
        val exps = FloatArray(logits.size) { exp(logits[it] - maxLogit) }
        val sum = exps.sum()
        val bestIndex = exps.indices.maxBy { exps[it] }
        val objectSum = exps.indices.filter { itemTypes[it].isObject }.sumOf { exps[it].toDouble() }.toFloat()
        return ItemScore(embedding, bestIndex, exps[bestIndex] / sum, objectSum / sum)
    }

    /** 가운데 [ZOOM_RATIO] 만큼만 잘라 원래 크기로 확대한다. */
    private fun zoomCenter(crop: Bitmap): Bitmap {
        val side = (crop.width * ZOOM_RATIO).toInt()
        val offset = (crop.width - side) / 2
        val cut = Bitmap.createBitmap(crop, offset, offset, side, side)
        return Bitmap.createScaledBitmap(cut, FRAME_CROP_SIZE, FRAME_CROP_SIZE, true).also {
            if (cut !== it) cut.recycle()
        }
    }

    /**
     * 잘라 낸 옷 이미지가 아우터(재킷/코트) 쪽일 확률. 상의(셔츠/니트)와 비교한 것이라 0.5 근처는 애매하다는 뜻이다.
     * 임베딩 파일에 옷 종류(garments)가 없는 예전 파일이거나 실패하면 null이라 호출한 쪽이 YOLO의 판정을 그대로 쓴다.
     * 분석 스레드에서 부르는 동기 함수이고, [classifyFrame]과 같은 상주 세션을 쓴다.
     */
    fun outerwearProbability(crop: Bitmap): Float? {
        if (!resources.isReady()) return null
        return try {
            val garments = garmentSet ?: return null
            val embedding = embedResident(toInput(crop))
            val outer = LOGIT_SCALE * dot(embedding, garments.outer)
            val top = LOGIT_SCALE * dot(embedding, garments.top)
            val maxLogit = max(outer, top)
            val outerExp = exp(outer - maxLogit)
            outerExp / (outerExp + exp(top - maxLogit))
        } catch (e: Throwable) {
            Log.e(TAG, "옷 종류 재판정 실패", e)
            null
        }
    }

    /**
     * 검출기가 찾은 옷 박스를 오려 낸 이미지([cutout])를 CLIP으로 한 번만 임베딩해서 두 가지를 본다.
     *  1. 일반 물체나 가구일 확률: 높으면 검출기의 오탐이다 (예: 의자를 하의로 착각). 일반 물체 후보와 의자/탁자 후보에 몰린 확률의 합이다.
     *  2. 세부 종류: [category]가 "상의"이면 반팔/긴팔, "하의"이면 반바지/바지/스커트. [SUBTYPE_MIN_PROBABILITY] 이상일 때만 돌려준다.
     * 임베딩 파일이 예전 것(가구 표시나 세부 종류가 없음)이면 해당 값만 null이다. 전부 없거나 실패하면 null.
     * 분석 스레드에서 부르는 동기 함수이고, [classifyFrame]과 같은 상주 세션을 쓴다.
     */
    fun checkGarment(cutout: Bitmap, category: String): GarmentCheck? {
        if (!resources.isReady()) return null
        return try {
            val types = itemTypes
            val entries = SUBTYPE_GROUPS[category]?.let { subtypes[it] }.orEmpty()
            val hasFurniture = types.any { it.isFurniture }
            val dress = if (category == CATEGORY_DRESS || category == CATEGORY_OUTER) garmentSet?.dress else null
            if (!hasFurniture && entries.isEmpty() && dress == null) return null
            val embedding = embedResident(toInput(cutout))
            val recategory = dress?.let { dressVsOuter(embedding, it, category) }

            val notClothing = if (hasFurniture) {
                val probabilities = softmax(FloatArray(types.size) { LOGIT_SCALE * dot(embedding, types[it].embedding) })
                probabilities.indices.filter { types[it].isObject || types[it].isFurniture }.sumOf { probabilities[it].toDouble() }.toFloat()
            } else {
                null
            }
            val subtype = if (entries.size >= 2) {
                val probabilities = softmax(FloatArray(entries.size) { LOGIT_SCALE * dot(embedding, entries[it].embedding) })
                val best = probabilities.indices.maxBy { probabilities[it] }
                entries[best].subtype.takeIf { probabilities[best] >= SUBTYPE_MIN_PROBABILITY }
            } else {
                null
            }
            GarmentCheck(notClothing, subtype, recategory)
        } catch (e: Throwable) {
            Log.e(TAG, "옷 박스 확인 실패", e)
            null
        }
    }

    /** 검출기의 [category](원피스 또는 아우터)를 CLIP이 원피스 vs 아우터로 다시 보고, 반대편을 확신하면 그 카테고리를, 아니면 null을 돌려준다. */
    private fun dressVsOuter(embedding: FloatArray, dress: FloatArray, category: String): String? {
        val garments = garmentSet ?: return null
        val p = softmax(floatArrayOf(LOGIT_SCALE * dot(embedding, dress), LOGIT_SCALE * dot(embedding, garments.outer)))
        return when {
            category == CATEGORY_OUTER && p[0] >= DRESS_OUTER_MIN_PROBABILITY -> CATEGORY_DRESS
            category == CATEGORY_DRESS && p[1] >= DRESS_OUTER_MIN_PROBABILITY -> CATEGORY_OUTER
            else -> null
        }
    }

    private fun softmax(logits: FloatArray): FloatArray {
        val maxLogit = logits.max()
        val exps = FloatArray(logits.size) { exp(logits[it] - maxLogit) }
        val sum = exps.sum()
        return FloatArray(exps.size) { exps[it] / sum }
    }

    /**
     * 커뮤니티에 올릴 사진의 임베딩을 만든다. 사진 전체를 정사각형에 맞춘 것과 가운데를 자른 것, 두 장면을 돌려준다
     * (가장자리에만 있는 내용도 놓치지 않으려고 두 번 본다). CLIP 리소스가 없거나 실패하면 null.
     */
    suspend fun embedPhoto(photo: Bitmap): List<FloatArray>? = withContext(Dispatchers.Default) {
        if (!resources.isReady()) return@withContext null
        mutex.withLock {
            try {
                val crop = centerCrop(photo, 0)
                try {
                    val inputs = listOf(toInput(photo), toInput(crop))
                    synchronized(sessionLock) {
                        val resident = residentSession
                        if (resident != null) inputs.map { runModel(resident, it) }
                        else createSession().use { session -> inputs.map { runModel(session, it) } }
                    }
                } finally {
                    crop.recycle()
                }
            } catch (e: Throwable) {
                Log.e(TAG, "사진 임베딩 실패", e)
                null
            }
        }
    }

    /** 회전을 바로잡고 가운데를 정사각형으로 잘라 낸다. (옷장에 저장할 사진이 된다) */
    private fun centerCrop(frame: Bitmap, rotationDegrees: Int): Bitmap {
        val rotatedWidth = if (rotationDegrees % 180 == 0) frame.width else frame.height
        val rotatedHeight = if (rotationDegrees % 180 == 0) frame.height else frame.width
        val scale = max(FRAME_CROP_SIZE / rotatedWidth.toFloat(), FRAME_CROP_SIZE / rotatedHeight.toFloat())
        val matrix = Matrix().apply {
            setTranslate(-frame.width / 2f, -frame.height / 2f)
            postRotate(rotationDegrees.toFloat())
            postScale(scale, scale)
            postTranslate(FRAME_CROP_SIZE / 2f, FRAME_CROP_SIZE / 2f)
        }
        val crop = Bitmap.createBitmap(FRAME_CROP_SIZE, FRAME_CROP_SIZE, Bitmap.Config.ARGB_8888)
        Canvas(crop).drawBitmap(frame, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        return crop
    }

    /** 투명 배경을 흰색으로 합성하고 256x256으로 맞춘 뒤 CHW float(0~1)로 변환한다. */
    private fun toInput(cutout: Bitmap): FloatArray {
        val scaled = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(scaled)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(cutout, null, Rect(0, 0, INPUT_SIZE, INPUT_SIZE), Paint(Paint.FILTER_BITMAP_FLAG))

        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        scaled.recycle()

        val plane = INPUT_SIZE * INPUT_SIZE
        val input = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val p = pixels[i]
            input[i] = ((p shr 16) and 0xFF) / 255f
            input[plane + i] = ((p shr 8) and 0xFF) / 255f
            input[2 * plane + i] = (p and 0xFF) / 255f
        }
        return input
    }

    private fun selectTags(embedding: FloatArray): List<String> {
        val selected = ArrayList<String>()
        for (group in tagGroups) {
            val logits = FloatArray(group.embeddings.size) { i ->
                LOGIT_SCALE * dot(embedding, group.embeddings[i])
            }
            val maxLogit = logits.max()
            val exps = FloatArray(logits.size) { exp(logits[it] - maxLogit) }
            val sum = exps.sum()
            val best = exps.indices.maxBy { exps[it] }
            if (exps[best] / sum >= MIN_PROBABILITY) selected += group.labels[best]
        }
        return selected
    }

    /** 옷 이미지 임베딩과 색 단어 임베딩의 유사도로 색을 고른다. 색 후보가 없으면 null. */
    private fun guessColor(embedding: FloatArray): ClipColor? {
        val colors = colorSet
        if (colors.labels.isEmpty()) return null
        val logits = FloatArray(colors.embeddings.size) { LOGIT_SCALE * dot(embedding, colors.embeddings[it]) }
        val maxLogit = logits.max()
        val exps = FloatArray(logits.size) { exp(logits[it] - maxLogit) }
        val sum = exps.sum()
        // 퍼플/핑크처럼 같은 큰 분류로 묶이는 후보는 확률을 합쳐서 본다 (확률이 나뉘어 확신이 낮아 보이는 것을 막는다)
        val byCoarse = HashMap<String, Float>()
        for (i in exps.indices) {
            val coarse = ColorFusion.coarseFor(colors.labels[i])
            byCoarse[coarse] = (byCoarse[coarse] ?: 0f) + exps[i] / sum
        }
        val coarse = byCoarse.maxBy { it.value }.key
        val label = exps.indices.filter { ColorFusion.coarseFor(colors.labels[it]) == coarse }.maxBy { exps[it] }.let { colors.labels[it] }
        return ClipColor(label, coarse, byCoarse.getValue(coarse))
    }

    private fun loadColorSet(): ColorSet {
        val entries = JSONObject(resources.tagFile.readText(Charsets.UTF_8)).optJSONArray("colors")
            ?: return ColorSet(emptyList(), emptyList())
        val labels = ArrayList<String>()
        val embeddings = ArrayList<FloatArray>()
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            val values = entry.getJSONArray("embedding")
            labels += entry.getString("label")
            embeddings += normalize(FloatArray(values.length()) { values.getDouble(it).toFloat() })
        }
        return ColorSet(labels, embeddings)
    }

    private fun loadTagGroups(): List<TagGroup> {
        val root = JSONObject(resources.tagFile.readText(Charsets.UTF_8))
        val groups = root.getJSONObject("groups")
        return groups.keys().asSequence().map { name ->
            val entries = groups.getJSONArray(name)
            val labels = ArrayList<String>()
            val embeddings = ArrayList<FloatArray>()
            for (i in 0 until entries.length()) {
                val entry = entries.getJSONObject(i)
                val values = entry.getJSONArray("embedding")
                labels += entry.getString("label")
                embeddings += normalize(FloatArray(values.length()) { values.getDouble(it).toFloat() })
            }
            TagGroup(labels, embeddings)
        }.toList()
    }

    /** 옷 종류 재판정용 임베딩. 예전 임베딩 파일에는 없어서 null일 수 있다. */
    private fun loadGarmentSet(): GarmentSet? {
        val garments = JSONObject(resources.itemFile.readText(Charsets.UTF_8)).optJSONObject("garments") ?: return null
        fun read(name: String): FloatArray? {
            val values = garments.optJSONArray(name) ?: return null
            return normalize(FloatArray(values.length()) { values.getDouble(it).toFloat() })
        }
        return GarmentSet(read("outer") ?: return null, read("top") ?: return null, read("dress"))
    }

    /** 옷 세부 종류 임베딩. 예전 임베딩 파일에는 없어서 비어 있을 수 있다. */
    private fun loadSubtypes(): Map<String, List<SubtypeEntry>> {
        val groups = JSONObject(resources.itemFile.readText(Charsets.UTF_8)).optJSONObject("subtypes") ?: return emptyMap()
        return groups.keys().asSequence().associateWith { name ->
            val entries = groups.getJSONArray(name)
            (0 until entries.length()).map { i ->
                val entry = entries.getJSONObject(i)
                val values = entry.getJSONArray("embedding")
                SubtypeEntry(
                    Subtype(entry.getString("label"), entry.getString("season")),
                    normalize(FloatArray(values.length()) { values.getDouble(it).toFloat() })
                )
            }
        }
    }

    private fun loadItemTypes(): List<ItemType> {
        val root = JSONObject(resources.itemFile.readText(Charsets.UTF_8))
        val entries = root.getJSONArray("items")
        return (0 until entries.length()).map { i ->
            val entry = entries.getJSONObject(i)
            val values = entry.getJSONArray("embedding")
            ItemType(
                label = entry.getString("label"),
                category = entry.getString("category"),
                season = entry.getString("season"),
                none = entry.getBoolean("none"),
                isObject = entry.optBoolean("object", false),
                isFurniture = entry.optBoolean("furniture", false),
                embedding = normalize(FloatArray(values.length()) { values.getDouble(it).toFloat() })
            )
        }
    }

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var sum = 0f
        for (i in a.indices) sum += a[i] * b[i]
        return sum
    }

    private fun normalize(v: FloatArray): FloatArray {
        var sum = 0f
        for (x in v) sum += x * x
        val norm = sqrt(sum)
        return if (norm == 0f) v else FloatArray(v.size) { v[it] / norm }
    }
}
