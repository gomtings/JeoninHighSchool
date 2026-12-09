package com.jeoninhighschool.vstyle.share

import com.jeoninhighschool.vstyle.speech.isVoiceCancel
import com.jeoninhighschool.vstyle.speech.parseVoiceYesNo
import com.jeoninhighschool.vstyle.speech.stripSenseVoiceTags

/**
 * 코디를 문자로 보내는 음성 흐름의 순수 로직. 안드로이드에 의존하지 않아 단위 테스트가 된다.
 *
 * 직접 발송은 되돌릴 수 없으므로 아래 원칙을 지킨다.
 *  - 명확한 "네"를 들은 뒤에만 [ShareStep.Send]를 낸다. 못 알아들었거나 조용하면 절대 보내지 않는다.
 *  - "아니요"처럼 거절만 하면 취소하지 않고 다시 묻는다. 멈추려면 "취소/그만" 같은 중단 말을 하면 된다.
 *  - 못 알아들은 횟수가 [maxUnclear]번 이어지면 안전하게 그만둔다(발송하지 않음).
 */
data class ShareRecipient(val name: String, val number: String)

/** 한국 휴대전화 번호를 숫자만 남겨 정리한다. 010/011/016~019로 시작하는 번호가 아니면 null. +82 형태도 받는다. */
fun normalizeKoreanMobile(raw: String): String? {
    var digits = raw.filter { it.isDigit() }
    if (digits.startsWith("82")) digits = "0" + digits.removePrefix("82").removePrefix("0")
    return if (Regex("""01[016789]\d{7,8}""").matches(digits)) digits else null
}

/** 화면에 보여 줄 번호 모양. 11자리는 010-1234-5678, 10자리는 011-123-4567. 알 수 없는 모양은 그대로 돌려준다. */
fun formatKoreanMobile(number: String): String = when (number.length) {
    11 -> "${number.substring(0, 3)}-${number.substring(3, 7)}-${number.substring(7)}"
    10 -> "${number.substring(0, 3)}-${number.substring(3, 6)}-${number.substring(6)}"
    else -> number
}

/** 말한 내용에서 저장된 수신자를 찾는다. 이름이 하나만 들어 있어야 하고, 여럿이 겹치면 가장 긴 이름이 하나일 때만 고른다. */
fun matchRecipient(spoken: String, recipients: List<ShareRecipient>): ShareRecipient? {
    val compact = stripSenseVoiceTags(spoken).replace(" ", "").lowercase()
    if (compact.isEmpty()) return null
    val hits = recipients.filter { it.name.replace(" ", "").lowercase().let { n -> n.isNotEmpty() && compact.contains(n) } }
    if (hits.size <= 1) return hits.firstOrNull()
    val longest = hits.maxOf { it.name.replace(" ", "").length }
    return hits.filter { it.name.replace(" ", "").length == longest }.singleOrNull()
}

sealed interface ShareStep {
    /** 누구에게 보낼지 묻는다. */
    data class AskRecipient(val prompt: String) : ShareStep
    /** 보내기 전에 이 사람에게 맞는지 묻는다. */
    data class ConfirmSend(val recipient: ShareRecipient, val prompt: String) : ShareStep
    /** 확인이 끝났다. 이 단계에서만 실제로 보낸다. */
    data class Send(val recipient: ShareRecipient) : ShareStep
    /** 사용자가 직접 멈췄다. */
    data class Cancelled(val message: String) : ShareStep
    /** 알아듣지 못해 안전하게 그만뒀다. */
    data class GiveUp(val message: String) : ShareStep
}

