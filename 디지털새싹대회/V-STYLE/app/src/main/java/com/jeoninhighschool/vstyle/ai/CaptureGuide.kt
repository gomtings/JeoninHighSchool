package com.jeoninhighschool.vstyle.ai

/** 화면(회전을 반영한 프레임) 안의 옷 박스. 단위는 프레임 픽셀이다. */
data class FrameBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/**
 * 한 프레임의 촬영 상태. [sharpness]는 옷 주변의 가장자리 선명도, [brightness]는 장면의 밝은 부분(상위 10%)의 밝기(0~1),
 * [glare]는 옷 주변에서 하얗게 날아간 픽셀의 비율(0~1)이다. 크기는 회전을 반영한 프레임 기준이다.
 */
data class FrameQuality(
    val width: Int,
    val height: Int,
    val sharpness: Float,
    val brightness: Float,
    val glare: Float
)

enum class CaptureHint { GOOD, NO_ITEM, TOO_FAR, TOO_CLOSE, CUT_OFF, OFF_CENTER, BLURRY, TOO_DARK, GLARE }

/** 밝기·선명도 계산 결과 (순수 계산이라 단위 테스트가 된다). */
data class LumaMetrics(val sharpness: Float, val brightness: Float, val glare: Float)

/**
 * 옷을 어떻게 비추고 있는지 판단해 "더 가까이", "잠시 멈춰 주세요" 같은 안내를 정한다.
 *
 * 기준값은 모두 [Thresholds]에 모아 두었다. 실제 기기와 사진 세트로 맞춰야 하는 값이라 처음 값은 출발점일 뿐이다.
 * 안내가 틀리면 사용자가 불편하므로 애매하면 [CaptureHint.GOOD]으로 본다(막지 않고 안내만 한다).
 */
object CaptureGuide {
    object Thresholds {
        /** 박스가 프레임에서 차지하는 비율이 이보다 작으면 너무 멀다 */
        const val MIN_AREA = 0.10f
        /** 이보다 크면 너무 가깝다 */
        const val MAX_AREA = 0.85f
        /** 박스가 프레임 가장자리에서 이만큼(변 길이의 비율) 안쪽까지 닿으면 옷이 잘렸다고 본다 */
        const val EDGE_MARGIN = 0.015f
        /** 박스 중심이 프레임 중심에서 변 길이의 이 비율보다 멀면 가운데에서 벗어났다고 본다 */
        const val CENTER_TOLERANCE = 0.22f
        /** 옷 주변 가장자리 선명도(라플라시안 절댓값의 98번째 백분위수)가 이보다 낮으면 흔들렸거나 초점이 안 맞았다 */
        const val MIN_SHARPNESS = 40f
        /** 장면의 밝은 부분(상위 10%)이 이보다 어두우면 너무 어둡다. 검은 옷이 아니라 장면 전체를 본다 */
        const val MIN_BRIGHTNESS = 0.30f
        /** 옷 주변에서 하얗게 날아간 픽셀이 이 비율을 넘으면 빛이 반사된 것이다 */
        const val MAX_GLARE = 0.12f
        /** 이 이상이면 하얗게 날아갔다고 센다 (0~255) */
        const val GLARE_LUMA = 253
        /** 옷 박스 둘레에 이 비율만큼 여유를 두고 선명도를 잰다. 단색 옷은 안쪽에 무늬가 없어 윤곽선이 필요하다 */
        const val ROI_EXPAND = 0.15f
    }

    /** 점검 순서: 위치(옷을 못 찾거나 잘림) -> 거리 -> 가운데 -> 빛 -> 선명도. 카메라를 움직이면 한꺼번에 고쳐지는 것을 먼저 말한다. */
    fun evaluate(box: FrameBox?, quality: FrameQuality?): CaptureHint {
        if (box == null && quality == null) return CaptureHint.NO_ITEM
        if (box != null && quality != null && quality.width > 0 && quality.height > 0) {
            val w = quality.width.toFloat()
            val h = quality.height.toFloat()
            val marginX = w * Thresholds.EDGE_MARGIN
            val marginY = h * Thresholds.EDGE_MARGIN
            if (box.left <= marginX || box.top <= marginY || box.right >= w - marginX || box.bottom >= h - marginY) {
                return CaptureHint.CUT_OFF
            }
            val area = (box.width.toFloat() * box.height) / (w * h)
            if (area > Thresholds.MAX_AREA) return CaptureHint.TOO_CLOSE
            if (area < Thresholds.MIN_AREA) return CaptureHint.TOO_FAR
            val cx = (box.left + box.right) / 2f / w
            val cy = (box.top + box.bottom) / 2f / h
            if (kotlin.math.abs(cx - 0.5f) > Thresholds.CENTER_TOLERANCE || kotlin.math.abs(cy - 0.5f) > Thresholds.CENTER_TOLERANCE) {
                return CaptureHint.OFF_CENTER
            }
        }
        if (quality != null) {
            if (quality.brightness < Thresholds.MIN_BRIGHTNESS) return CaptureHint.TOO_DARK
            if (quality.glare > Thresholds.MAX_GLARE) return CaptureHint.GLARE
            if (quality.sharpness < Thresholds.MIN_SHARPNESS) return CaptureHint.BLURRY
        }
        return CaptureHint.GOOD
    }

