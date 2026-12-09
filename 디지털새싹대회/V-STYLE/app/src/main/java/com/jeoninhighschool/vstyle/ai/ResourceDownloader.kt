package com.jeoninhighschool.vstyle.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext

/**
 * 서버에서 파일 하나를 내려받는다. 받다 만 부분이 있으면 이어받고, [expectedSha256]이 있으면 다 받은 뒤 검사한다.
 * Android에 의존하지 않아 단위 테스트에서 로컬 서버로 검증한다.
 */
object ResourceDownloader {

    /** 성공하면 [ok]가 true. 실패하면 [message]에 이유가 들어 있다. */
    class Outcome(val ok: Boolean, val message: String? = null)

    private const val PROGRESS_STEP_BYTES = 256 * 1024L

    /** 받다 만 부분을 담는 파일. 중단되거나 실패해도 남겨 두었다가 다음에 이어받는다. */
    fun partialFile(target: File): File = File(target.parentFile, "${target.name}.tmp")

    /**
     * [url]의 파일을 [target]으로 받는다. [onProgress]는 (지금까지 받은 바이트, 전체 바이트)이고 전체 크기를 모르면 -1이다.
     * 호출한 코루틴이 취소되면 받던 것을 멈추고 CancellationException을 다시 던지며, 받은 부분은 남겨 둔다.
     * 검사에 실패한 파일(SHA-256 불일치)은 이어받아도 소용없으므로 지운다.
     */
    suspend fun download(
        url: String,
        target: File,
        expectedSha256: String? = null,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
    ): Outcome = withContext(Dispatchers.IO) {
        val temp = partialFile(target)
        target.parentFile?.mkdirs()
        var conn: HttpURLConnection? = null
        try {
            val alreadyDownloaded = if (temp.exists()) temp.length() else 0L
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                if (alreadyDownloaded > 0) setRequestProperty("Range", "bytes=$alreadyDownloaded-")
            }

            val code = conn.responseCode
            val resuming = code == HttpURLConnection.HTTP_PARTIAL
            if (code != HttpURLConnection.HTTP_OK && !resuming) {
                // 받은 부분이 서버 파일과 맞지 않으면(범위 오류) 다음 시도에서 처음부터 받는다
                if (code == 416) temp.delete()
                return@withContext Outcome(false, "HTTP $code")
            }

            // 서버가 Range를 무시하고 200으로 전체를 보내면 처음부터 다시 쓴다
            val startOffset = if (resuming) alreadyDownloaded else 0L
            val totalBytes = if (conn.contentLengthLong > 0) startOffset + conn.contentLengthLong else -1L
            var done = startOffset
            var lastReported = startOffset
            onProgress(done, totalBytes)

            conn.inputStream.use { input ->
                FileOutputStream(temp, resuming).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        coroutineContext.ensureActive()
                        output.write(buffer, 0, read)
                        done += read
                        if (done - lastReported >= PROGRESS_STEP_BYTES) {
                            lastReported = done
                            onProgress(done, totalBytes)
                        }
                    }
                }
            }
            onProgress(done, totalBytes)

            if (totalBytes > 0 && temp.length() != totalBytes) {
                return@withContext Outcome(false, "중간에 끊겼어요: ${temp.length()} / $totalBytes")
            }
            if (temp.length() == 0L) return@withContext Outcome(false, "빈 파일이에요")

            if (expectedSha256 != null) {
                val actual = sha256(temp)
                if (!actual.equals(expectedSha256, ignoreCase = true)) {
                    temp.delete()
                    return@withContext Outcome(false, "SHA-256이 달라요 (받은 값 $actual)")
                }
            }

            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) return@withContext Outcome(false, "받은 파일의 이름을 바꾸지 못했어요")
            Outcome(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 받은 부분(.tmp)은 이어받기를 위해 남겨 둔다
            Outcome(false, e.toString())
        } finally {
            conn?.disconnect()
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
