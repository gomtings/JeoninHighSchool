package com.jeoninhighschool.vstyle.ai

/**
 * 카메라 화면에서 "촬영 안내"와 "등록할까요?" 질문의 타이밍을 정하는 상태 기계. 안드로이드에 의존하지 않아 테스트가 된다.
 *
 * 분석은 1초에 3~4번 돌기 때문에 매 프레임마다 말하면 같은 말이 끝없이 반복된다. 그래서 아래 규칙을 지킨다.
 *  - 안내는 같은 상태가 [Config.hintStableFrames]프레임 이어질 때만, 바뀌었을 때나 오래 지속될 때만, 간격을 두고 말한다.
 *  - 질문은 같은 옷이 좋은 조건으로 [Config.stableFrames]프레임 이어질 때 한 번만 한다. 질문 앞에 다른 말을 끼우지 않는다(읽는 시간만큼 마이크가 늦게 켜진다).
 *  - 질문에 대답한 옷(또는 대답이 없던 옷)은 화면에서 [Config.leaveMs] 동안 사라질 때까지 다시 묻지 않는다.
 *  - 말하는 중이거나 듣는 중이면([busy]) 새로 말하지 않는다.
 */
class CaptureCoach(private val cfg: Config = Config()) {
    data class Config(
        val stableFrames: Int = 3,
        val hintStableFrames: Int = 2,
        val minConfidence: Float = 0.5f,
        val hintCooldownMs: Long = 3_500L,
        val sameHintRepeatMs: Long = 9_000L,
        val leaveMs: Long = 2_000L,
        val askCooldownMs: Long = 6_000L,
        /** 질문을 했는데 대답 처리가 오지 않을 때 스스로 풀리는 시간 */
        val askTimeoutMs: Long = 25_000L
    )

    sealed interface Action {
        data object None : Action
        data class Say(val text: String) : Action
        data object Ask : Action
    }

    enum class Answer { YES, NO, NONE }

    private var asking = false
    private var askedAt = 0L
    private var askedKey: String? = null
    private var blockedKey: String? = null
    private var askBlockedUntil = 0L
    private var absentSince: Long? = null

    private var candKey: String? = null
    private var candCount = 0

    private var hintCandidate = CaptureHint.GOOD
    private var hintCount = 0
    private var lastHint = CaptureHint.GOOD
    private var lastHintAt = Long.MIN_VALUE / 2

    /** 질문이 이미 진행 중인지(테스트와 호출 쪽 점검용). */
    val isAsking: Boolean get() = asking

    fun reset() {
        asking = false
        askedKey = null
        blockedKey = null
        askBlockedUntil = 0L
        absentSince = null
        candKey = null
        candCount = 0
        hintCandidate = CaptureHint.GOOD
        hintCount = 0
        lastHint = CaptureHint.GOOD
        lastHintAt = Long.MIN_VALUE / 2
    }

    /**
     * 프레임 하나를 넣고 지금 할 일을 받는다.
     * [key]는 화면 중앙의 주된 옷의 구분값(없으면 null), [confidence]는 그 옷의 검출 점수, [hint]는 [CaptureGuide.evaluate]의 결과,
     * [busy]는 앱이 말하는 중이거나 듣는 중인지다.
     */
    fun onFrame(nowMs: Long, key: String?, confidence: Float, hint: CaptureHint, busy: Boolean): Action {
        if (asking && nowMs - askedAt > cfg.askTimeoutMs) asking = false

        // 옷이 사라진 시간을 재서, 충분히 비면 같은 옷을 다시 물을 수 있게 한다
        if (key == null) {
            if (absentSince == null) absentSince = nowMs
            if (nowMs - (absentSince ?: nowMs) >= cfg.leaveMs) blockedKey = null
            candKey = null
            candCount = 0
            hintCount = 0
            hintCandidate = CaptureHint.GOOD
            if (nowMs - (absentSince ?: nowMs) >= cfg.leaveMs) {
                lastHint = CaptureHint.GOOD
            }
            return Action.None
        }
        absentSince = null

        // 이미 대답한 옷이 그대로 보이면 조용히 둔다
        if (key == blockedKey) {
            candKey = null
            candCount = 0
            return Action.None
        }
        if (asking) return Action.None

        val good = hint == CaptureHint.GOOD && confidence >= cfg.minConfidence
        // 좋은 조건이 이어지는 프레임 수
        if (good) {
            candCount = if (candKey == key) candCount + 1 else 1
            candKey = key
        } else {
            candKey = null
            candCount = 0
        }

        // 안내: 좋지 않은 상태가 같은 종류로 이어질 때
        if (hint != CaptureHint.GOOD && hint != CaptureHint.NO_ITEM) {
            if (hint == hintCandidate) hintCount++ else { hintCandidate = hint; hintCount = 1 }
        } else {
            hintCandidate = CaptureHint.GOOD
            hintCount = 0
        }

        if (busy) return Action.None

        if (candCount >= cfg.stableFrames && nowMs >= askBlockedUntil) {
            asking = true
            askedAt = nowMs
            askedKey = key
            candCount = 0
            lastHint = CaptureHint.GOOD
            return Action.Ask
        }

        if (hintCount >= cfg.hintStableFrames) {
            val changed = hint != lastHint
            val waited = nowMs - lastHintAt
            if (waited >= cfg.hintCooldownMs && (changed || waited >= cfg.sameHintRepeatMs)) {
                lastHint = hint
                lastHintAt = nowMs
                val text = CaptureGuide.speech(hint)
                if (text.isNotEmpty()) return Action.Say(text)
            }
        }
        return Action.None
    }

    /** 질문의 대답(또는 대답 없음)을 알린다. 어느 쪽이든 같은 옷은 화면에서 사라질 때까지 다시 묻지 않는다. */
    @Suppress("UNUSED_PARAMETER")
    fun onAnswer(nowMs: Long, answer: Answer) {
        asking = false
        blockedKey = askedKey
        askBlockedUntil = nowMs + cfg.askCooldownMs
        candKey = null
        candCount = 0
    }
}
