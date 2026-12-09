package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.community.CommunityApi
import com.jeoninhighschool.vstyle.community.ImagePrep
import com.jeoninhighschool.vstyle.community.MultipartBody
import com.jeoninhighschool.vstyle.identity.InstallIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CommunityImageTest {

    private val api = CommunityApi("https://files.example.com/app/db/", InstallIdentity(emptyList()))

    @Test
    fun `큰 사진은 긴 변 1280으로 줄이고 비율을 지킨다`() {
        assertEquals(1280 to 853, ImagePrep.targetSize(3000, 2000))
        assertEquals(853 to 1280, ImagePrep.targetSize(2000, 3000))
        assertEquals(1280 to 1, ImagePrep.targetSize(1281, 1))
    }

    @Test
    fun `작은 사진은 키우지 않는다`() {
        assertEquals(800 to 600, ImagePrep.targetSize(800, 600))
        assertEquals(1280 to 720, ImagePrep.targetSize(1280, 720))
    }

    @Test
    fun `사진 주소는 api 폴더 기준으로 이어 붙인다`() {
        assertEquals("https://files.example.com/app/db/uploads/a.jpg", api.resolveImageUrl("uploads/a.jpg"))
        assertEquals("https://files.example.com/app/db/uploads/a.jpg", api.resolveImageUrl("/uploads/a.jpg"))
        assertEquals("https://cdn.example.com/a.jpg", api.resolveImageUrl("https://cdn.example.com/a.jpg"))
    }

    @Test
    fun `https가 아닌 사진 주소와 빈 값은 쓰지 않는다`() {
        assertNull(api.resolveImageUrl("http://cdn.example.com/a.jpg"))
        assertNull(api.resolveImageUrl(null))
        assertNull(api.resolveImageUrl(""))
        assertNull(CommunityApi("http://insecure.example.com/db", InstallIdentity(emptyList())).resolveImageUrl("uploads/a.jpg"))
    }

    @Test
    fun `multipart 본문은 글자 항목과 파일과 끝 표시를 담는다`() {
        val photo = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val form = MultipartBody("BOUNDARY")
            .field("content", "오늘 트렌치코트")
            .file("image", "photo.jpg", "image/jpeg", photo)
        val bytes = form.build()
        val text = bytes.toString(Charsets.ISO_8859_1)

        assertEquals("multipart/form-data; boundary=BOUNDARY", form.contentType)
        assertTrue(text.contains("Content-Disposition: form-data; name=\"content\""))
        assertTrue(String(bytes, Charsets.UTF_8).contains("오늘 트렌치코트"))
        assertTrue(text.contains("name=\"image\"; filename=\"photo.jpg\""))
        assertTrue(text.contains("Content-Type: image/jpeg"))
        assertTrue(text.endsWith("--BOUNDARY--\r\n"))
        // 사진 바이트가 그대로 들어 있다
        assertTrue(indexOf(bytes, photo) > 0)
    }

    @Test
    fun `sample multipart 파일을 만들어 서버 PHP가 읽는지 확인할 수 있다`() {
        // 선택 사항: 서버 쪽 호환 점검용 파일. 테스트 자체는 항상 통과한다.
        val photo = ByteArray(2000) { (it % 251).toByte() }
        val form = MultipartBody("SAMPLEBOUNDARY")
            .field("content", "한글 본문 test 123")
            .field("image_alt", "베이지 트렌치코트")
            .file("image", "photo.jpg", "image/jpeg", photo)
        val dir = File("build/tmp").apply { mkdirs() }
        File(dir, "multipart_sample.bin").writeBytes(form.build())
        File(dir, "multipart_sample.ctype").writeText(form.contentType)
        assertTrue(File(dir, "multipart_sample.bin").length() > photo.size)
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
