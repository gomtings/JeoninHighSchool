package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.community.ImageCheckModel
import com.jeoninhighschool.vstyle.community.PhotoVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

class ImageCheckTest {

    private val assetFile = File("src/main/assets/image_check.json")
    private val generatedFile = File("../tools/clip/out/image_check.json")

    private val outfit = floatArrayOf(1f, 0f, 0f, 0f)
    private val food = floatArrayOf(0f, 1f, 0f, 0f)
    private val unsafe = floatArrayOf(0f, 0f, 0f, 1f)

    /** 4차원짜리 가짜 분류 파일: 코디 e0, 음식 e1, 풍경 e2, 선정적 e3 */
    private fun json(unsafeThreshold: String = "0.55", offTopic: String = "0.6", skipOnTopic: Boolean = false, longEmbedding: Boolean = false): String {
        fun cls(id: String, kind: String, label: String, v: String) = """{"id":"$id","kind":"$kind","label":"$label","embedding":$v}"""
        val classes = listOfNotNull(
            if (skipOnTopic) null else cls("outfit", "ontopic", "코디 사진", "[1,0,0,0]"),
            cls("food", "offtopic", "음식 사진", if (longEmbedding) "[0,1,0,0,0]" else "[0,1,0,0]"),
            cls("scenery", "offtopic", "풍경 사진", "[0,0,1,0]"),
            cls("nudity", "unsafe", "선정적인 사진", "[0,0,0,1]")
        )
        return """{"dim":4,"thresholds":{"unsafe":$unsafeThreshold,"offTopic":$offTopic},"classes":[${classes.joinToString(",")}]}"""
    }

    private fun model(unsafeThreshold: String = "0.55") = ImageCheckModel.fromJson(json(unsafeThreshold))

    @Test
    fun `옷이 안 보이고 비주제로 보이면 주제 아님이고 이유를 말한다`() {
        val check = model().decide(listOf(food, food), hasClothes = false)
        assertEquals(PhotoVerdict.OFF_TOPIC, check.verdict)
        assertEquals("음식 사진", check.reason)
    }

    @Test
    fun `옷 인식이 옷을 찾았으면 CLIP이 비주제라고 해도 통과한다`() {
        assertEquals(PhotoVerdict.OK, model().decide(listOf(food, food), hasClothes = true).verdict)
    }

    @Test
    fun `코디 사진으로 보이면 통과한다`() {
        assertEquals(PhotoVerdict.OK, model().decide(listOf(outfit, outfit), hasClothes = false).verdict)
    }

    @Test
    fun `애매하면 막지 않고 통과시킨다`() {
        val half = 1f / Math.sqrt(2.0).toFloat()
        val ambiguous = floatArrayOf(half, half, 0f, 0f)   // 코디와 음식 사이
        assertEquals(PhotoVerdict.OK, model().decide(listOf(ambiguous, ambiguous), hasClothes = false).verdict)
    }

    @Test
    fun `위험으로 보이면 옷이 보여도 막는다`() {
        val check = model().decide(listOf(outfit, unsafe), hasClothes = true)
        assertEquals(PhotoVerdict.BLOCKED, check.verdict)
        assertEquals("선정적인 사진", check.reason)
    }

    @Test
    fun `위험 임계값이 1을 넘으면 꺼진 것이라 막지 않는다`() {
        val off = model(unsafeThreshold = "1.01")
        assertTrue(off.decide(listOf(unsafe, unsafe), hasClothes = false).verdict != PhotoVerdict.BLOCKED)
        assertEquals(PhotoVerdict.OK, off.decide(listOf(unsafe, unsafe), hasClothes = true).verdict)
    }

