package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.tag.TagCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TagCodecTest {

    @Test
    fun encodeAndParseItemUriRoundTrip() {
        val uri = TagCodec.encodeItemUri(42L)
        assertEquals("vstyle://item/42", uri)
        assertEquals(42L, TagCodec.parseItemId(uri))
        assertEquals(42L, TagCodec.parseItemId("  VSTYLE://ITEM/42  "))
    }

    @Test
    fun parseItemIdRejectsInvalidUris() {
        assertNull(TagCodec.parseItemId(null))
        assertNull(TagCodec.parseItemId(""))
        assertNull(TagCodec.parseItemId("https://example.com/item/42"))
        assertNull(TagCodec.parseItemId("vstyle://other/42"))
        assertNull(TagCodec.parseItemId("vstyle://item/0"))
        assertNull(TagCodec.parseItemId("vstyle://item/-3"))
        assertNull(TagCodec.parseItemId("vstyle://item/abc"))
    }

    @Test
    fun qrMatrixRoundTripsThroughBothRgbAndLuminanceDecoders() {
        val payload = TagCodec.encodeItemUri(108L)
        val matrix = TagCodec.generateQrMatrix(payload, sizePx = 256)
        val width = matrix.width
        val height = matrix.height

        val rgb = IntArray(width * height)
        val luminance = ByteArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                val black = matrix[x, y]
                rgb[offset + x] = if (black) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
                luminance[offset + x] = if (black) 0x10.toByte() else 0xF0.toByte()
            }
        }

        assertEquals(payload, TagCodec.decodeQrFromRgbPixels(rgb, width, height))
        assertEquals(payload, TagCodec.decodeQrFromLuminance(luminance, width, height))
    }

    @Test
    fun validateTagRequestEnforcesFieldsAndConsent() {
        assertNotNull(TagCodec.validateTagRequest("홍길동", "010-1234-5678", "서울시 강남구 테헤란로 1", "", 5, consent = false))
        assertNotNull(TagCodec.validateTagRequest("", "010-1234-5678", "서울시 강남구 테헤란로 1", "", 5, consent = true))
        assertNotNull(TagCodec.validateTagRequest("홍길동", "abc", "서울시 강남구 테헤란로 1", "", 5, consent = true))
        assertNotNull(TagCodec.validateTagRequest("홍길동", "010-1234-5678", "서울", "", 5, consent = true))
        assertNotNull(TagCodec.validateTagRequest("홍길동", "010-1234-5678", "서울시 강남구 테헤란로 1", "", 0, consent = true))
        assertNotNull(TagCodec.validateTagRequest("홍길동", "010-1234-5678", "서울시 강남구 테헤란로 1", "", 51, consent = true))

        assertNull(TagCodec.validateTagRequest("홍길동", "010-1234-5678", "서울시 강남구 테헤란로 1", "점자 스티커 희망", 5, consent = true))
    }
}
