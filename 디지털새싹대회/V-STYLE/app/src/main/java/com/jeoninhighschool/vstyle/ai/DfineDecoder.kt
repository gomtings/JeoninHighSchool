package com.jeoninhighschool.vstyle.ai

import kotlin.math.max
import kotlin.math.min

/**
 * D-FINE-N 박스 검출기(dfine_n_fashion_v3.onnx)의 출력을 앱이 쓰는 검출 목록으로 바꾼다. 모델과 전처리는 tools/train 참고.
 *
 * - 입력:  images [1, 3, 416, 416] float32, RGB, 0~1. **letterbox가 아니라 사진 전체를 416x416으로 늘려 맞춘다** (학습할 때 그렇게 했다).
 *          orig_target_sizes [1, 2] int64 = [원본 너비, 원본 높이]
 * - 출력:  labels [1, 300] int64, boxes [1, 300, 4] float (x1, y1, x2, y2, 원본 사진 픽셀 좌표), scores [1, 300] float
 * - NMS는 모델 안에 없다. 같은 물체를 다른 질의가 또 찾아서 겹치는 박스가 나오므로 여기서 거른다.
 *
 * 순수 계산이라 Android 없이 시험할 수 있다 (DfineDecoderTest).
 */
object DfineDecoder {

    /** 학습한 굵은 클래스 13개. 순서는 tools/train/classes.json 과 같아야 한다. */
    enum class Kind { CLOTHING, ACCESSORY }

    class ClassInfo(val name: String, val category: String, val kind: Kind)

    val CLASSES = listOf(
        ClassInfo("top", "상의", Kind.CLOTHING),
        ClassInfo("outer", "아우터", Kind.CLOTHING),
        ClassInfo("bottom", "하의", Kind.CLOTHING),
        ClassInfo("dress", "원피스", Kind.CLOTHING),
        ClassInfo("shoes", "신발", Kind.ACCESSORY),
        ClassInfo("bag", "가방", Kind.ACCESSORY),
        ClassInfo("hat", "모자", Kind.ACCESSORY),
        ClassInfo("eyewear", "안경", Kind.ACCESSORY),
        ClassInfo("watch", "시계", Kind.ACCESSORY),
        ClassInfo("belt", "벨트", Kind.ACCESSORY),
        ClassInfo("necklace", "목걸이", Kind.ACCESSORY),
        ClassInfo("scarf", "스카프", Kind.ACCESSORY),
        ClassInfo("glove", "장갑", Kind.ACCESSORY)
    )

    // 점수 기준. v3 모델의 Open Images 평가(tools/eval/compare_clothing.py)에서 옷은 0.5일 때 box 재현율 82%, 옷 없는 장면 오탐 1%였다.
    // 0.4는 재현율 89%지만 옷 없는 장면 오탐이 6%로 늘어서(v2는 2%) 올렸다. 소품은 오탐이 더 많아서 어떤 소품인지는 CLIP이 다시 본다.
    const val CLOTHING_THRESHOLD = 0.5f
    const val ACCESSORY_THRESHOLD = 0.5f
    // 안경만 0.4. 클래스별로 임계값을 훑은 결과(tools/eval/threshold_sweep.py, v3): 0.5 -> 0.4에서 재현율이 Open Images 시험 세트(1,332장)에서
    // 76.0% -> 84.7%, 다른 세트(515장)에서 75.9% -> 83.3%로 올랐고, 옷 없는 장면 100장의 오탐은 각각 3장 -> 3장, 1장 -> 1장으로 그대로였다.
    // 다른 클래스는 세트마다 가장 좋은 값이 달라서 0.5를 유지했다. 소품은 오탐이 나도 CLIP이 어떤 소품인지 다시 본다.
    const val EYEWEAR_THRESHOLD = 0.4f

    private const val SAME_CLASS_IOU = 0.7f      // 같은 클래스에서 이 이상 겹치면 같은 물체
    private const val SAME_GARMENT_IOU = 0.8f    // 서로 다른 옷 클래스(상의/아우터 등)가 이 이상 겹치면 같은 옷의 두 판정
    private const val MIN_SIDE = 4f              // 원본 사진 픽셀. 이보다 작은 박스는 쓸 수 없다

