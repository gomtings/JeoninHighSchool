package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.community.ProfanityFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProfanityFilterTest {

    private val assetFile = File("src/main/assets/profanity.json")
    private val serverFile = File("../server/profanity.json")
    private val filter = ProfanityFilter.fromJson(assetFile.readText(Charsets.UTF_8))

    @Test
    fun `앱 사전과 서버 사전이 같다`() {
        // 파일을 받은 환경에 따라 줄바꿈 문자가 달라도(CRLF/LF) 내용이 같으면 같은 사전이다
        fun normalized(file: java.io.File) = file.readText(Charsets.UTF_8).replace("\r\n", "\n").trim()
        assertEquals(
            "앱(assets/profanity.json)과 서버(server/profanity.json)의 사전이 다릅니다. 한쪽을 고쳤다면 다른 쪽에도 같은 내용을 복사하세요.",
            normalized(serverFile),
            normalized(assetFile)
        )
    }

    @Test
    fun `비속어는 걸리고 점수는 1점이다`() {
        assertEquals(1.0f, filter.penalty("이 옷 시발 별로네"))
    }

    @Test
    fun `띄어 쓰거나 기호를 끼워도 걸린다`() {
        assertTrue(filter.isProfane("시 발"))
        assertTrue(filter.isProfane("시.발"))
        assertTrue(filter.isProfane("ㅅㅂ"))
    }

    @Test
    fun `문자 사이에 숫자를 끼워도 걸린다`() {
        assertTrue(filter.isProfane("시1발"))
        assertTrue(filter.isProfane("ㅅ1ㅂ"))
        assertTrue(filter.isProfane("ㅂ1신"))
    }

    @Test
    fun `장음이나 반복 문자를 늘려도 걸린다`() {
        assertTrue(filter.isProfane("시이이발"))
        assertTrue(filter.isProfane("꺼어어어져"))
        assertTrue(filter.isProfane("개애애새끼"))
        assertTrue(filter.isProfane("미친노오오옴"))
    }

    @Test
    fun `영타로 쓴 욕설도 걸린다`() {
        assertTrue(filter.isProfane("tlqkf"))
        assertTrue(filter.isProfane("wlsEk"))
        assertTrue(filter.isProfane("qudtls"))
    }

    @Test
    fun `영문 비속어 및 리트(Leet) 변형도 걸린다`() {
        assertTrue(filter.isProfane("what the fuck is this"))
        assertTrue(filter.isProfane("b1tch"))
        assertTrue(filter.isProfane("sh1t"))
        assertTrue(filter.isProfane("a\$\$hole"))
        assertTrue(filter.isProfane("fuuuuck"))
        assertTrue(filter.isProfane("shiiiit"))
        assertTrue(filter.isProfane("stfu"))
    }

    @Test
    fun `화이트리스트 단어가 포함된 정상 문장은 통과한다`() {
        assertFalse(filter.isProfane("새로운 시작의 시발점이 되길 바랍니다"))
        assertFalse(filter.isProfane("봄에 피는 개나리가 참 예쁘네요"))
        assertFalse(filter.isProfane("이건 제 개인적인 코디 의견입니다"))
        assertFalse(filter.isProfane("This classic coat looks fantastic"))
        assertFalse(filter.isProfane("I love these dark sunglasses"))
        assertFalse(filter.isProfane("Hello everyone"))
    }

    @Test
    fun `즉시 차단 표현은 1점 반이다`() {
        assertEquals(1.5f, filter.penalty("아직도 이런 옷을 입냐?"))
    }

    @Test
    fun `숫자 18이 들어간 정상 문장은 통과한다`() {
        assertFalse(filter.isProfane("오늘은 18도라 가디건이면 충분해요"))
        assertFalse(filter.isProfane("트렌치코트가 정말 잘 어울려요"))
    }

    @Test
    fun `서버에서 받은 사전은 올바를 때만 설치한다`() {
        assertEquals(null, ProfanityFilter.problemWith(assetFile.readText(Charsets.UTF_8)))
        // 비속어가 모두 통과하게 되는 빈 사전, 깨진 파일, 필요한 목록이 없는 파일은 거른다
        assertTrue(ProfanityFilter.problemWith("""{"general": [], "immediate": []}""") != null)
        assertTrue(ProfanityFilter.problemWith("""{"general": ["시발", " "], "immediate": []}""") != null)
        assertTrue(ProfanityFilter.problemWith("{ not json") != null)
        assertTrue(ProfanityFilter.problemWith("""{"general": ["시발"]}""") != null)
    }

    @Test
    fun `사전을 못 읽으면 아무것도 막지 않는다`() {
        assertFalse(ProfanityFilter(emptyList(), emptyList()).isProfane("시발"))
    }
}