    /** 사용자에게 읽어 줄 안내. 좋을 때와 옷이 없을 때는 말하지 않는다(빈 글). */
    fun speech(hint: CaptureHint): String = when (hint) {
        CaptureHint.TOO_FAR -> "조금 더 가까이 가 주세요."
        CaptureHint.TOO_CLOSE -> "조금만 뒤로 물러나 주세요."
        CaptureHint.CUT_OFF -> "옷이 화면에서 잘렸어요. 옷 전체가 보이게 해 주세요."
        CaptureHint.OFF_CENTER -> "옷을 화면 가운데로 맞춰 주세요."
        CaptureHint.BLURRY -> "카메라가 흔들려요. 잠시 멈춰 주세요."
        CaptureHint.TOO_DARK -> "너무 어두워요. 밝은 곳으로 옮겨 주세요."
        CaptureHint.GLARE -> "빛이 반사돼요. 각도를 살짝 바꿔 주세요."
        CaptureHint.GOOD, CaptureHint.NO_ITEM -> ""
    }

    /** 선명도를 잴 영역: 옷 박스 둘레에 [Thresholds.ROI_EXPAND]만큼 여유를 둔 상자(프레임 안으로 자른다). [left, top, right, bottom] */
    fun roiFor(box: FrameBox, width: Int, height: Int, expand: Float = Thresholds.ROI_EXPAND): IntArray {
        val dx = (box.width * expand).toInt()
        val dy = (box.height * expand).toInt()
        return intArrayOf(
            (box.left - dx).coerceIn(0, width),
            (box.top - dy).coerceIn(0, height),
            (box.right + dx).coerceIn(0, width),
            (box.bottom + dy).coerceIn(0, height)
        )
    }

    /** ARGB 픽셀 하나의 밝기(0~255). */
    fun luma(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (77 * r + 150 * g + 29 * b) shr 8
    }

    /**
     * 밝기 값 배열([luma], 0~255, 가로 [w] 세로 [h])에서 선명도·밝기·반사를 잰다.
     * [roi]는 [left, top, right, bottom]이고 선명도와 반사는 이 안에서, 밝기는 프레임 전체에서 잰다. 없으면 모두 전체다.
     * 선명도는 라플라시안(주변 4픽셀과의 차)의 절댓값 중 98번째 백분위수다. 평균이나 분산을 쓰면 단색 옷이 늘 흐리다고 나오므로,
     * 윤곽선처럼 가장 강한 가장자리가 얼마나 또렷한지를 본다.
     */
    fun measure(luma: IntArray, w: Int, h: Int, roi: IntArray? = null): LumaMetrics {
        if (w < 3 || h < 3 || luma.size < w * h) return LumaMetrics(0f, 0f, 0f)
        val left = (roi?.get(0) ?: 0).coerceIn(0, w)
        val top = (roi?.get(1) ?: 0).coerceIn(0, h)
        val right = (roi?.get(2) ?: w).coerceIn(left, w)
        val bottom = (roi?.get(3) ?: h).coerceIn(top, h)

        // 밝기: 프레임 전체 상위 10% 지점
        val hist = IntArray(256)
        for (i in 0 until w * h) hist[luma[i].coerceIn(0, 255)]++
        val brightness = percentile(hist, w * h, 0.90) / 255f

        // 선명도와 반사: 관심 영역 안
        val lapHist = IntArray(1021)
        var lapCount = 0
        var glare = 0
        var count = 0
        for (y in top until bottom) {
            for (x in left until right) {
                count++
                val c = luma[y * w + x]
                if (c >= Thresholds.GLARE_LUMA) glare++
                if (x in 1 until w - 1 && y in 1 until h - 1) {
                    val lap = kotlin.math.abs(4 * c - luma[y * w + x - 1] - luma[y * w + x + 1] - luma[(y - 1) * w + x] - luma[(y + 1) * w + x])
                    lapHist[lap.coerceIn(0, 1020)]++
                    lapCount++
                }
            }
        }
        val sharpness = if (lapCount == 0) 0f else percentile(lapHist, lapCount, 0.98).toFloat()
        val glareRatio = if (count == 0) 0f else glare.toFloat() / count
        return LumaMetrics(sharpness, brightness, glareRatio)
    }

    private fun percentile(hist: IntArray, total: Int, p: Double): Int {
        if (total <= 0) return 0
        val target = (total * p).toInt().coerceAtLeast(1)
        var seen = 0
        for (i in hist.indices) {
            seen += hist[i]
            if (seen >= target) return i
        }
        return hist.size - 1
    }
}
