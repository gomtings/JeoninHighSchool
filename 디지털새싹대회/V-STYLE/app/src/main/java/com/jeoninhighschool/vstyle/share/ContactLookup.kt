package com.jeoninhighschool.vstyle.share

import android.content.ContentResolver
import android.provider.ContactsContract
import com.jeoninhighschool.vstyle.speech.stripSenseVoiceTags

/** 연락처에서 찾은 사람 한 명(휴대전화 번호만). [number]는 숫자만 남긴 형태다. */
data class ContactCandidate(val name: String, val number: String) {
    /** 말로 확인할 때 쓰는 번호 끝 네 자리. */
    val last4: String get() = number.takeLast(4)
}

private val GENERIC_TARGETS = setOf("가족", "지인", "친구", "모두", "다", "식구", "사람")
private val TARGET_REGEX = Regex("""(\S+?)(?:에게|한테|께)""")

/**
 * "엄마에게 공유해줘", "코디를 아빠한테 문자로 보내줘" 같은 말에서 받는 사람 이름을 뽑는다.
 * "가족에게 보내줘"처럼 특정한 사람이 아니면 null이다.
 */
fun extractShareTarget(spoken: String): String? {
    val text = stripSenseVoiceTags(spoken).trim()
    for (m in TARGET_REGEX.findAll(text)) {
        val name = m.groupValues[1].trim('"', '\'', ',', '.')
        if (name.isNotEmpty() && name !in GENERIC_TARGETS) return name
    }
    return null
}

private fun compactName(s: String): String = s.replace(" ", "").lowercase()

/**
 * 연락처 후보에서 [query] 이름에 맞는 휴대전화 번호만 골라 가까운 순으로 정렬한다
 * (이름이 정확히 같음 → 이름이 그 말로 시작함 → 이름에 그 말이 들어 있음). 같은 번호는 한 번만 남긴다.
 */
fun rankContacts(query: String, candidates: List<ContactCandidate>): List<ContactCandidate> {
    val q = compactName(query)
    if (q.isEmpty()) return emptyList()
    return candidates
        .mapNotNull { c ->
            val number = normalizeKoreanMobile(c.number) ?: return@mapNotNull null
            val n = compactName(c.name)
            val rank = when {
                n == q -> 0
                n.startsWith(q) -> 1
                n.contains(q) -> 2
                else -> return@mapNotNull null
            }
            rank to ContactCandidate(c.name.trim(), number)
        }
        .sortedBy { it.first }
        .map { it.second }
        .distinctBy { it.number }
}

object ContactLookup {
    /**
     * 연락처에서 이름에 [query]가 들어 있는 사람을 찾는다. **연락처 읽기 권한**이 있어야 한다.
     * 말한 이름과 맞는 몇 건만 읽고 저장하지 않는다(찾은 사람 중 사용자가 "네"라고 한 한 명만 받는 사람 목록에 남는다).
     */
    fun find(resolver: ContentResolver, query: String): List<ContactCandidate> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val rows = runCatching {
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$q%"),
                null
            )?.use { cursor ->
                buildList {
                    while (cursor.moveToNext() && size < MAX_ROWS) {
                        val name = cursor.getString(0)?.trim().orEmpty()
                        val number = cursor.getString(1)?.trim().orEmpty()
                        if (name.isNotEmpty() && number.isNotEmpty()) add(ContactCandidate(name, number))
                    }
                }
            }
        }.getOrNull().orEmpty()
        return rankContacts(q, rows)
    }

    private const val MAX_ROWS = 100
}
