package com.jeoninhighschool.vstyle.ui

import com.jeoninhighschool.vstyle.data.ClothingItem

/** 받침이 있으면 "으로", 없거나 ㄹ 받침이면 "로". 한글이 아닌 글자로 끝나면 "로". */
internal fun withEuro(word: String): String {
    val last = word.trimEnd().lastOrNull() ?: return word
    if (last !in '가'..'힣') return "${word}로"
    val final = (last - '가') % 28
    return if (final == 0 || final == 8) "${word}로" else "${word}으로"
}

/**
 * 옷 정보를 고쳐 저장한 뒤 읽어 주는 문장. 무엇이 어떻게 바뀌었는지 말한다
 * ("흰 반팔 티셔츠의 착용 계절을 사계절로 저장했어요."). [old]가 없으면(옛 값을 못 읽은 경우) 저장했다고만 말한다.
 */
internal fun editSavedMessage(old: ClothingItem?, updated: ClothingItem): String {
    val name = updated.label
    if (old == null) return "${name}의 정보를 저장했어요."
    val changes = buildList {
        if (old.label != updated.label) add("이름을 ${withEuro(updated.label)}")
        if (old.category != updated.category) add("종류를 ${withEuro(updated.category)}")
        if (old.season != updated.season) add("착용 계절을 ${withEuro(updated.season)}")
        if (old.material != updated.material) {
            add(if (updated.material.isBlank()) "소재 정보를 지우는 것으로" else "소재를 ${withEuro(updated.material)}")
        }
    }
    return when {
        changes.isEmpty() -> "${name}의 정보를 저장했어요. 바뀐 내용은 없어요."
        changes.size == 1 && old.label == updated.label -> "${name}의 ${changes.first()} 저장했어요."
        changes.size == 1 -> "${old.label}의 ${changes.first()} 저장했어요."
        else -> "${name}의 정보를 저장했어요. ${changes.joinToString(", ")} 바꿨어요."
    }
}

/** 코디 결과가 나왔을 때 읽는 안내. 날씨를 못 불러왔으면 그 사실을 먼저 알려서, 날씨를 반영한 추천으로 오해하지 않게 한다. */
internal fun resultAnnouncement(weatherUnavailable: Boolean): String =
    if (weatherUnavailable) {
        "코디 한 가지를 만들었어요. 현재 날씨를 확인하지 못했어요. 추천 옷과 이유를 들으려면 오른쪽으로 밀어 주세요."
    } else {
        "AI 코디 추천 결과입니다. 추천 옷과 이유를 들으려면 오른쪽으로 밀어 주세요."
    }

/** 코디를 문자로 보낸 직후 안내. 의견을 어디서 보는지까지 알려 준다. */
internal fun shareSentMessage(recipientName: String): String =
    "${recipientName}님께 문자를 보냈어요. 받은 의견은 홈의 가족 공유에서 받은 의견 보기로 볼 수 있어요. 앱을 열 때 새 의견이 있으면 알려 드려요."
