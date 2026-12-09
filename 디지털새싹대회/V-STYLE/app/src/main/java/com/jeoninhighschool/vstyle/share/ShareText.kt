package com.jeoninhighschool.vstyle.share

import com.jeoninhighschool.vstyle.community.ShareComment
import com.jeoninhighschool.vstyle.community.ShareInbox
import com.jeoninhighschool.vstyle.data.ClothingItem

/** 옷 한 벌을 "상의: 흰색 셔츠"처럼 한 줄로. 색이 정해지지 않은 옷("기본")은 색을 빼고 쓴다. */
fun shareItemLine(item: ClothingItem): String {
    val color = item.colorTag.trim().takeIf { it.isNotEmpty() && it != "기본" }
    return "${item.category}: ${listOfNotNull(color, item.label.trim().takeIf { it.isNotEmpty() }).joinToString(" ")}"
}

/** 서버에 올릴 코디 요약. 옷마다 한 줄이고 [maxChars]를 넘으면 줄 단위로 자른다. 사진은 올리지 않는다. */
fun buildShareSummary(items: List<ClothingItem>, maxChars: Int = 500): String {
    val out = StringBuilder()
    for (line in items.map { "• " + shareItemLine(it) }) {
        val next = if (out.isEmpty()) line else "\n$line"
        if (out.length + next.length > maxChars) break
        out.append(next)
    }
    return out.toString()
}

/** 보내기 전에 읽어 주는 짧은 코디 설명. 길어지지 않게 앞의 [limit]벌만 읽는다. */
fun speakShareSummary(items: List<ClothingItem>, limit: Int = 3): String {
    val parts = items.take(limit).map { shareItemLine(it).replace(":", "") }
    val rest = items.size - parts.size
    return parts.joinToString(", ") + if (rest > 0) " 외 ${rest}벌" else ""
}

/** 문자 본문. 코디 내용과 이름은 넣지 않고 안내와 링크만 담는다(문자는 서버가 통제할 수 없는 경로라서). */
fun buildShareSms(url: String): String =
    "[V-STYLE] 오늘 입을 코디에 대한 의견을 부탁드려요. 아래 링크에서 한마디 남겨 주세요.\n$url"

/** 의견 한 개를 읽어 주는 문장. 예: "엄마님이 잘 어울려요, 색이 예뻐요" */
fun speakShareComment(c: ShareComment): String {
    val who = c.name.ifBlank { "가족·지인" }
    val body = listOfNotNull(c.reaction?.takeIf { it.isNotBlank() }, c.content.trim().takeIf { it.isNotEmpty() }).joinToString(", ")
    return "${who}님이 $body"
}

/** 받은 의견을 읽어 주는 안내. 새 의견이 있으면 최근 [limit]개를 읽고, 나머지는 화면에서 보게 한다. */
fun speakShareInbox(inbox: ShareInbox, limit: Int = 3): String {
    val fresh = inbox.shares.flatMap { it.comments }.filter { it.isNew }.sortedByDescending { it.id }
    if (fresh.isEmpty()) {
        val total = inbox.shares.sumOf { it.comments.size }
        return if (total == 0) "아직 받은 의견이 없어요." else "새로 받은 의견은 없어요. 지금까지 받은 의견은 ${total}개예요."
    }
    val head = "코디 공유에 새 의견이 ${fresh.size}개 도착했어요."
    val read = fresh.take(limit).joinToString(" ") { speakShareComment(it) + "." }
    val tail = if (fresh.size > limit) " 나머지는 화면에서 확인해 주세요." else ""
    return "$head $read$tail"
}
