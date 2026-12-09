package com.jeoninhighschool.vstyle.ai

import android.graphics.Bitmap
import kotlin.math.min

/** 마스크 안쪽(옷) 픽셀만 모아 대표 색 이름을 구한다. 배경이나 피부색이 섞이지 않는다. 계산은 [ColorNamer.fromPixels]가 한다. */
internal object GarmentColor {
    private const val MIN_SAMPLES = 30
    private const val INNER_MARGIN = 1.0f  // 가장자리(배경이 섞이는 곳)를 피하려고 마스크 안쪽만 사용
    private const val SAMPLE_STEP = 2
    private const val BACKGROUND_DISTANCE = 45  // 가장자리 평균 색과 RGB 거리가 이보다 가까우면 배경으로 본다
    private const val MIN_FOREGROUND_RATIO = 0.08f  // 배경을 뺀 뒤 가운데 픽셀의 이 비율 이상 남아야 쓴다
    private const val LIGHT_MIN_VALUE = 178         // 명도 70% (0~255) 이상이면서 (그늘진 흰색 밴드도 포함)
    private const val LIGHT_MAX_SATURATION = 0.25f  // 채도 25% 미만이면 흰색으로 본다
    private const val WHITE = 0xFFFFFFFF.toInt()

    fun dominant(
        pixels: IntArray,
        inputSize: Int,
        mask: GarmentMask,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): ColorNamer.Named {
        val samples = IntArray(((right - left) / SAMPLE_STEP + 1) * ((bottom - top) / SAMPLE_STEP + 1))
        var count = 0
        for (y in top until bottom step SAMPLE_STEP) {
            for (x in left until right step SAMPLE_STEP) {
                if (mask.logitAt(x, y) < INNER_MARGIN) continue
                samples[count++] = pixels[y * inputSize + x]
            }
        }
        if (count < MIN_SAMPLES) return ColorNamer.Named.Default
        return ColorNamer.fromPixels(samples, count)
    }

    /** 마스크를 못 쓸 때, 상자 가운데 절반 영역의 대표 색. 가장자리의 배경이 섞이지 않게 안쪽만 본다. */
    fun dominantBox(pixels: IntArray, inputSize: Int, left: Int, top: Int, right: Int, bottom: Int): ColorNamer.Named {
        val marginX = (right - left) / 4
        val marginY = (bottom - top) / 4
        val samples = IntArray(((right - left) / SAMPLE_STEP + 1) * ((bottom - top) / SAMPLE_STEP + 1))
        var count = 0
        for (y in (top + marginY) until (bottom - marginY) step SAMPLE_STEP) {
            for (x in (left + marginX) until (right - marginX) step SAMPLE_STEP) {
                samples[count++] = pixels[y * inputSize + x]
            }
        }
        return if (count < MIN_SAMPLES) ColorNamer.Named.Default else ColorNamer.fromPixels(samples, count)
    }

    /**
     * 마스크가 없는 사진(신발, 가방, 액세서리)은 가운데 부분 픽셀의 대표 색을 쓴다.
     * 가장자리 색을 배경으로 보고, 그와 비슷한 픽셀은 빼서 책상이나 바닥 색이 물건 색으로 나오는 것을 줄인다.
     * 물건이 화면을 가득 채워 배경과 구분이 안 되면(남는 픽셀이 너무 적으면) 가운데 전체를 쓴다.
     */
    fun dominantCenter(bitmap: Bitmap): ColorNamer.Named {
        val size = min(bitmap.width, bitmap.height)
        val margin = size / 4
        val background = borderAverage(bitmap, size)
        val samples = IntArray(((size - 2 * margin) / 3 + 1) * ((size - 2 * margin) / 3 + 1))
        val kept = IntArray(samples.size)
        var count = 0
        var keptCount = 0
        for (y in margin until size - margin step 3) {
            for (x in margin until size - margin step 3) {
                val pixel = neutralizeCast(bitmap.getPixel(x, y))
                samples[count++] = pixel
                if (distance(pixel, background) > BACKGROUND_DISTANCE) kept[keptCount++] = pixel
            }
        }
        return if (keptCount >= count * MIN_FOREGROUND_RATIO && keptCount >= MIN_SAMPLES) {
            ColorNamer.fromPixels(kept, keptCount)
        } else {
            ColorNamer.fromPixels(samples, count)
        }
    }

    /**
     * 밝고 채도가 낮은 픽셀(카메라가 흰색/연회색 물건을 푸르스름하게 찍은 것)은 흰색으로 본다.
     * 마스크 없는 물건 전용이다. 옷 색 판정(ColorNamer)은 그대로 둔다.
     */
    private fun neutralizeCast(pixel: Int): Int {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        if (max < LIGHT_MIN_VALUE || (max - min) >= max * LIGHT_MAX_SATURATION) return pixel
        return WHITE
    }

    /** 가장자리 띠(바깥 1/8)의 평균 색. 반환값은 RGB 정수. */
    private fun borderAverage(bitmap: Bitmap, size: Int): Int {
        val band = size / 8
        var r = 0L; var g = 0L; var b = 0L; var n = 0
        for (y in 0 until size step 4) {
            for (x in 0 until size step 4) {
                if (x >= band && x < size - band && y >= band && y < size - band) continue
                val p = bitmap.getPixel(x, y)
                r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF; n++
            }
        }
        if (n == 0) return 0
        return ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
    }

    private fun distance(a: Int, b: Int): Int {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toFloat()).toInt()
    }
}
