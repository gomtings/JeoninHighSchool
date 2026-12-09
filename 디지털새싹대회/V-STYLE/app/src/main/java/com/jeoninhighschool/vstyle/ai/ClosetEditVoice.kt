package com.jeoninhighschool.vstyle.ai

/** 말로 하는 옷 수정. [target]은 어떤 옷인지 말한 부분("1번 옷", "파란 청바지")이고, 비어 있으면 지금 하나만 고른 옷을 뜻한다. */
sealed interface ClosetEdit {
    val target: String

    data class Delete(override val target: String) : ClosetEdit
    data class Rename(override val target: String, val newName: String) : ClosetEdit
    data class SetSeason(override val target: String, val season: String) : ClosetEdit
}

/**
 * "1번 옷 삭제해줘", "파란 청바지 이름을 흰 셔츠로 바꿔줘", "3번 옷 계절을 겨울로 바꿔줘" 같은 말을 해석한다.
 * 알아듣지 못하면 null. 지우거나 바꾸는 일이라 정확히 알아들은 경우에만 값을 낸다(실행 전에 앱이 한 번 더 확인한다).
 */
object ClosetEditVoiceParser {
    private val DELETE_WORDS = listOf("삭제", "지워", "없애", "버려", "제거")
    private val CHANGE_WORDS = "바꿔|바꾸|변경|수정|고쳐"
    private val NOT_CLOSET_WORDS = listOf("댓글", "커뮤니티", "게시", "링크", "공유", "검색", "선택해제", "등록")

    private val RENAME_REGEX = Regex("""^(.*?)\s*이름(?:을|은|이)?\s*(.+?)\s*(?:으로|로)\s*(?:$CHANGE_WORDS)""")
    private val SEASON_REGEX = Regex("""(사계절|봄\s*[/,]?\s*가을|봄|가을|여름|겨울)\s*(?:용|옷)?\s*(?:으로|로)\s*(?:$CHANGE_WORDS)""")

    /** 옷 수정 명령이면 true(음성 명령 분류에서 쓴다). */
    fun looksLikeEdit(cleanText: String): Boolean {
        if (NOT_CLOSET_WORDS.any { cleanText.contains(it) }) return false
        if (DELETE_WORDS.any { cleanText.contains(it) }) return true
        val changing = Regex(CHANGE_WORDS).containsMatchIn(cleanText)
        return changing && (cleanText.contains("이름") || cleanText.contains("계절") ||
            SEASON_REGEX.containsMatchIn(cleanText))
    }

    fun parse(spoken: String): ClosetEdit? {
        val text = spoken.trim()
        if (text.isEmpty() || NOT_CLOSET_WORDS.any { text.replace(" ", "").contains(it) }) return null

        RENAME_REGEX.find(text)?.let { m ->
            val name = cleanName(m.groupValues[2]) ?: return null
            return ClosetEdit.Rename(cleanTarget(m.groupValues[1]), name)
        }
        SEASON_REGEX.find(text)?.let { m ->
            return ClosetEdit.SetSeason(cleanTarget(text.substring(0, m.range.first)), normalizeSeason(m.groupValues[1]))
        }
        if (DELETE_WORDS.any { text.replace(" ", "").contains(it) }) {
            val before = text.split(Regex("""(?:을|를)?\s*(?:${DELETE_WORDS.joinToString("|")})""")).first()
            return ClosetEdit.Delete(cleanTarget(before))
        }
        return null
    }

    private fun normalizeSeason(raw: String): String {
        val c = raw.replace(Regex("""[\s/,]"""), "")
        return when {
            c.contains("사계절") -> "사계절"
            c.contains("봄") || c.contains("가을") -> "봄/가을"
            c.contains("여름") -> "여름"
            else -> "겨울"
        }
    }

    /** 말끝의 군더더기("옷", "계절을", 조사)를 떼어 "1번"이나 "파란 청바지"만 남긴다. */
    private fun cleanTarget(raw: String): String =
        raw.replace(Regex("""계절(?:을|은|이)?"""), " ")
            .replace(Regex("""(?:의|을|를|은|는|이|가)\s*$"""), "")
            .replace(Regex("""\s+"""), " ").trim()
            .removeSuffix("옷").trim()
            .let { if (it in DEMONSTRATIVES) "" else it }

    private fun cleanName(raw: String): String? {
        val name = raw.replace(Regex("""["'“”‘’.!?]"""), "").replace(Regex("""\s+"""), " ").trim()
        return name.takeIf { it.isNotEmpty() && it.length <= MAX_NAME }
    }

    private val DEMONSTRATIVES = setOf("이", "그", "저", "이거", "그거", "저거", "이것", "그것")
    private const val MAX_NAME = 20
}
