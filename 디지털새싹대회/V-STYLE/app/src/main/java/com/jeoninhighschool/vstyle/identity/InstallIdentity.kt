package com.jeoninhighschool.vstyle.identity

import android.content.Context
import kotlinx.coroutines.CancellationException
import java.util.UUID

/** 설치 ID가 저장되는 곳 하나 (Block Store, 앱 설정 파일 등) */
interface InstallIdBackend {
    suspend fun read(): String?
    suspend fun write(id: String)
}

/** 앱 안의 설정 파일. 구글 자동 백업에 포함되어, 백업을 켜 둔 기기에서는 재설치 때 복원된다. */
class PrefsInstallIdBackend(context: Context) : InstallIdBackend {
    private val prefs = context.applicationContext.getSharedPreferences("identity", Context.MODE_PRIVATE)
    override suspend fun read(): String? = prefs.getString(KEY, null)
    override suspend fun write(id: String) { prefs.edit().putString(KEY, id).apply() }

    private companion object { const val KEY = "install_id" }
}

/**
 * 기기 정보와 아무 관계 없는 랜덤 설치 ID.
 * 저장소를 앞에서부터 읽어 처음 나온 올바른 값을 쓰고, 없으면 새로 만든다.
 * 그 뒤 모든 저장소에 같은 값을 맞춰 둬서, 한쪽이 지워져도 다음 실행에서 되살아난다.
 * 저장소가 하나 실패해도(예: Play 서비스가 없는 기기) 앱은 그대로 동작한다.
 */
class InstallIdentity(
    private val backends: List<InstallIdBackend>,
    private val newId: () -> String = { UUID.randomUUID().toString() }
) {
    private var cached: String? = null

    suspend fun resolve(): String {
        cached?.let { return it }
        val found = backends.firstNotNullOfOrNull { backend -> attempt { backend.read() }?.takeIf(::isValid) }
        val id = found ?: newId()
        backends.forEach { backend ->
            if (attempt { backend.read() } != id) attempt { backend.write(id) }
        }
        cached = id
        return id
    }

    suspend fun nickname(): String = NicknameGenerator.fromId(resolve())

    private suspend fun <T> attempt(block: suspend () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

    companion object {
        private val UUID_FORMAT = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
        fun isValid(id: String): Boolean = UUID_FORMAT.matches(id)
    }
}
