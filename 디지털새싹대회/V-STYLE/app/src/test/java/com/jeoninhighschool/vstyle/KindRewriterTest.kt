package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.community.KindRewriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KindRewriterTest {

    @Test
    fun `parseResponse strips quotes and prefixes`() {
        val raw = "제안: \"색상 톤을 조금 더 부드럽게 맞춰 보시면 더 잘 어울릴 것 같아요!\""
        val parsed = KindRewriter.parseResponse(raw, "색깔 진짜 촌스럽네")
        assertEquals("색상 톤을 조금 더 부드럽게 맞춰 보시면 더 잘 어울릴 것 같아요!", parsed)
    }

    @Test
    fun `parseResponse rejects identical or blank output`() {
        assertNull(KindRewriter.parseResponse("   ", "옷이 별로네요"))
        assertNull(KindRewriter.parseResponse("옷이 별로네요", "옷이 별로네요"))
        assertNull(KindRewriter.parseResponse("짧", "옷이 별로네요"))
    }

    @Test
    fun `parseResponse rejects overly long output`() {
        val tooLong = "가".repeat(150)
        assertNull(KindRewriter.parseResponse(tooLong, "별로"))
    }

    @Test
    fun `fallbackRewrite adapts to garment cues`() {
        val colorMsg = KindRewriter.fallbackRewrite("색깔이 너무 촌스러워요")
        assertTrue(colorMsg.contains("색상"))

        val pantsMsg = KindRewriter.fallbackRewrite("바지 핏이 이상하네")
        assertTrue(pantsMsg.contains("하의"))

        val genericMsg = KindRewriter.fallbackRewrite("옷 꼬라지 왜 저래")
        assertTrue(genericMsg.contains("개성"))
    }

    @Test
    fun `buildPrompt wraps original in delimiters`() {
        val prompt = KindRewriter.buildPrompt("테스트 문장")
        assertTrue(prompt.contains("<원문>"))
        assertTrue(prompt.contains("</원문>"))
        assertTrue(prompt.contains("테스트 문장"))
    }

    @Test
    fun `fallbackSuggestion marks byAi false`() {
        val s = KindRewriter.fallbackSuggestion("옷이 이상해요")
        assertNotNull(s.suggestion)
        assertFalse(s.byAi)
        assertEquals("옷이 이상해요", s.original)
    }
}
