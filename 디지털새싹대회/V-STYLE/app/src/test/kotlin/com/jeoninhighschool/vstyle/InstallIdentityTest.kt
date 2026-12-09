package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.identity.InstallIdBackend
import com.jeoninhighschool.vstyle.identity.InstallIdentity
import com.jeoninhighschool.vstyle.identity.NicknameGenerator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallIdentityTest {

    private class FakeBackend(var stored: String? = null, val broken: Boolean = false) : InstallIdBackend {
        override suspend fun read(): String? {
            if (broken) error("Play 서비스 없음")
            return stored
        }
        override suspend fun write(id: String) {
            if (broken) error("Play 서비스 없음")
            stored = id
        }
    }

    private val sampleId = "123e4567-e89b-42d3-a456-426614174000"

    @Test
    fun `저장된 ID가 없으면 새로 만들어 모든 저장소에 맞춰 둔다`() = runBlocking {
        val a = FakeBackend()
        val b = FakeBackend()
        val id = InstallIdentity(listOf(a, b)) { sampleId }.resolve()
        assertEquals(sampleId, id)
        assertEquals(sampleId, a.stored)
        assertEquals(sampleId, b.stored)
    }

    @Test
    fun `재설치로 한쪽만 남아 있으면 그 값을 쓰고 비어 있던 쪽을 복구한다`() = runBlocking {
        val blockStore = FakeBackend(sampleId)
        val prefs = FakeBackend(null)
        val id = InstallIdentity(listOf(blockStore, prefs)) { "새로-만들면-안-됨" }.resolve()
        assertEquals(sampleId, id)
        assertEquals(sampleId, prefs.stored)
    }

    @Test
    fun `앞 저장소가 고장나도 다음 저장소로 동작한다`() = runBlocking {
        val prefs = FakeBackend(sampleId)
        val id = InstallIdentity(listOf(FakeBackend(broken = true), prefs)).resolve()
        assertEquals(sampleId, id)
    }

    @Test
    fun `모든 저장소가 고장나도 ID는 만들어진다`() = runBlocking {
        val id = InstallIdentity(listOf(FakeBackend(broken = true))) { sampleId }.resolve()
        assertEquals(sampleId, id)
    }

    @Test
    fun `형식이 올바르지 않은 저장값은 버리고 새로 만든다`() = runBlocking {
        val a = FakeBackend("엉뚱한-값")
        val id = InstallIdentity(listOf(a)) { sampleId }.resolve()
        assertEquals(sampleId, id)
        assertEquals(sampleId, a.stored)
    }

    @Test
    fun `같은 ID에서는 항상 같은 닉네임이 나온다`() {
        assertEquals(NicknameGenerator.fromId(sampleId), NicknameGenerator.fromId(sampleId))
    }

    @Test
    fun `닉네임은 서버가 받는 길이 안이고 번호로 끝난다`() {
        val nickname = NicknameGenerator.fromId(sampleId)
        assertTrue(nickname.length in 2..30)
        assertTrue(Regex(""".+ \d{4}$""").matches(nickname))
    }
}
