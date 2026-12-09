package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.DfineDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DfineDecoderTest {

    private val top = 0L
    private val outer = 1L
    private val bottom = 2L
    private val shoes = 4L
    private val watch = 8L

    private fun decode(vararg rows: Triple<Long, Float, FloatArray>): List<DfineDecoder.Detection> {
        val labels = LongArray(rows.size) { rows[it].first }
        val scores = FloatArray(rows.size) { rows[it].second }
        val boxes = Array(rows.size) { rows[it].third }
        return DfineDecoder.decode(labels, boxes, scores, imageWidth = 1000, imageHeight = 2000)
    }

    private fun box(left: Float, top: Float, right: Float, bottom: Float) = floatArrayOf(left, top, right, bottom)

    @Test
    fun classOrder_matchesTheTrainedClasses() {
        // tools/train/classes.json 의 순서와 같아야 모델이 내는 번호가 맞다
        val json = File("../tools/train/classes.json").readText()
        val names = Regex("\"name\"\\s*:\\s*\"(\\w+)\"").findAll(json).map { it.groupValues[1] }.toList()
        assertEquals(names, DfineDecoder.CLASSES.map { it.name })
    }

    @Test
    fun belowItsThreshold_clothingAndAccessoriesAreDropped() {
        val result = decode(
            Triple(top, 0.50f, box(100f, 100f, 500f, 600f)),       // 옷: 0.5 이상이라 남는다
            Triple(outer, 0.45f, box(100f, 700f, 500f, 1200f)),    // 옷: 0.5 미만이라 버린다
            Triple(shoes, 0.45f, box(100f, 1500f, 300f, 1700f)),   // 소품: 0.5 미만이라 버린다
            Triple(watch, 0.55f, box(600f, 900f, 700f, 1000f))
        )
        assertEquals(setOf("상의", "시계"), result.map { it.info.category }.toSet())
        assertEquals("점수 높은 순서", listOf("시계", "상의"), result.map { it.info.category })
    }

    @Test
    fun eyewear_usesItsLowerThreshold() {
        val eyewear = 7L
        val result = decode(
            Triple(eyewear, 0.42f, box(100f, 100f, 200f, 160f)),   // 안경: 0.4 이상이라 남는다 (다른 소품은 0.5)
            Triple(eyewear, 0.38f, box(600f, 100f, 700f, 160f)),   // 안경이라도 0.4 미만이면 버린다
            Triple(watch, 0.42f, box(100f, 900f, 200f, 960f))      // 다른 소품은 0.5 미만이라 버린다
        )
        assertEquals(listOf(eyewear.toInt()), result.map { it.classIndex })
    }

    @Test
    fun belowThreshold_isDropped() {
        assertTrue(decode(Triple(bottom, 0.39f, box(0f, 0f, 500f, 900f))).isEmpty())
    }

    @Test
    fun sameClassDuplicates_keepTheHigherScore() {
        val result = decode(
            Triple(bottom, 0.60f, box(100f, 800f, 500f, 1600f)),
            Triple(bottom, 0.90f, box(105f, 805f, 505f, 1605f))
        )
        assertEquals(1, result.size)
        assertEquals(0.90f, result.single().score, 0f)
    }

    @Test
    fun sameClassSeparateBoxes_areBothKept() {
        val result = decode(
            Triple(shoes, 0.8f, box(100f, 1700f, 300f, 1900f)),
            Triple(shoes, 0.7f, box(600f, 1700f, 800f, 1900f))
        )
        assertEquals(2, result.size)
    }

    @Test
    fun sameGarmentSeenAsTwoClasses_keepsTheHigherScore() {
        val result = decode(
            Triple(top, 0.50f, box(100f, 100f, 500f, 700f)),
            Triple(outer, 0.85f, box(102f, 98f, 502f, 702f))
        )
        assertEquals(listOf("아우터"), result.map { it.info.category })
    }

    @Test
    fun openJacketOverShirt_keepsBoth() {
        // 겉옷 안에 입은 셔츠는 박스가 훨씬 작아서 같은 옷으로 보지 않는다
        val result = decode(
            Triple(outer, 0.85f, box(100f, 100f, 700f, 900f)),
            Triple(top, 0.70f, box(300f, 200f, 500f, 600f))
        )
        assertEquals(setOf("아우터", "상의"), result.map { it.info.category }.toSet())
    }

    @Test
    fun accessoryOverlappingClothing_isNotMerged() {
        val result = decode(
            Triple(top, 0.8f, box(100f, 100f, 700f, 900f)),
            Triple(watch, 0.9f, box(100f, 100f, 700f, 900f))
        )
        assertEquals(2, result.size)
    }

    @Test
    fun boxes_areClampedToTheImage_andTinyOnesDropped() {
        val result = decode(
            Triple(top, 0.9f, box(-30f, -10f, 1200f, 800f)),
            Triple(shoes, 0.9f, box(10f, 10f, 12f, 12f))
        )
        val clamped = result.single()
        assertEquals(0f, clamped.left, 0f)
        assertEquals(0f, clamped.top, 0f)
        assertEquals(1000f, clamped.right, 0f)
        assertEquals(800f, clamped.bottom, 0f)
    }

    @Test
    fun unknownClassNumber_isIgnored() {
        assertTrue(decode(Triple(99L, 0.99f, box(0f, 0f, 500f, 500f))).isEmpty())
    }

    @Test
    fun publishedDetectorFormat_isTheOneTheAppUnderstands() {
        // 모델 입력/출력 구조를 바꿀 때는 이 값과 make_manifest.py 의 format 을 함께 올린다
        assertEquals("dfine-n-fashion-416-v2", com.jeoninhighschool.vstyle.ai.ResourceManifest.SUPPORTED_FORMATS["detector"])
    }

    @Test
    fun boxCheck_dropsOnlyWhatClipIsSureIsNotClothing() {
        assertTrue(DfineDecoder.isLikelyClothing(null))            // 확인하지 못하면 거르지 않는다
        assertTrue(DfineDecoder.isLikelyClothing(0.14f))           // 폰에서 본 검은 재킷
        assertTrue(DfineDecoder.isLikelyClothing(0.69f))
        assertTrue(!DfineDecoder.isLikelyClothing(0.84f))          // 폰에서 하의로 잘못 찾은 주황 의자(가구 0.84)
    }
}
