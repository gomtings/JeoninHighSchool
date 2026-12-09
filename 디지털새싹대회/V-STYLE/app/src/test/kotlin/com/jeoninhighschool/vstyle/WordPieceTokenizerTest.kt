package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.community.ToxicClassifier
import com.jeoninhighschool.vstyle.community.WordPieceTokenizer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WordPieceTokenizerTest {

    private val tokenizer = WordPieceTokenizer(File("src/test/resources/kcelectra_small_toxic_vocab.txt").readLines(Charsets.UTF_8))

    @Test
    fun `학습에 쓴 HuggingFace 토크나이저와 같은 토큰을 낸다`() {
        // src/test/resources/tokenizer_gold.json: KcELECTRA 토크나이저(BertTokenizer)로 만든 정답. 한글·영문·한자·이모지·전각 문자·긴 단어를 포함한다.
        val gold = Json.parseToJsonElement(File("src/test/resources/tokenizer_gold.json").readText(Charsets.UTF_8)).jsonArray
        assertTrue(gold.size >= 20)
        for (item in gold) {
            val text = item.jsonObject.getValue("text").jsonPrimitive.content
            val expected = item.jsonObject.getValue("ids").jsonArray.map { it.jsonPrimitive.content.toLong() }
            val actual = tokenizer.encode(ToxicClassifier.clean(text), 128).toList()
            assertEquals("입력: $text", expected, actual)
        }
    }

    @Test
    fun `길이가 넘으면 본문을 자르고 CLS와 SEP는 유지한다`() {
        val ids = tokenizer.encode("안녕 ".repeat(300), 16)
        assertEquals(16, ids.size)
        assertEquals(2L, ids.first())
        assertEquals(3L, ids.last())
    }

    @Test
    fun `학습 때와 같은 전처리를 한다`() {
        assertEquals("쪽팔려 서 못 함", ToxicClassifier.clean("''쪽팔려''' 서   못\n함"))
    }

    @Test
    fun `모델 설정 검사`() {
        val ok = ToxicClassifier.parseConfig("""{"format":"toxic-v1","max_len":128,"threshold":0.8,"balanced_threshold":0.5}""")
        assertNull(ToxicClassifier.problemWith(ok))
        assertEquals(0.8f, ok.threshold)

        assertNotNull(ToxicClassifier.problemWith(ToxicClassifier.parseConfig("""{"format":"toxic-v9","max_len":128,"threshold":0.8}""")))
        assertNotNull(ToxicClassifier.problemWith(ToxicClassifier.parseConfig("""{"format":"toxic-v1","max_len":128,"threshold":1.5}""")))
    }
}
