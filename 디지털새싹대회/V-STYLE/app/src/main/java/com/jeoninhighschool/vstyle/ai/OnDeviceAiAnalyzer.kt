package com.jeoninhighschool.vstyle.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.jeoninhighschool.vstyle.BuildConfig
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * D-FINE-N 박스 검출기(dfine_n_fashion_v3.onnx)를 ONNX Runtime으로 직접 추론한다. 출력 해석은 [DfineDecoder] 참고.
 *
 * - 옷 4종(상의/아우터/하의/원피스): 박스를 그대로 항목으로 쓴다. 박스 안쪽 가운데로 색을 구하고, 박스 영역을 오려 썸네일로 쓴다.
 *   이 모델은 마스크를 내지 않아서 썸네일에 배경이 섞인다. 누끼는 MobileSAM으로 따로 붙일 예정이다.
 * - 소품(신발/가방/모자/안경/시계/벨트/목걸이/스카프/장갑): 박스는 위치만 알려 주고, 무엇인지는 박스 주변을 잘라 CLIP이 가린다.
 */
class OnDeviceAiAnalyzer(
    context: Context,
    // 서버에서 받아 설치해 둔 옷 인식 모델. 없거나 읽지 못하면 앱에 내장된 모델을 쓴다.
    private val detectorModel: File? = null,
    // 신발/가방/모자 같은 소품을 CLIP으로 가리는 분류기 (프레임, 회전 각도). 소품 박스 주변을 잘라 넣거나, 옷도 소품 박스도 없을 때는 프레임 전체를 넣는다
    private val itemClassifier: ((Bitmap, Int) -> FrameVerdict?)? = null,
    // 오려 낸 옷 박스(이미지, 카테고리)를 CLIP으로 확인한다. 옷이 아닌 물체/가구면 검출기의 오탐으로 버리고(의자를 하의로 착각한 경우),
    // 세부 종류(반팔/긴팔, 반바지/바지/스커트)를 알면 이름에 붙인다. 모르면 null (그대로 둔다)
    private val garmentChecker: ((Bitmap, String) -> ClipTagger.GarmentCheck?)? = null,
    private val onResultListener: (AiAnalysisResult) -> Unit
) : ImageAnalysis.Analyzer {

    private companion object {
        const val TAG = "OnDeviceAiAnalyzer"
        const val MODEL_ASSET = "dfine_n_fashion_v3.onnx"
        const val INPUT_SIZE = 416
        const val OBJECT_VETO = 0.9f  // CLIP이 일반 물체 사진이라고 이 확률 이상 확신하면 옷 검출을 버린다
        const val ANALYSIS_INTERVAL_MS = 280L
        /** 촬영 안내용 밝기·선명도를 잴 때 프레임을 줄이는 긴 변(픽셀). 작을수록 가볍다 */
        const val FRAME_SAMPLE_SIDE = 160f
        const val MIN_CUTOUT_SIZE = 8
        const val CUTOUT_MAX_SIDE = 384
        const val BOX_ONLY_COVERAGE = 0.3f  // 마스크 없이 박스로 오린 썸네일의 품질 점수. 여러 프레임 중 대표를 고를 때 신뢰도에 더해진다
        const val ACCESSORY_CONTEXT = 1.6f  // 소품 박스의 몇 배 영역을 CLIP에 보여 줄지 (주변 맥락을 함께 본다)
        const val ACCESSORY_MIN_REGION = 64f
        const val ITEM_CHECK_INTERVAL_MS = 1000L  // 품목 분류는 무거우므로 1초에 한 번만
        const val RAW_LOG_INTERVAL_MS = 1000L     // 디버그 로그는 1초에 한 번만
        const val BOX_CHECK_INTERVAL_MS = 1000L   // 옷 박스 확인도 CLIP이라 카테고리마다 1초에 한 번만 하고 그 결과를 유지한다
        const val GUESS_HOLD_MS = 2500L           // CLIP이 일반 물체를 확신한 판정을 이 시간 동안 유지한다 (분류 주기 1초보다 길게)
        const val ITEM_STABLE_FRAMES = 3         // 같은 결과가 이만큼 연속으로 나와야 인정한다
        // 한 화면에서 CLIP으로 확인하는 소품 박스의 최대 수. Open Images 시험(tools/eval/pipeline_variants.py)에서 옷이 보여도 소품을
        // 최대 3개까지 함께 내면 (CLIP이 종류를 고르는 지금 방식 그대로) 재현율이 표본 A 68.0 -> 74.8%, 별도 표본 B 72.6 -> 82.7%, 빈 장면 오탐은 변화 없음(1/30, 1/70)이었다.
        const val MAX_ACCESSORIES = 3
        const val SEASON = "사계절"                // 모델이 소매 길이 같은 것은 구분하지 않아서 계절은 정하지 않는다
    }

    private var currentMode: AiAnalysisMode = AiAnalysisMode.FASHION_DETECTION

    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val env: OrtEnvironment = OrtRuntime.environment
    private val sessionHolder = lazy { createSession(context) }
    private val session: OrtSession? by sessionHolder
    private var closed = false

    private val inputBitmap = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
    private val inputCanvas = Canvas(inputBitmap)
    private val inputPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
    private val inputBuffer = FloatBuffer.allocate(3 * INPUT_SIZE * INPUT_SIZE)
    private val cropPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val detectionHistory = ArrayDeque<List<DetectedFashionItem>>()
    private var lastAnalyzedTimestamp = 0L
    private var lastItemCheckTimestamp = 0L
    private val guessHistory = ArrayDeque<String?>()
    private var lastRawLogAt = 0L
    private var objectSeenAt = 0L  // 마지막으로 CLIP이 일반 물체 사진이라고 확신한 시각
    private val boxCheckHeld = HashMap<String, Pair<ClipTagger.GarmentCheck?, Long>>()  // 카테고리 -> (확인 결과, 확인한 시각)
    private var itemCheckRan = false  // 이번 프레임에서 품목 확인(1초에 한 번)이 실제로 돌았는지
    private val extraStability = AccessoryStability<AccessoryHit>(ITEM_STABLE_FRAMES)  // 둘째 이후 소품의 안정화
    private var lastExtraHits: List<AccessoryHit> = emptyList()

    private fun createSession(context: Context): OrtSession? {
        val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }

        // 서버에서 받은 모델이 있으면 먼저 쓰고, 읽지 못하면 앱에 내장된 모델로 돌아간다
        detectorModel?.let { file ->
            try {
                return env.createSession(file.absolutePath, options).also {
                    Log.i(TAG, "서버에서 받은 옷 인식 모델을 씁니다: ${file.parentFile?.name}")
                }
            } catch (e: Throwable) {
                Log.w(TAG, "받아 둔 옷 인식 모델을 읽지 못해 내장 모델을 씁니다", e)
            }
        }
        return try {
            val modelBytes = context.assets.open(MODEL_ASSET).use { it.readBytes() }
            env.createSession(modelBytes, options)
        } catch (e: Throwable) {
            Log.e(TAG, "모델 로드 실패: $MODEL_ASSET", e)
            null
        }
    }

    fun setMode(mode: AiAnalysisMode) {
        currentMode = mode
    }

    override fun analyze(imageProxy: ImageProxy) {
        val now = System.currentTimeMillis()
        // 3~4 FPS로 제한해 발열을 막는다
        if (now - lastAnalyzedTimestamp < ANALYSIS_INTERVAL_MS) {
            imageProxy.close()
            return
        }
        lastAnalyzedTimestamp = now

        val result = try {
            val source = imageProxy.toBitmap()
            val rotation = imageProxy.imageInfo.rotationDegrees
            imageProxy.close()
            runDetection(source, rotation)
        } catch (e: Throwable) {
            imageProxy.close()
            Log.e(TAG, "분석 실패", e)
            AiAnalysisResult(mode = currentMode, isSuccess = false, errorMessage = e.localizedMessage)
        }

        // 기존 ML Kit 콜백과 동일하게 메인 스레드에서 결과를 전달한다 (PreviewView.bitmap 접근 때문)
        mainHandler.post { onResultListener(result) }
    }

    /** 앨범 사진 한 장을 분석한다. 카메라처럼 여러 프레임을 기다리지 않고 바로 결과를 돌려준다. */
    fun analyzeStill(source: Bitmap): AiAnalysisResult = try {
        runDetection(source, 0, still = true)
    } catch (e: Throwable) {
        Log.e(TAG, "사진 분석 실패", e)
        AiAnalysisResult(mode = currentMode, isSuccess = false, errorMessage = e.localizedMessage)
    }

    /** [accessories]는 점수가 높은 순으로 최대 [MAX_ACCESSORIES]개. 옷과 함께 보이는 소품도 낸다. */
    private class Scan(val clothing: List<DetectedFashionItem>, val accessories: List<DfineDecoder.Detection>) {
        val accessory: DfineDecoder.Detection? get() = accessories.firstOrNull()
    }

    /** 소품 박스 하나와 CLIP이 그 주변을 보고 고른 판정. */
    private class AccessoryHit(val guess: ItemGuess, val box: DfineDecoder.Detection)

    private fun runDetection(source: Bitmap, rotationDegrees: Int, still: Boolean = false): AiAnalysisResult {
        val startTime = System.currentTimeMillis()

        val rotatedW = if (rotationDegrees % 180 == 0) source.width else source.height
        val rotatedH = if (rotationDegrees % 180 == 0) source.height else source.width

        val scan = synchronized(lock) {
            val activeSession = session
            if (closed || activeSession == null) {
                return AiAnalysisResult(
                    mode = currentMode,
                    isSuccess = false,
                    errorMessage = "AI 모델을 불러오지 못했습니다."
                )
            }
            detect(activeSession, source, rotationDegrees, rotatedW, rotatedH)
        }

        val checkedItems = checkGarments(scan.clothing, still)
        val detectedItems = if (still) checkedItems else applyMultiFrameConsensus(checkedItems)
        val now = System.currentTimeMillis()

        // CLIP이 옷이 아닌 일반 물체 사진(동물, 병, 휴대폰 등)이라고 확신하면 옷 검출은 오탐으로 보고 버린다.
        // 분류는 1초에 한 번만 돌아서, 확신한 판정은 잠시 유지한다.
        // 소품 박스가 있고 옷이 없을 때는 박스 주변을 잘라 CLIP에게 무엇인지 묻는다. 박스가 없으면 프레임 전체로 묻는다.
        val stillVerdict = if (still) itemClassifier?.invoke(source, rotationDegrees) else null
        // 소품 박스가 있으면 옷이 보여도 그 소품을 CLIP이 가린다 (옷과 함께 내고, 주된 항목을 옷과 소품 중에서 고르려고)
        itemCheckRan = false
        val bestAccessory = scan.accessory
        val liveGuess = if (still) {
            null
        } else {
            guessItem(source, rotationDegrees, rotatedW, rotatedH, bestAccessory)
        }
        val accessoryGuess: ItemGuess? = when {
            bestAccessory == null -> null
            still -> classifyAccessory(source, rotationDegrees, rotatedW, rotatedH, bestAccessory)?.guess
            else -> liveGuess
        }
        // 점수가 가장 높은 소품 외에, 나머지 소품 박스(최대 2개)도 CLIP이 가린다
        val extraHits = extraAccessoryHits(source, rotationDegrees, rotatedW, rotatedH, scan.accessories.drop(1), still)
        val accessoryHits: List<AccessoryHit> = buildList {
            if (bestAccessory != null && accessoryGuess != null) add(AccessoryHit(accessoryGuess, bestAccessory))
            addAll(extraHits)
        }.distinctBy { it.guess.label }
        val objectScene = if (still) {
            (stillVerdict?.objectProbability ?: 0f) >= OBJECT_VETO
        } else {
            now - objectSeenAt < GUESS_HOLD_MS
        }
        val visibleItems = if (objectScene) emptyList() else detectedItems

        val itemGuess = if (visibleItems.isEmpty()) {
            if (!still) {
                liveGuess
            } else if (scan.accessory != null) {
                accessoryGuess
            } else {
                stillVerdict?.guess
            }
        } else {
            // 소품 후보가 없을 때만 안정화 기록을 지운다 (소품이 보이는 동안은 기록이 쌓여야 한다)
            if (accessoryGuess == null) guessHistory.clear()
            null
        }
        val mainItem = selectMainItem(visibleItems, accessoryHits, itemGuess, rotatedW, rotatedH)
        // 카메라 프레임의 촬영 상태(옷 주변의 선명도·밝기·반사). 앨범 사진은 촬영 안내가 필요 없다
        val frame = if (still) null else measureFrame(source, rotationDegrees, rotatedW, rotatedH, (mainItem as? MainItem.Clothing)?.item?.boundingBox)
        return AiAnalysisResult(
            mode = currentMode,
            items = visibleItems,
            recommendation = generateStyleRecommendation(visibleItems),
            itemGuess = itemGuess,
            accessories = accessoryHits.map { it.guess },
            mainItem = mainItem,
            frame = frame,
            inferenceTimeMs = System.currentTimeMillis() - startTime
        )
    }

    /**
     * 프레임을 작게 줄여(긴 변 [FRAME_SAMPLE_SIDE]) 회전을 맞춘 뒤 선명도·밝기·반사를 잰다. 모델 입력과 별개로 가볍게 돈다.
     * 옷 박스가 있으면 그 둘레에서 선명도와 반사를 재고, 없으면 프레임 전체에서 잰다. 실패하면 null(안내를 하지 않는다).
     */
    private fun measureFrame(source: Bitmap, rotationDegrees: Int, rotatedW: Int, rotatedH: Int, box: Rect?): FrameQuality? {
        return try {
            val scale = min(1f, FRAME_SAMPLE_SIDE / max(rotatedW, rotatedH).toFloat())
            val sw = max(3, (rotatedW * scale).roundToInt())
            val sh = max(3, (rotatedH * scale).roundToInt())
            val swapped = rotationDegrees % 180 != 0
            val small = Bitmap.createScaledBitmap(source, if (swapped) sh else sw, if (swapped) sw else sh, true)
            val upright = if (rotationDegrees % 360 == 0) small else Bitmap.createBitmap(
                small, 0, 0, small.width, small.height, Matrix().apply { postRotate(rotationDegrees.toFloat()) }, true
            )
            val pixels = IntArray(sw * sh)
            upright.getPixels(pixels, 0, sw, 0, 0, sw, sh)
            if (upright !== small) upright.recycle()
            if (small !== source) small.recycle()
            val luma = IntArray(pixels.size) { CaptureGuide.luma(pixels[it]) }
            val roi = box?.let {
                val k = sw / rotatedW.toFloat()
                CaptureGuide.roiFor(FrameBox((it.left * k).toInt(), (it.top * k).toInt(), (it.right * k).toInt(), (it.bottom * k).toInt()), sw, sh)
            }
            val m = CaptureGuide.measure(luma, sw, sh, roi)
            FrameQuality(rotatedW, rotatedH, m.sharpness, m.brightness, m.glare)
        } catch (e: Throwable) {
            Log.w(TAG, "프레임 품질 측정 실패", e)
            null
        }
    }

    /**
     * 점수가 가장 높은 소품 말고 나머지 소품 박스([extras])를 CLIP이 가린다. 같은 종류가 연속 [ITEM_STABLE_FRAMES]번 나올 때만 인정한다.
     * 카메라에서는 품목 확인이 도는 프레임에서만 새로 가리고, 그 외에는 직전에 인정된 결과를 유지한다. 사진 한 장(still)은 바로 가린다.
     */
    private fun extraAccessoryHits(
        source: Bitmap,
        rotationDegrees: Int,
        rotatedW: Int,
        rotatedH: Int,
        extras: List<DfineDecoder.Detection>,
        still: Boolean
    ): List<AccessoryHit> {
        if (extras.isEmpty()) {
            extraStability.clear()
            lastExtraHits = emptyList()
            return emptyList()
        }
        if (still) {
            return extras.mapNotNull { box ->
                classifyAccessory(source, rotationDegrees, rotatedW, rotatedH, box)?.guess?.let { AccessoryHit(it, box) }
            }
        }
        if (!itemCheckRan) return lastExtraHits
        val current = LinkedHashMap<String, AccessoryHit>()
        for (box in extras) {
            val guess = classifyAccessory(source, rotationDegrees, rotatedW, rotatedH, box)?.guess ?: continue
            current.putIfAbsent(guess.label, AccessoryHit(guess, box))
        }
        lastExtraHits = extraStability.update(current)
        return lastExtraHits
    }

    /**
     * 옷과 소품을 한 후보군에 넣고 [MainItemSelector]로 등록할 하나를 고른다.
     * 옷이 없고 소품도 없으면 박스가 없는 프레임 전체 판정([itemGuess])이 그대로 주된 항목이다.
     */
    private fun selectMainItem(
        clothing: List<DetectedFashionItem>,
        accessories: List<AccessoryHit>,
        itemGuess: ItemGuess?,
        width: Int,
        height: Int
    ): MainItem? {
        val items = ArrayList<MainItem>()
        val candidates = ArrayList<MainItemSelector.Candidate>()
        for (item in clothing) {
            val box = item.boundingBox ?: continue
            items += MainItem.Clothing(item)
            candidates += MainItemSelector.Candidate(item.confidence, box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
        }
        for (hit in accessories) {
            items += MainItem.Accessory(hit.guess)
            candidates += MainItemSelector.Candidate(hit.box.score, hit.box.left, hit.box.top, hit.box.right, hit.box.bottom)
        }
        val index = MainItemSelector.pickIndex(candidates, width.toFloat(), height.toFloat())
            ?: return if (clothing.isNotEmpty()) MainItem.Clothing(clothing.first()) else itemGuess?.let { MainItem.Accessory(it) }
        return items[index]
    }

    /**
     * 오려 낸 옷 박스를 CLIP이 한 번 더 보고, 옷이 아닌 물체나 가구로 확신하는 것은 뺀다.
     * 세부 종류를 확신하면 이름과 계절을 바꾼다 (예: "상의" -> "반팔 상의 / 티셔츠"). 카테고리마다 1초에 한 번만 확인하고 그 결과를 유지한다.
     */
    private fun checkGarments(items: List<DetectedFashionItem>, still: Boolean): List<DetectedFashionItem> {
        val checker = garmentChecker ?: return items
        val now = System.currentTimeMillis()
        val checked = items.mapNotNull { item ->
            val held = boxCheckHeld[item.category]
            val check = if (!still && held != null && now - held.second < BOX_CHECK_INTERVAL_MS) {
                held.first
            } else {
                item.cutout?.let { checker(it, item.category) }.also { boxCheckHeld[item.category] = it to now }
            }
            when {
                !DfineDecoder.isLikelyClothing(check?.notClothing) -> null
                // 원피스/아우터를 CLIP이 뒤집은 경우: 카테고리와 이름을 바꾼다 (세부 종류는 상의/하의에만 있어 겹치지 않는다)
                check?.recategory != null -> item.copy(category = check.recategory, label = check.recategory)
                check?.subtype != null -> item.copy(label = check.subtype.label, season = check.subtype.season)
                else -> item
            }
        }
        // 뒤집은 결과가 같은 카테고리의 다른 검출과 겹치면 신뢰도가 높은 하나만 남긴다 (카테고리마다 하나만 둔다는 검출 단계의 규칙)
        return checked.groupBy { it.category }.map { (_, group) -> group.maxBy { it.confidence } }
            .sortedByDescending { it.confidence }
    }

    /** 검출기를 한 번 돌려, 카테고리마다 가장 점수가 높은 옷 하나와 가장 점수가 높은 소품 박스 하나를 고른다. */
    private fun detect(
        activeSession: OrtSession,
        source: Bitmap,
        rotationDegrees: Int,
        rotatedW: Int,
        rotatedH: Int
    ): Scan {
        fillInput(source, rotationDegrees, rotatedW, rotatedH)
        inputBuffer.rewind()

        val sizes = LongBuffer.wrap(longArrayOf(rotatedW.toLong(), rotatedH.toLong()))
        val detections = OnnxTensor.createTensor(
            env, inputBuffer, longArrayOf(1, 3, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
        ).use { images ->
            OnnxTensor.createTensor(env, sizes, longArrayOf(1, 2)).use { targetSizes ->
                activeSession.run(mapOf("images" to images, "orig_target_sizes" to targetSizes)).use { outputs ->
                    // 출력 순서: labels, boxes, scores (내보낼 때의 이름과 같다)
                    @Suppress("UNCHECKED_CAST")
                    val labels = (outputs[0].value as Array<LongArray>)[0]
                    @Suppress("UNCHECKED_CAST")
                    val boxes = (outputs[1].value as Array<Array<FloatArray>>)[0]
                    @Suppress("UNCHECKED_CAST")
                    val scores = (outputs[2].value as Array<FloatArray>)[0]
                    if (BuildConfig.DEBUG) logRawDetections(labels, boxes, scores, rotatedW, rotatedH)
                    DfineDecoder.decode(labels, boxes, scores, rotatedW, rotatedH)
                }
            }
        }

        val clothing = detections
            .filter { it.info.kind == DfineDecoder.Kind.CLOTHING && it.width >= MIN_CUTOUT_SIZE && it.height >= MIN_CUTOUT_SIZE }
            .groupBy { it.info.category }
            .map { (_, group) -> group.maxBy { it.score } }
            .sortedByDescending { it.score }
            .map { buildClothingItem(it, source, rotationDegrees, rotatedW, rotatedH) }
        val accessories = detections
            .filter { it.info.kind == DfineDecoder.Kind.ACCESSORY }
            .sortedByDescending { it.score }
            .take(MAX_ACCESSORIES)
        return Scan(clothing, accessories)
    }

    /** 디버그 빌드에서만: 기준 미만까지 포함해 모델이 찾은 것을 Logcat(태그 OnDeviceAiAnalyzer)에 남긴다. 무엇을 왜 못 찾았는지 볼 때 쓴다. */
    private fun logRawDetections(labels: LongArray, boxes: Array<FloatArray>, scores: FloatArray, w: Int, h: Int) {
        val now = System.currentTimeMillis()
        if (now - lastRawLogAt < RAW_LOG_INTERVAL_MS) return
        lastRawLogAt = now
        val found = DfineDecoder.decode(labels, boxes, scores, w, h, clothingThreshold = 0.2f, accessoryThreshold = 0.2f)
        val text = found.take(8).joinToString("  ") {
            "${it.info.name} %.2f[%d,%d,%d,%d]".format(it.score, it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())
        }
        Log.d(TAG, "검출(${w}x$h): ${text.ifEmpty { "없음" }}")
    }

    private fun buildClothingItem(
        detection: DfineDecoder.Detection,
        source: Bitmap,
        rotationDegrees: Int,
        rotatedW: Int,
        rotatedH: Int
    ): DetectedFashionItem {
        // 색은 416 입력 이미지의 박스 안쪽 가운데로 구한다 (입력은 늘려 맞춘 것이지만 색에는 영향이 없다)
        val sx = INPUT_SIZE / rotatedW.toFloat()
        val sy = INPUT_SIZE / rotatedH.toFloat()
        val left = (detection.left * sx).toInt().coerceIn(0, INPUT_SIZE - 1)
        val top = (detection.top * sy).toInt().coerceIn(0, INPUT_SIZE - 1)
        val right = (detection.right * sx).toInt().coerceIn(left + 1, INPUT_SIZE)
        val bottom = (detection.bottom * sy).toInt().coerceIn(top + 1, INPUT_SIZE)
        val color = GarmentColor.dominantBox(pixels, INPUT_SIZE, left, top, right, bottom)

        return DetectedFashionItem(
            category = detection.info.category,
            label = detection.info.category,
            confidence = detection.score,
            colorTag = color.tag,
            colorDetail = color.detail,
            colorConfidence = color.confidence,
            season = SEASON,
            boundingBox = Rect(detection.left.toInt(), detection.top.toInt(), detection.right.toInt(), detection.bottom.toInt()),
            cutout = cutBox(source, rotationDegrees, rotatedW, rotatedH, detection),
            maskCoverage = BOX_ONLY_COVERAGE
        )
    }

    /**
     * 옷 박스 영역을 원본 해상도로 오린 정사각형 비트맵. 박스 밖은 투명하다.
     * 정사각형이라 어떤 썸네일 크기로 잘라 보여 줘도 옷이 잘리지 않는다.
     */
    private fun cutBox(source: Bitmap, rotationDegrees: Int, rotatedW: Int, rotatedH: Int, box: DfineDecoder.Detection): Bitmap {
        val region = max(box.width, box.height)
        val side = min(region.toInt(), CUTOUT_MAX_SIDE).coerceAtLeast(MIN_CUTOUT_SIZE)
        val scale = side / region
        val half = side / 2f
        val clip = RectF(half - box.width * scale / 2f, half - box.height * scale / 2f, half + box.width * scale / 2f, half + box.height * scale / 2f)
        return renderRegion(
            source, rotationDegrees, rotatedW, rotatedH,
            (box.left + box.right) / 2f, (box.top + box.bottom) / 2f, region, side, Color.TRANSPARENT, clip
        )
    }

    /** 소품 박스 주변([ACCESSORY_CONTEXT]배)을 흰 바탕의 정사각형으로 잘라 낸다. */
    private fun cropAroundAccessory(source: Bitmap, rotationDegrees: Int, rotatedW: Int, rotatedH: Int, box: DfineDecoder.Detection): Bitmap {
        val region = max(max(box.width, box.height) * ACCESSORY_CONTEXT, ACCESSORY_MIN_REGION)
        val side = min(region.toInt(), CUTOUT_MAX_SIDE).coerceAtLeast(MIN_CUTOUT_SIZE)
        return renderRegion(
            source, rotationDegrees, rotatedW, rotatedH,
            (box.left + box.right) / 2f, (box.top + box.bottom) / 2f, region, side, Color.WHITE, null
        )
    }

    /**
     * 회전한 사진에서 (centerX, centerY)를 가운데로 한 정사각형 영역([regionSide] 픽셀)을 [outSide] 크기로 그린다.
     * [clip]이 있으면 그 안쪽만 그린다 (나머지는 [fill]로 남는다).
     */
    private fun renderRegion(
        source: Bitmap,
        rotationDegrees: Int,
        rotatedW: Int,
        rotatedH: Int,
        centerX: Float,
        centerY: Float,
        regionSide: Float,
        outSide: Int,
        fill: Int,
        clip: RectF?
    ): Bitmap {
        val scale = outSide / regionSide
        val matrix = Matrix().apply {
            setTranslate(-source.width / 2f, -source.height / 2f)
            postRotate(rotationDegrees.toFloat())
            postTranslate(rotatedW / 2f - centerX, rotatedH / 2f - centerY)
            postScale(scale, scale)
            postTranslate(outSide / 2f, outSide / 2f)
        }
        val out = Bitmap.createBitmap(outSide, outSide, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(fill)
        if (clip != null) canvas.clipRect(clip)
        canvas.drawBitmap(source, matrix, cropPaint)
        return out
    }

    private fun classifyAccessory(
        source: Bitmap,
        rotationDegrees: Int,
        rotatedW: Int,
        rotatedH: Int,
        box: DfineDecoder.Detection
    ): FrameVerdict? {
        val classifier = itemClassifier ?: return null
        val crop = cropAroundAccessory(source, rotationDegrees, rotatedW, rotatedH, box)
        return try {
            classifier(crop, 0)
        } finally {
            crop.recycle()
        }
    }

    /**
     * 옷이 보이지 않을 때 신발/가방/모자 같은 소품을 찾는다. 같은 결과가 [ITEM_STABLE_FRAMES]번 연속으로 나올 때만 돌려줘서
     * 지나가는 물체나 순간적인 오인식을 거른다. 확인 주기가 안 됐거나 아직 불안정하면 null.
     * [accessory] 박스가 있으면 그 주변을 CLIP이 보고, 없으면 프레임 전체를 본다. 프레임 전체 판정은 일반 물체 확률을 얻는 데도 쓴다.
     */
    private fun guessItem(
        source: Bitmap,
        rotationDegrees: Int,
        rotatedW: Int,
        rotatedH: Int,
        accessory: DfineDecoder.Detection?
    ): ItemGuess? {
        val classifier = itemClassifier ?: return null
        val now = System.currentTimeMillis()
        if (now - lastItemCheckTimestamp < ITEM_CHECK_INTERVAL_MS) return null
        lastItemCheckTimestamp = now
        itemCheckRan = true

        val verdict = classifier(source, rotationDegrees)
        if (verdict != null && verdict.objectProbability >= OBJECT_VETO) objectSeenAt = now
        val guess = if (accessory != null) {
            classifyAccessory(source, rotationDegrees, rotatedW, rotatedH, accessory)?.guess
        } else {
            verdict?.guess
        }
        guessHistory.addLast(guess?.label)
        if (guessHistory.size > ITEM_STABLE_FRAMES) guessHistory.removeFirst()

        val stable = guess != null &&
            guessHistory.size == ITEM_STABLE_FRAMES &&
            guessHistory.all { it == guess.label }
        return if (stable) guess else null
    }

    /**
     * 카메라 프레임을 회전하고 416x416으로 늘려 맞춰 CHW float 버퍼(0~1)로 채운다.
     * 모델은 사진 전체를 늘려 맞춘 입력으로 학습했으므로 letterbox(회색 패딩)를 하지 않는다.
     */
    private fun fillInput(source: Bitmap, rotationDegrees: Int, rotatedW: Int, rotatedH: Int) {
        val matrix = Matrix().apply {
            setTranslate(-source.width / 2f, -source.height / 2f)
            postRotate(rotationDegrees.toFloat())
            postScale(INPUT_SIZE / rotatedW.toFloat(), INPUT_SIZE / rotatedH.toFloat())
            postTranslate(INPUT_SIZE / 2f, INPUT_SIZE / 2f)
        }
        inputCanvas.drawColor(Color.BLACK)
        inputCanvas.drawBitmap(source, matrix, inputPaint)
        inputBitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

        val plane = INPUT_SIZE * INPUT_SIZE
        val array = inputBuffer.array()
        for (i in 0 until plane) {
            val p = pixels[i]
            array[i] = ((p shr 16) and 0xFF) / 255f
            array[plane + i] = ((p shr 8) and 0xFF) / 255f
            array[2 * plane + i] = (p and 0xFF) / 255f
        }
    }

    /** 최근 3프레임 중 2프레임 이상에서 감지된 항목만 인정해 깜빡임을 줄인다. */
    private fun applyMultiFrameConsensus(
        currentItems: List<DetectedFashionItem>
    ): List<DetectedFashionItem> {
        detectionHistory.addLast(currentItems)
        if (detectionHistory.size > 3) {
            detectionHistory.removeFirst()
        }

        val categoryCounts = mutableMapOf<String, Int>()
        val bestItems = mutableMapOf<String, DetectedFashionItem>()
        for (frameItems in detectionHistory) {
            for (item in frameItems) {
                categoryCounts[item.category] = (categoryCounts[item.category] ?: 0) + 1
                val existing = bestItems[item.category]
                if (existing == null || item.quality > existing.quality) {
                    bestItems[item.category] = item
                }
            }
        }

        val minFramesRequired = if (detectionHistory.size < 3) 1 else 2
        return bestItems
            .filter { (category, _) -> (categoryCounts[category] ?: 0) >= minFramesRequired }
            .values
            .sortedByDescending { it.confidence }
    }

    private fun generateStyleRecommendation(items: List<DetectedFashionItem>): StyleRecommendation {
        val categories = items.map { it.category }.toSet()

        return when {
            categories.contains("아우터") && categories.contains("하의") -> {
                StyleRecommendation(
                    styleCategory = "모던 딥 캐주얼",
                    title = "아우터 중심의 레이어드 룩",
                    description = "아우터와 하의의 대비감을 활용한 깔끔한 모던 실루엣 스타일입니다.",
                    recommendedColors = listOf("#1A1A1A", "#8C8C8C", "#E8E8E8"),
                    matchingTip = "신발은 스니커즈나 더비 슈즈로 무게감을 잡아주면 스타일리시합니다."
                )
            }
            categories.contains("원피스") -> {
                StyleRecommendation(
                    styleCategory = "데일리 원피스 룩",
                    title = "원피스 하나로 완성하는 코디",
                    description = "원피스의 실루엣을 살려 심플한 아우터나 가방으로 포인트를 더해보세요.",
                    recommendedColors = listOf("#2B4C7E", "#F4F4F0", "#3A3A3A"),
                    matchingTip = "가디건이나 재킷을 걸치면 계절에 맞게 연출할 수 있습니다."
                )
            }
            categories.contains("상의") -> {
                StyleRecommendation(
                    styleCategory = "데일리 데님 & 놈코어",
                    title = "경쾌하고 스포티한 상의 매칭",
                    description = "화이트/크림 톤의 하의나 와이드 청바지를 매치하여 캐주얼한 핏을 완성하세요.",
                    recommendedColors = listOf("#2B4C7E", "#F4F4F0", "#3A3A3A"),
                    matchingTip = "볼캡 모자나 미니 크로스백으로 포인트를 더해보세요."
                )
            }
            else -> {
                StyleRecommendation(
                    styleCategory = "스마트 패션 체크",
                    title = "온디바이스 AI 패션 스캔 중",
                    description = "착장하신 옷을 카메라 중앙에 맞춰주시면 AI가 컬러 매칭과 코디 조합을 제안합니다.",
                    recommendedColors = listOf("#4A90E2", "#50E3C2", "#F5A623"),
                    matchingTip = "조명이 밝은 곳에서 의상 전체가 잘 보이도록 촬영해 주세요."
                )
            }
        }
    }

    fun close() {
        synchronized(lock) {
            closed = true
            if (sessionHolder.isInitialized()) session?.close()
        }
    }
}
