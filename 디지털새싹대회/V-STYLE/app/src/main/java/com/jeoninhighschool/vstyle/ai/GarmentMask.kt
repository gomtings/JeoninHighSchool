package com.jeoninhighschool.vstyle.ai

import kotlin.math.min

/**
 * YOLO-seg 마스크. 검출 1건의 마스크 계수(32개)와 프로토타입(32 x 104 x 104)을 선형 결합한 값(logit)이며,
 * logit > 0 인 곳이 옷 영역이다. 좌표는 모델 입력(letterbox 416 x 416) 기준이다.
 */
internal class GarmentMask private constructor(
    private val logits: FloatArray,
    private val width: Int,
    private val height: Int,
    private val inputSize: Int
) {
    /** 입력 이미지 좌표 (x, y)의 마스크 logit. 프로토타입 해상도를 쌍선형 보간으로 확대해 가장자리를 부드럽게 한다. */
    fun logitAt(x: Int, y: Int): Float {
        val fx = ((x + 0.5f) * width / inputSize - 0.5f).coerceIn(0f, width - 1f)
        val fy = ((y + 0.5f) * height / inputSize - 0.5f).coerceIn(0f, height - 1f)
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, width - 1)
        val y1 = min(y0 + 1, height - 1)
        val tx = fx - x0
        val ty = fy - y0

        val top = logits[y0 * width + x0] * (1 - tx) + logits[y0 * width + x1] * tx
        val bottom = logits[y1 * width + x0] * (1 - tx) + logits[y1 * width + x1] * tx
        return top * (1 - ty) + bottom * ty
    }

    companion object {
        /** 여러 마스크의 합집합(같은 위치의 logit 중 큰 값). 한 옷이 다리 한 짝씩처럼 나뉘어 검출됐을 때 전체 모양을 만든다. */
        fun union(masks: List<GarmentMask>): GarmentMask {
            val first = masks.first()
            val merged = FloatArray(first.logits.size) { i -> masks.maxOf { it.logits[i] } }
            return GarmentMask(merged, first.width, first.height, first.inputSize)
        }

        fun decode(coefficients: FloatArray, protos: Array<Array<FloatArray>>, inputSize: Int): GarmentMask {
            val height = protos[0].size
            val width = protos[0][0].size
            val logits = FloatArray(width * height)
            for (channel in protos.indices) {
                val coefficient = coefficients[channel]
                val plane = protos[channel]
                for (y in 0 until height) {
                    val row = plane[y]
                    val offset = y * width
                    for (x in 0 until width) {
                        logits[offset + x] += coefficient * row[x]
                    }
                }
            }
            return GarmentMask(logits, width, height, inputSize)
        }
    }
}
