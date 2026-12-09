package com.jeoninhighschool.vstyle.community

import com.jeoninhighschool.vstyle.ai.KeyValueStore
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

data class CommunityPenaltyStatus(
    val strikeScore: Float = 0f,
    val restrictedUntilMs: Long = 0L
) {
    fun isRestricted(nowMs: Long = System.currentTimeMillis()): Boolean =
        restrictedUntilMs > nowMs

    fun hasActiveStrikes(nowMs: Long = System.currentTimeMillis()): Boolean =
        !isRestricted(nowMs) && strikeScore > 0f

    val formattedScore: String
        get() = CommunityPenaltyStore.formatScore(strikeScore)

    val formattedRemainingScore: String
        get() = CommunityPenaltyStore.formatScore(
            (CommunityPenaltyStore.MAX_STRIKE_SCORE - strikeScore).coerceAtLeast(0f)
        )

    fun formatRestrictionUntil(zoneId: ZoneId = ZoneId.of("Asia/Seoul")): String {
        if (restrictedUntilMs <= 0L) return ""
        val zdt = Instant.ofEpochMilli(restrictedUntilMs).atZone(zoneId)
        val hour = zdt.hour
        val ampm = if (hour < 12) "오전" else "오후"
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        return "${zdt.monthValue}월 ${zdt.dayOfMonth}일 $ampm ${h12}시 ${zdt.minute}분"
    }
}

/**
 * 커뮤니티 비속어 누적 벌점(일반 1.0점, 심한 욕설 1.5점)과 이용 제한(3.0점 도달 시 24시간 차단) 상태를 관리한다.
 */
class CommunityPenaltyStore(private val store: KeyValueStore) {

    data class StrikeOutcome(
        val addedPenalty: Float,
        val triggeredRestriction: Boolean,
        val status: CommunityPenaltyStatus
    ) {
        fun speechMessage(zoneId: ZoneId = ZoneId.of("Asia/Seoul")): String {
            val addedText = formatScore(addedPenalty)
            return if (triggeredRestriction) {
                "비속어가 감지되어 벌점 ${addedText}점이 부과되었습니다. 누적 벌점 3점에 도달하여 ${status.formatRestrictionUntil(zoneId)}까지 커뮤니티 이용이 제한됩니다."
            } else {
                "비속어가 포함되어 등록하지 않았습니다. 벌점 ${addedText}점이 추가되어 현재 누적 벌점은 ${status.formattedScore}점이며, 앞으로 ${status.formattedRemainingScore}점이 더 쌓이면 24시간 동안 커뮤니티 이용이 제한됩니다."
            }
        }
    }

    @Synchronized
    fun status(nowMs: Long = System.currentTimeMillis()): CommunityPenaltyStatus {
        var score = store.getString(KEY_STRIKE_SCORE)?.toFloatOrNull()?.let(::roundTenths) ?: 0f
        var until = store.getString(KEY_RESTRICTED_UNTIL)?.toLongOrNull() ?: 0L
        if (until in 1..nowMs) {
            until = 0L
            store.putStrings(mapOf(KEY_RESTRICTED_UNTIL to "0"))
        }
        if (score < 0f) score = 0f
        return CommunityPenaltyStatus(strikeScore = score, restrictedUntilMs = until)
    }

    @Synchronized
    fun recordStrike(penalty: Float, nowMs: Long = System.currentTimeMillis()): StrikeOutcome {
        val current = status(nowMs)
        if (penalty <= 0f) {
            return StrikeOutcome(0f, current.isRestricted(nowMs), current)
        }
        val cleanPenalty = roundTenths(penalty)
        val nextScore = roundTenths(current.strikeScore + cleanPenalty)
        return if (nextScore >= MAX_STRIKE_SCORE) {
            val until = maxOf(current.restrictedUntilMs, nowMs + RESTRICTION_DURATION_MS)
            store.putStrings(
                mapOf(
                    KEY_STRIKE_SCORE to "0.0",
                    KEY_RESTRICTED_UNTIL to until.toString()
                )
            )
            val nextStatus = CommunityPenaltyStatus(strikeScore = 0f, restrictedUntilMs = until)
            StrikeOutcome(
                addedPenalty = cleanPenalty,
                triggeredRestriction = true,
                status = nextStatus
            )
        } else {
            store.putStrings(mapOf(KEY_STRIKE_SCORE to nextScore.toString()))
            val nextStatus = current.copy(strikeScore = nextScore)
            StrikeOutcome(
                addedPenalty = cleanPenalty,
                triggeredRestriction = false,
                status = nextStatus
            )
        }
    }

    @Synchronized
    fun enforceRestrictionFromServer(nowMs: Long = System.currentTimeMillis()): CommunityPenaltyStatus {
        val current = status(nowMs)
        if (current.isRestricted(nowMs)) return current
        val until = nowMs + RESTRICTION_DURATION_MS
        store.putStrings(
            mapOf(
                KEY_STRIKE_SCORE to "0.0",
                KEY_RESTRICTED_UNTIL to until.toString()
            )
        )
        return CommunityPenaltyStatus(strikeScore = 0f, restrictedUntilMs = until)
    }

    /**
     * 서버 DB에 저장된 벌점·제한 시각과 로컬 상태를 동기화한다.
     * 앱 재설치나 데이터 삭제 후에도 서버에 남아 있는 벌점·제한을 그대로 복원한다.
     */
    @Synchronized
    fun syncFromServer(
        serverScore: Float,
        serverRestrictedUntilMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): CommunityPenaltyStatus {
        val current = status(nowMs)
        if (serverRestrictedUntilMs > nowMs) {
            val mergedUntil = maxOf(current.restrictedUntilMs, serverRestrictedUntilMs)
            store.putStrings(
                mapOf(
                    KEY_STRIKE_SCORE to "0.0",
                    KEY_RESTRICTED_UNTIL to mergedUntil.toString()
                )
            )
            return CommunityPenaltyStatus(strikeScore = 0f, restrictedUntilMs = mergedUntil)
        }
        if (current.isRestricted(nowMs)) return current
        val cleanServerScore = roundTenths(serverScore.coerceAtLeast(0f))
        if (cleanServerScore > current.strikeScore) {
            store.putStrings(mapOf(KEY_STRIKE_SCORE to cleanServerScore.toString()))
            return current.copy(strikeScore = cleanServerScore)
        }
        return current
    }

    companion object {
        const val MAX_STRIKE_SCORE = 3.0f
        const val RESTRICTION_DURATION_MS = 24L * 60 * 60 * 1000L

        private const val KEY_STRIKE_SCORE = "community_strike_score"
        private const val KEY_RESTRICTED_UNTIL = "community_restricted_until_ms"

        private fun roundTenths(value: Float): Float =
            (value * 10f).roundToInt() / 10f

        fun formatScore(score: Float): String {
            val tenths = (score * 10f).roundToInt()
            return if (tenths % 10 == 0) {
                (tenths / 10).toString()
            } else {
                "${tenths / 10}.${tenths % 10}"
            }
        }
    }
}