    @Test
    fun `CLIP이 없으면 옷 인식 결과만으로 판단한다`() {
        assertEquals(PhotoVerdict.OK, model().decide(null, hasClothes = true).verdict)
        val noClothes = model().decide(null, hasClothes = false)
        assertEquals(PhotoVerdict.OFF_TOPIC, noClothes.verdict)
        assertNull(noClothes.reason)
        assertEquals(PhotoVerdict.OFF_TOPIC, model().decide(emptyList(), hasClothes = false).verdict)
    }

    @Test
    fun `받은 파일은 올바를 때만 설치한다`() {
        assertNull(ImageCheckModel.problemWith(json()))
        assertNull(ImageCheckModel.problemWith(json(unsafeThreshold = "1.01")))   // 위험 판별을 끈 파일도 올바르다
        assertNotNull(ImageCheckModel.problemWith(json(skipOnTopic = true)))      // 코디 분류가 없음
        assertNotNull(ImageCheckModel.problemWith(json(offTopic = "1.5")))        // 주제 임계값 범위 밖
        assertNotNull(ImageCheckModel.problemWith(json(unsafeThreshold = "-0.2")))
        assertNotNull(ImageCheckModel.problemWith(json(longEmbedding = true)))    // 임베딩 길이가 다름
        assertNotNull(ImageCheckModel.problemWith("{ not json"))
        assertNotNull(ImageCheckModel.problemWith("""{"thresholds":{"unsafe":0.5,"offTopic":0.6}}"""))
    }

    @Test
    fun `앱에 내장된 파일은 올바르고 분류를 모두 갖췄다`() {
        val text = assetFile.readText(Charsets.UTF_8)
        assertNull(ImageCheckModel.problemWith(text))
        assertTrue(text.contains("\"ontopic\"") && text.contains("\"offtopic\"") && text.contains("\"unsafe\""))
        val unsafeThreshold = Json.parseToJsonElement(text).jsonObject
            .getValue("thresholds").jsonObject
            .getValue("unsafe").jsonPrimitive.content.toFloat()
        assertTrue("unsafe 차단이 활성화돼 있어야 합니다 (현재 $unsafeThreshold)", unsafeThreshold in 0f..1f)
    }

    @Test
    fun `앱 내장 파일과 생성 도구의 결과가 같다`() {
        assertEquals(
            "app/src/main/assets/image_check.json과 tools/clip/out/image_check.json이 다릅니다. 한쪽을 고쳤다면 다른 쪽에도 같은 내용을 복사하세요.",
            generatedFile.readText(Charsets.UTF_8).trim(),
            assetFile.readText(Charsets.UTF_8).trim()
        )
    }

    @Test
    fun `실제 사진 5장에서 앱의 판정이 PC 점검 결과와 같다`() {
        // src/test/resources/image_check_samples.json: PC에서 실제 사진 5장을 앱과 같은 방식으로 분석한 임베딩과 판정
        val model = ImageCheckModel.fromJson(assetFile.readText(Charsets.UTF_8))
        val samples = Json.parseToJsonElement(File("src/test/resources/image_check_samples.json").readText(Charsets.UTF_8))
            .jsonObject.getValue("samples").jsonArray
        assertEquals(5, samples.size)
        for (sample in samples) {
            val o = sample.jsonObject
            val views = (o.getValue("views") as JsonArray).map { view ->
                view.jsonArray.map { it.jsonPrimitive.content.toFloat() }.toFloatArray()
            }
            val expected = o.getValue("expectedWithoutClothes").jsonObject
            val name = o.getValue("name").jsonPrimitive.content
            val check = model.decide(views, hasClothes = false)
            assertEquals("$name 판정", expected.getValue("verdict").jsonPrimitive.content, check.verdict.name)
            val expectedReason = expected.getValue("reason").jsonPrimitive.content.takeIf { it != "null" }
            assertEquals("$name 이유", expectedReason, check.reason)
            // 옷 인식이 옷을 찾았다면 어느 사진이든 통과한다
            assertEquals("$name 옷 있음", PhotoVerdict.OK, model.decide(views, hasClothes = true).verdict)
        }
    }
}
