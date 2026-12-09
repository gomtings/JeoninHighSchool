package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.speech.SupertonicTextProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer

class SupertonicTextProcessorTest {

    @Test
    fun preprocessTextNormalizesStripsEmojisAndWrapsKoreanTag() {
        val out = SupertonicTextProcessor.preprocessText("  ✨ 내일 데이트 코디 추천해 드릴게요 😊 ", "ko")
        val expectedInner = Normalizer.normalize("내일 데이트 코디 추천해 드릴게요.", Normalizer.Form.NFKD)
        assertEquals("<ko>$expectedInner</ko>", out)
        assertEquals("", SupertonicTextProcessor.preprocessText("✨ 😊  ", "ko"))
    }

    @Test
    fun chunkTextSplitsLongKoreanSentencesUnderMaxLen() {
        val longText = "내일 데이트에는 네이비 블레이저와 아이보리 셔츠를 입고 " +
            "베이지 치노 팬츠를 매치하면 깔끔하고 단정한 인상을 줄 수 있어서 추천드려요 " +
            "여기에 브라운 로퍼를 신으면 전체적인 색감 균형이 아주 잘 맞습니다."
        val chunks = SupertonicTextProcessor.chunkText(longText, maxLen = 60)
        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.length <= 60 })

        // maxLen(10) 경계(index 9~10)에 이모지 서로게이트 페어가 걸쳐도 반쪽으로 자르지 않는다
        val emojiBoundary = "가나다라마바사아자😊차카타파하"
        val emojiChunks = SupertonicTextProcessor.chunkText(emojiBoundary, maxLen = 10)
        assertTrue(emojiChunks.none { chunk ->
            chunk.any { Character.isSurrogate(it) } && chunk.indices.any { i ->
                Character.isHighSurrogate(chunk[i]) && (i + 1 >= chunk.length || !Character.isLowSurrogate(chunk[i + 1])) ||
                    Character.isLowSurrogate(chunk[i]) && (i == 0 || !Character.isHighSurrogate(chunk[i - 1]))
            }
        })
    }

    @Test
    fun encodeSkipsUnmappedCodepointsInsteadOfEmittingMinusOne() {
        val indexer = IntArray(256) { -1 }
        indexer['<'.code] = 1
        indexer['k'.code] = 2
        indexer['o'.code] = 3
        indexer['>'.code] = 4
        indexer['/'.code] = 5
        indexer['a'.code] = 10
        indexer['.'.code] = 20

        val ids = SupertonicTextProcessor.encode("<ko>a가.</ko>", indexer)
        // '가'는 256 범위 밖이므로 안전하게 건너뛴다
        assertArrayEquals(longArrayOf(1, 2, 3, 4, 10, 20, 1, 5, 2, 3, 4), ids)
    }

    @Test
    fun parseConfigAndVoiceStyleValidateDimensions() {
        val cfg = SupertonicTextProcessor.parseConfig(
            """{"ae":{"sample_rate":44100,"base_chunk_size":512},"ttl":{"chunk_compress_factor":6,"latent_dim":24}}"""
        )
        assertEquals(44100, cfg.ae.sample_rate)
        assertEquals(6, cfg.ttl.chunk_compress_factor)
        assertEquals(15, SupertonicTextProcessor.latentLength(1.0f, 44100, 512, 6))

        val style = SupertonicTextProcessor.parseVoiceStyle(
            """{"style_ttl":{"dims":[1,2,2],"data":[[[0.1,0.2],[0.3,0.4]]]},"style_dp":{"dims":[1,1,2],"data":[[[0.5,0.6]]]}}"""
        )
        assertArrayEquals(longArrayOf(1, 2, 2), style.ttlDims)
        assertArrayEquals(floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f), style.ttlFlat, 1e-6f)
        assertArrayEquals(longArrayOf(1, 1, 2), style.dpDims)
        assertArrayEquals(floatArrayOf(0.5f, 0.6f), style.dpFlat, 1e-6f)
    }
}