class ShareDialog(
    private val recipients: List<ShareRecipient>,
    private val summary: String? = null,
    private val maxUnclear: Int = 3,
    /** 확인 질문에서 받는 사람을 부르는 말. 연락처에서 찾은 사람은 번호 끝자리까지 말해 구분한다. */
    private val nameFor: (ShareRecipient) -> String = { "${it.name}님" }
) {
    private var unclear = 0
    private var target: ShareRecipient? = null   // null이면 수신자를 묻는 중, 값이 있으면 보내도 되는지 묻는 중

    /** 지금까지 "아니요"로 거절한 횟수(안내 문구와 테스트용). */
    var rejections = 0
        private set

    /** [preselected]는 말로 이미 정한 사람("엄마에게 공유해줘")이다. 이 경우 누구에게 보낼지 묻지 않고 바로 맞는지 확인한다. */
    fun start(preselected: ShareRecipient? = null): ShareStep {
        if (preselected != null) return confirm(preselected)
        if (recipients.isEmpty()) {
            return ShareStep.GiveUp("저장된 가족이나 지인이 없어요. 설정에서 먼저 등록해 주세요.")
        }
        val only = recipients.singleOrNull()
        return if (only != null) confirm(only) else ask("누구에게 보낼까요? ${names()}")
    }

    fun onAnswer(text: String): ShareStep {
        if (isVoiceCancel(text)) return ShareStep.Cancelled("문자를 보내지 않았어요.")
        val current = target
        return if (current == null) onRecipientAnswer(text) else onConfirmAnswer(current, text)
    }

    private fun onRecipientAnswer(text: String): ShareStep {
        val match = matchRecipient(text, recipients)
        if (match != null) {
            unclear = 0
            return confirm(match)
        }
        return retryOrGiveUp("잘 못 들었어요. 누구에게 보낼까요? ${names()}") { ask(it) }
    }

    private fun onConfirmAnswer(current: ShareRecipient, text: String): ShareStep {
        return when (parseVoiceYesNo(text)) {
            true -> {
                unclear = 0
                ShareStep.Send(current)
            }
            false -> {
                unclear = 0
                rejections++
                if (recipients.size > 1) {
                    target = null
                    ask("그럼 누구에게 보낼까요? ${names()} 보내지 않으려면 취소라고 말해 주세요.")
                } else {
                    // 보낼 수 있는 분이 한 명뿐이라 같은 질문을 다시 한다. 멈추는 방법을 함께 알려 준다.
                    confirm(current, again = true)
                }
            }
            null -> retryOrGiveUp("잘 못 들었어요. ${nameFor(current)}께 보낼까요? 네 또는 아니요로 말씀해 주세요.") {
                ShareStep.ConfirmSend(current, it)
            }
        }
    }

    private fun confirm(recipient: ShareRecipient, again: Boolean = false): ShareStep {
        target = recipient
        val body = summary?.takeIf { it.isNotBlank() }?.let { " 내용은 $it." } ?: ""
        val prompt = if (again) {
            "${nameFor(recipient)}께 문자로 코디를 보낼까요?$body 보내지 않으려면 취소라고 말해 주세요."
        } else {
            "${nameFor(recipient)}께 문자로 코디를 보낼까요?$body 네 또는 아니요로 말씀해 주세요."
        }
        return ShareStep.ConfirmSend(recipient, prompt)
    }

    private fun ask(prompt: String): ShareStep {
        return ShareStep.AskRecipient(prompt)
    }

    private fun retryOrGiveUp(prompt: String, make: (String) -> ShareStep): ShareStep {
        unclear++
        return if (unclear >= maxUnclear) {
            ShareStep.GiveUp("대답을 알아듣지 못해서 문자를 보내지 않았어요.")
        } else {
            make(prompt)
        }
    }

    private fun names(): String = recipients.joinToString(", ") { it.name }
}

/**
 * 한 번 실수로 많이 보내는 일을 막는 발송 한도. 최근 24시간 안에 [perDay]통까지, 같은 번호에는 [minGapMs] 간격을 둔다.
 * [history]는 (보낸 시각, 번호) 기록이다.
 */
fun allowSms(
    history: List<Pair<Long, String>>,
    number: String,
    nowMs: Long,
    perDay: Int = 10,
    minGapMs: Long = 30_000L
): Boolean {
    val day = 24L * 60 * 60 * 1000
    val recent = history.filter { nowMs - it.first in 0 until day }
    if (recent.size >= perDay) return false
    return recent.none { it.second == number && nowMs - it.first < minGapMs }
}

/** 수신자 목록 저장 형식(한 줄에 "이름\t번호"). 이름의 탭·줄바꿈은 공백으로 바꾼다. */
fun serializeRecipients(list: List<ShareRecipient>): String =
    list.joinToString("\n") { "${it.name.replace(Regex("[\\t\\r\\n]"), " ").trim()}\t${it.number}" }

fun deserializeRecipients(text: String): List<ShareRecipient> =
    text.lines().mapNotNull { line ->
        val parts = line.split("\t")
        if (parts.size != 2) return@mapNotNull null
        val name = parts[0].trim()
        val number = normalizeKoreanMobile(parts[1]) ?: return@mapNotNull null
        if (name.isEmpty()) null else ShareRecipient(name, number)
    }
