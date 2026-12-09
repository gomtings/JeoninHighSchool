package com.jeoninhighschool.vstyle.ai

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * LiteRT-LM으로 Gemma(.litertlm)를 실행한다. 텍스트만, 또는 이미지 한 장과 텍스트를 함께 넣을 수 있다.
 *
 * 엔진은 초기화에 시간이 걸리고 메모리를 많이 쓰므로 한 번 만든 뒤 재사용하고, 일정 시간 쓰지 않으면 닫는다.
 * GPU로 초기화하지 못하면 CPU로 다시 시도한다.
 */
@OptIn(ExperimentalApi::class)
internal class GemmaRuntime(
    private val context: Context,
    private val modelFile: () -> File
) {
    private companion object {
        const val TAG = "GemmaRuntime"
        // 미리 만들어 둔 엔진이 곧바로 닫히지 않도록 넉넉하게 둔다. 2GB 모델이 메모리를 차지하므로 너무 길게 두지는 않는다.
        const val IDLE_CLOSE_MS = 180_000L
        const val MAX_OUTPUT_TOKENS = 256

        // 백엔드 시도 순서. 앞의 것이 초기화에 실패하면 다음 것으로 넘어간다.
        // 서버의 Gemma 파일은 CPU/GPU 공용(gemma-4-E2B-it)이다. GPU 전용 변형(-gpu, vision-gpu)은 CPU로 열리지 않는다
        // ("tf_lite_prefill_decode not found"). Galaxy Z Flip7(Exynos 2500)에서 재 보니 GPU가 CPU보다 응답이 약 2배 빨라서
        // (텍스트 6.6~8.5초 대 10.6~15.4초, 사진 7.5초 대 18.3초) GPU를 먼저 시도한다.
        val BACKEND_ORDER = listOf("GPU", "CPU")
    }

    init {
        // 토큰 속도 측정을 켠다 (logSpeed에서 읽는다)
        ExperimentalFlags.enableBenchmark = true
        // 추측 디코딩(MTP). 모델 파일에 들어 있는 작은 초안 모델이 토큰을 미리 맞히고 본 모델이 한 번에 검증한다.
        // 엔진을 만들기 전에 켜야 한다. 속도가 오히려 떨어지면 이 줄을 끈다.
        ExperimentalFlags.enableSpeculativeDecoding = true
    }

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var engine: Engine? = null
    private var engineHasVision = false
    private var idleJob: Job? = null
    private var visionUnsupportedLength = -1L  // 비전 인코더가 없는 것으로 확인된 모델 파일의 크기

    /**
     * 텍스트용 엔진을 미리 만들어 둔다. 초기화에 10초 넘게 걸려서, 사용자가 요청하기 전에 해 두면 첫 응답이 그만큼 빨라진다.
     * 이미 만들어져 있으면(이미지용이어도) 닫는 시각만 뒤로 미룬다. 모델이 없거나 초기화에 실패하면 아무 일도 하지 않는다.
     */
    suspend fun warmUp() = mutex.withLock {
        idleJob?.cancel()
        try {
            obtainEngine(withVision = false)
        } finally {
            scheduleIdleClose()
        }
    }

    /** [imagePath]가 있으면 그 이미지를 보고 답한다. 모델이 없거나 실패하면 null. */
    suspend fun generate(prompt: String, imagePath: String? = null): String? = mutex.withLock {
        idleJob?.cancel()
        // 이 모델 파일에 비전 인코더가 없다고 이미 확인했다면, 무거운 엔진 초기화를 또 하지 않는다
        if (imagePath != null && visionUnsupportedLength == modelFile().length()) return@withLock null
        try {
            Log.i(TAG, "Gemma 요청 시작 (이미지=${imagePath != null})")
            val activeEngine = obtainEngine(withVision = imagePath != null) ?: return@withLock null
            val contents = if (imagePath != null) {
                Contents.of(Content.ImageFile(imagePath), Content.Text(prompt))
            } else {
                Contents.of(Content.Text(prompt))
            }
            val startedAt = SystemClock.elapsedRealtime()
            activeEngine.createConversation(conversationConfig).use { conversation ->
                val text = textOf(conversation.sendMessage(contents)).takeIf { it.isNotBlank() }
                logSpeed(conversation)
                text
            }.also {
                // 글자 수를 함께 남겨서, 느린 이유가 출력이 길어서인지 엔진이 느려서인지 구분한다
                Log.i(TAG, "Gemma 응답 완료 (${SystemClock.elapsedRealtime() - startedAt}ms, 입력 ${prompt.length}자, 출력 ${it?.length ?: 0}자): ${it?.take(200)}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (imagePath != null && e.message?.contains("vision_encoder") == true) {
                visionUnsupportedLength = modelFile().length()
                Log.w(TAG, "이 Gemma 모델 파일에는 비전 인코더가 없어 이미지 입력을 쓸 수 없습니다. 이미지를 지원하는 .litertlm 파일이 필요합니다.", e)
            } else {
                Log.e(TAG, "Gemma 추론 실패", e)
            }
            closeEngine()
            null
        } finally {
            scheduleIdleClose()
        }
    }

    /**
     * 엔진을 돌려준다. 이미지 입력을 켠 엔진은 초기화도 텍스트 생성도 눈에 띄게 느려서(같은 기기에서 초기화 13초 대 25초,
     * 텍스트 생성 20~40초 대 110초), 텍스트 요청에는 이미지 입력 없는 엔진을 쓰고 사진 요청이 올 때만 이미지 입력을 켠 엔진으로 바꾼다.
     */
    private fun obtainEngine(withVision: Boolean): Engine? {
        engine?.let { if (!withVision || engineHasVision) return it }
        closeEngine()

        val file = modelFile()
        if (!file.exists() || file.length() == 0L) {
            Log.i(TAG, "Gemma 모델 파일이 아직 없어 건너뜁니다: ${file.name}")
            return null
        }

        // 같은 설정으로 GPU, CPU 순서로 시도한다 (GPU를 못 쓰는 기기 대비)
        val backends = mapOf<String, () -> Backend>("GPU" to { Backend.GPU() }, "CPU" to { Backend.CPU() })
        for ((name, createBackend) in BACKEND_ORDER.mapNotNull { key -> backends[key]?.let { key to it } }) {
            val initStartedAt = SystemClock.elapsedRealtime()
            val candidate = try {
                val backend = createBackend()
                Engine(
                    EngineConfig(
                        modelPath = file.absolutePath,
                        backend = backend,
                        visionBackend = if (withVision) backend else null,
                        // 이미지 임베딩 캐시 크기를 정한다. 지정하지 않으면 이미지를 보낼 때
                        // "Media embedding cache was not set" 오류가 난다. 한 번에 사진 한 장만 보낸다.
                        maxNumImages = if (withVision) 1 else null,
                        cacheDir = context.cacheDir.path
                    )
                ).also { it.initialize() }
            } catch (e: Throwable) {
                Log.w(TAG, "Gemma 엔진 초기화 실패 ($name)", e)
                null
            }
            if (candidate != null) {
                Log.i(TAG, "Gemma 엔진 준비 완료 ($name, 비전=$withVision, 모델=${file.name}, ${SystemClock.elapsedRealtime() - initStartedAt}ms)")
                engine = candidate
                engineHasVision = withVision
                return candidate
            }
        }
        return null
    }

    // 우리가 받는 답은 짧은 JSON뿐이라 출력 길이에 상한을 둔다. 모델이 길게 늘어져도 이 길이에서 끝난다.
    // 생각(thinking) 단계는 끈다. 켜져 있으면 눈에 보이지 않는 토큰을 먼저 만들어 응답이 그만큼 늦어진다.
    private val conversationConfig = ConversationConfig(
        maxOutputToken = MAX_OUTPUT_TOKENS,
        thinkingConfig = ThinkingConfig(enableThinking = false)
    )

    /** 마지막 요청의 입력/출력 토큰 수와 초당 처리 속도를 남긴다. 느린 이유가 입력 처리인지 생성인지 보려는 용도다. */
    private fun logSpeed(conversation: Conversation) {
        try {
            val info = conversation.getBenchmarkInfo()
            Log.i(
                TAG,
                "Gemma 속도: 첫 토큰까지 %.1f초, 입력 %d토큰(초당 %.1f), 출력 %d토큰(초당 %.1f)".format(
                    info.timeToFirstTokenInSecond,
                    info.lastPrefillTokenCount, info.lastPrefillTokensPerSecond,
                    info.lastDecodeTokenCount, info.lastDecodeTokensPerSecond
                )
            )
        } catch (e: Throwable) {
            Log.w(TAG, "Gemma 속도 정보를 읽지 못했습니다: $e")
        }
    }

    private fun closeEngine() {
        runCatching { engine?.close() }
        engine = null
        engineHasVision = false
    }

    private fun scheduleIdleClose() {
        idleJob = scope.launch {
            delay(IDLE_CLOSE_MS)
            mutex.withLock { closeEngine() }
        }
    }

    private fun textOf(message: Message): String {
        return message.contents.contents
            .filterIsInstance<Content.Text>()
            .joinToString("") { it.text }
            .trim()
    }
}