    class Detection(
        val classIndex: Int,
        val score: Float,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        val info: ClassInfo get() = CLASSES[classIndex]
        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    /**
     * [labels], [boxes], [scores]는 모델 출력의 첫 번째 사진 몫이다. 점수 순으로 모든 검출을 돌려준다.
     * 클래스별 기준 미만, 사진 밖으로 나간 부분, 너무 작은 박스는 버린다.
     */
    fun decode(
        labels: LongArray,
        boxes: Array<FloatArray>,
        scores: FloatArray,
        imageWidth: Int,
        imageHeight: Int,
        clothingThreshold: Float = CLOTHING_THRESHOLD,
        accessoryThreshold: Float = ACCESSORY_THRESHOLD
    ): List<Detection> {
        val candidates = ArrayList<Detection>()
        val order = scores.indices.sortedByDescending { scores[it] }
        for (k in order) {
            val classIndex = labels[k].toInt()
            val info = CLASSES.getOrNull(classIndex) ?: continue
            val score = scores[k]
            val limit = when {
                info.kind == Kind.CLOTHING -> clothingThreshold
                info.name == "eyewear" -> minOf(accessoryThreshold, EYEWEAR_THRESHOLD)   // 호출한 쪽이 더 낮은 기준을 주면(디버그 로그) 그것을 따른다
                else -> accessoryThreshold
            }
            if (score < limit) continue   // 클래스마다 기준이 달라서 점수 순서로 일찍 끝낼 수 없다
            val box = boxes[k]
            val left = box[0].coerceIn(0f, imageWidth.toFloat())
            val top = box[1].coerceIn(0f, imageHeight.toFloat())
            val right = box[2].coerceIn(0f, imageWidth.toFloat())
            val bottom = box[3].coerceIn(0f, imageHeight.toFloat())
            if (right - left < MIN_SIDE || bottom - top < MIN_SIDE) continue
            candidates += Detection(classIndex, score, left, top, right, bottom)
        }
        return suppress(candidates)
    }

    // 옷 박스를 오려서 CLIP이 "일반 물체나 가구"라고 이만큼 확신하면 그 박스는 오탐으로 본다.
    // 평가 세트(tools/eval/crop_veto.py)에서 맞게 찾은 옷 130개 중 0개를 잃었다 (0.5 이상 어느 기준이든). 폰에서 본 주황 의자(가구 0.84)를 거르려고 0.7로 정했다.
    const val NOT_CLOTHING_THRESHOLD = 0.7f

    /** 확인하지 못했으면(null) 거르지 않는다. */
    fun isLikelyClothing(notClothingProbability: Float?): Boolean =
        notClothingProbability == null || notClothingProbability < NOT_CLOTHING_THRESHOLD

    fun threshold(info: ClassInfo): Float = when {
        info.kind == Kind.CLOTHING -> CLOTHING_THRESHOLD
        info.name == "eyewear" -> EYEWEAR_THRESHOLD
        else -> ACCESSORY_THRESHOLD
    }

    /** 점수 순으로 보면서, 이미 남긴 검출과 같은 물체로 보이는 것을 뺀다. 입력은 점수 내림차순이어야 한다. */
    internal fun suppress(sorted: List<Detection>): List<Detection> {
        val kept = ArrayList<Detection>()
        for (d in sorted) {
            val duplicate = kept.any { k ->
                val overlap = iou(k, d)
                when {
                    k.classIndex == d.classIndex -> overlap > SAME_CLASS_IOU
                    // 상의와 아우터처럼 같은 옷을 서로 다른 클래스로 본 경우. 점수가 높은 쪽만 남긴다.
                    // 겉옷을 열고 안에 셔츠를 입은 경우는 박스가 크게 달라서 여기 걸리지 않는다.
                    // 평가 세트(Open Images, 515장)에서 이 규칙은 같은 옷이 두 번 나오는 사진 14장을 0장으로 줄였고,
                    // 대신 옷 4종의 카테고리 적중이 165건 중 4건(2.4%p) 줄었다 (점수가 낮은 쪽이 정답 라벨인 경우).
                    k.info.kind == Kind.CLOTHING && d.info.kind == Kind.CLOTHING -> overlap > SAME_GARMENT_IOU
                    else -> false
                }
            }
            if (!duplicate) kept += d
        }
        return kept
    }

    internal fun iou(a: Detection, b: Detection): Float {
        val ix = max(0f, min(a.right, b.right) - max(a.left, b.left))
        val iy = max(0f, min(a.bottom, b.bottom) - max(a.top, b.top))
        val inter = ix * iy
        val union = a.width * a.height + b.width * b.height - inter
        return if (union > 0f) inter / union else 0f
    }
}
