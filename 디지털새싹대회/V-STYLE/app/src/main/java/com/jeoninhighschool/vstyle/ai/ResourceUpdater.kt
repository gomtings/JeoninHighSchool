package com.jeoninhighschool.vstyle.ai

import com.jeoninhighschool.vstyle.ai.ResourceManifest.ResourceFile
import com.jeoninhighschool.vstyle.ai.ResourceManifest.ResourceGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 서버의 매니페스트를 읽어 리소스를 최신으로 맞춘다. Android에 의존하지 않아 로컬 서버로 단위 테스트한다.
 *
 * - 설치된 파일의 SHA-256이 매니페스트와 다르면 업데이트한다. (버전 번호가 아니라 해시 비교라 이전 파일로 되돌리는 롤백도 된다)
 * - 새 버전은 임시 폴더에 모두 받아 해시와 [update]의 검사를 통과한 뒤 한 번에 교체한다. 실패하면 지금 쓰던 것이 그대로 남는다.
 * - 받던 도중에 앱이 꺼져도 임시 폴더에 남은 부분부터 이어받는다. 목표 파일이 바뀌었으면 낡은 부분은 버린다.
 */
class ResourceUpdater(
    private val store: ResourceStore,
    private val manifestUrl: String,
    /** 매니페스트에 url이 없는 파일을 받을 기본 폴더 주소(끝에 /). 인자는 묶음 이름. */
    private val baseUrlFor: (group: String) -> String,
    private val allowHttp: Boolean = false
) {
    enum class State { UP_TO_DATE, MISSING, OUTDATED }

    /** 마지막 실패 이유. 로그에 남기는 용도다. */
    var lastError: String? = null
        private set

    private companion object {
        // 이보다 큰 파일은 처음 한 번 해시를 계산하는 데 오래 걸리므로, 예전 방식으로 받은 파일은 크기만 비교한다
        const val LEGACY_HASH_LIMIT_BYTES = 200L * 1024 * 1024
        const val STAGING_MARKER = ".target"
    }

    fun usableGroup(manifest: ResourceManifest, name: String): ResourceGroup? = manifest.usableGroup(name, allowHttp)

    /**
     * 매니페스트를 가져온다. 마지막으로 받은 것과 같으면(ETag) 서버가 304로 답해 저장해 둔 것을 쓴다.
     * 서버에 닿지 않거나 올바르지 않으면 null이고 이유는 [lastError]에 남는다.
     */
    suspend fun fetchManifest(): ResourceManifest? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val cached = store.manifestFile.takeIf { it.exists() }
            conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                store.manifestEtag?.takeIf { cached != null }?.let { setRequestProperty("If-None-Match", it) }
            }
            when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> cached?.let { ResourceManifest.check(it.readText()).manifest }
                HttpURLConnection.HTTP_OK -> {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    val checked = ResourceManifest.check(text)
                    if (checked.manifest == null) {
                        lastError = "서버의 리소스 목록이 올바르지 않아요: ${checked.problems}"
                        null
                    } else {
                        store.manifestFile.parentFile?.mkdirs()
                        store.manifestFile.writeText(text)
                        store.manifestEtag = conn.getHeaderField("ETag")
                        checked.manifest
                    }
                }
                else -> {
                    lastError = "리소스 목록을 받지 못했어요: HTTP $code"
                    null
                }
            }
        } catch (e: Exception) {
            lastError = "리소스 서버에 연결하지 못했어요: $e"
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun state(name: String, group: ResourceGroup): State {
        if (store.currentDir(name) == null) return State.MISSING
        val upToDate = group.files.all { file ->
            store.file(name, file.name) != null && store.installedSha(name, file.name).equals(file.sha256, ignoreCase = true)
        }
        return if (upToDate) State.UP_TO_DATE else State.OUTDATED
    }

    /** 설치된 묶음의 버전. 설치 폴더 이름이 "버전-해시"라서 거기서 읽는다. 설치되지 않았으면 null. */
    fun installedVersion(name: String): String? = store.currentDir(name)?.name?.substringBeforeLast('-')

    /** 설치된 묶음의 파일 크기 합. */
    fun installedBytes(name: String): Long = store.files(name).sumOf { it.length() }

    /** 앱 정보 화면에 보여 줄 묶음 상태. [group]이 null이면 서버의 목록을 받지 못한 것이다. */
    fun status(name: String, group: ResourceGroup?): ResourceStatus = when {
        store.currentDir(name) == null -> ResourceStatus.NOT_INSTALLED
        group == null -> ResourceStatus.UNVERIFIED
        state(name, group) == State.UP_TO_DATE -> ResourceStatus.UP_TO_DATE
        else -> ResourceStatus.UPDATE_AVAILABLE
    }

    /** 더 받아야 하는 바이트 수. 임시 폴더에 받아 둔 부분은 뺀다. */
    fun remainingBytes(name: String, group: ResourceGroup): Long {
        if (state(name, group) == State.UP_TO_DATE) return 0L
        val stage = store.stagingDir(name)
        val marker = File(stage, STAGING_MARKER)
        val reusable = marker.exists() && marker.readText() == targetId(group)
        return group.files.sumOf { file -> file.size - if (reusable) stagedBytes(stage, file) else 0L }
    }

    /**
     * [group]의 파일을 모두 받아 설치한다. [validate]는 받은 파일(이름 -> 임시 파일)을 설치하기 전에 검사하고,
     * 문제가 있으면 그 이유를 돌려준다(null이면 통과). [onProgress]는 (지금까지 받은 바이트, 받아야 할 전체 바이트)이다.
     * [onFile]은 파일을 하나씩 처리하기 시작할 때 그 파일의 순번(0부터)으로 불린다. 이미 받아 둔 파일도 순번은 센다.
     * 호출한 코루틴이 취소되면 받던 것을 멈추고 임시 폴더는 그대로 둔다.
     */
    suspend fun update(
        name: String,
        group: ResourceGroup,
        validate: (Map<String, File>) -> String? = { null },
        onFile: (index: Int) -> Unit = {},
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
    ): ResourceDownloader.Outcome {
        val stage = store.stagingDir(name)
        val marker = File(stage, STAGING_MARKER)
        // 이전에 받다 만 것이 다른 버전이면 이어받아도 해시가 맞지 않으므로 버린다
        if (marker.exists() && marker.readText() != targetId(group)) stage.deleteRecursively()
        stage.mkdirs()
        marker.writeText(targetId(group))

        val total = remainingBytes(name, group).coerceAtLeast(1L)
        var finished = 0L
        val staged = mutableMapOf<String, File>()
        for ((index, file) in group.files.withIndex()) {
            onFile(index)
            val target = File(stage, file.name)
            staged[file.name] = target
            // 받아서 해시 검사까지 끝나면 최종 이름으로 바뀌므로, 최종 이름의 파일은 이미 검증된 것이다
            if (target.exists() && target.length() == file.size) continue

            val before = stagedBytes(stage, file)
            val outcome = ResourceDownloader.download(urlOf(name, file), target, file.sha256) { done, _ ->
                onProgress(finished + done - before, total)
            }
            if (!outcome.ok) {
                lastError = "${file.name}: ${outcome.message}"
                return outcome
            }
            finished += file.size - before
        }

        validate(staged)?.let { problem ->
            stage.deleteRecursively()
            lastError = "$name: $problem"
            return ResourceDownloader.Outcome(false, problem)
        }

        install(name, group, staged)
        stage.deleteRecursively()
        return ResourceDownloader.Outcome(true)
    }

    /**
     * 예전 방식으로 받아 둔 파일([legacy]: 이름 -> 파일)이 매니페스트와 같으면 다시 받지 않고 새 위치로 옮겨 쓴다.
     * 이미 설치된 묶음이거나 파일이 하나라도 다르면 아무것도 하지 않고 false.
     */
    fun adoptLegacy(name: String, group: ResourceGroup, legacy: Map<String, File>): Boolean {
        if (state(name, group) != State.MISSING) return false
        val matches = group.files.all { file ->
            val candidate = legacy[file.name]
            candidate != null && candidate.isFile && candidate.length() == file.size &&
                (file.size > LEGACY_HASH_LIMIT_BYTES || ResourceDownloader.sha256(candidate).equals(file.sha256, ignoreCase = true))
        }
        if (!matches) return false
        install(name, group, group.files.associate { it.name to legacy.getValue(it.name) })
        return true
    }

    private fun install(name: String, group: ResourceGroup, sources: Map<String, File>) {
        val dirName = dirNameOf(group)
        val dir = File(store.root, "$name/$dirName")
        dir.deleteRecursively()
        dir.mkdirs()
        for ((fileName, source) in sources) {
            val target = File(dir, fileName)
            if (!source.renameTo(target)) {
                source.copyTo(target, overwrite = true)
                source.delete()
            }
        }
        store.commit(name, dirName, group.files.associate { it.name to it.sha256 })
    }

    private fun urlOf(name: String, file: ResourceFile): String = file.url ?: (baseUrlFor(name) + file.name)

    private fun stagedBytes(stage: File, file: ResourceFile): Long {
        val done = File(stage, file.name)
        val partial = ResourceDownloader.partialFile(done)
        return when {
            done.exists() -> done.length()
            partial.exists() -> partial.length()
            else -> 0L
        }
    }

    /** 받으려는 파일 묶음을 식별하는 값. 임시 폴더가 같은 목표를 위한 것인지 확인하는 데 쓴다. */
    private fun targetId(group: ResourceGroup): String =
        group.files.joinToString(",") { "${it.name}:${it.sha256.lowercase()}" }

    /** 내용이 같은 묶음은 같은 폴더 이름이 되고, 하나라도 다르면 다른 이름이 된다. */
    private fun dirNameOf(group: ResourceGroup): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(targetId(group).toByteArray())
        val version = group.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return "$version-${digest.take(4).joinToString("") { "%02x".format(it) }}"
    }
}
