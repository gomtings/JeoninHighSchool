package com.jeoninhighschool.vstyle.identity

import java.util.Random
import java.util.UUID

/**
 * 설치 ID로 만드는 자동 닉네임 ("상큼한 코디러 4821").
 * 같은 ID에서는 항상 같은 닉네임이 나오므로, 앱을 다시 깔아 ID가 복원되면 닉네임도 그대로 돌아온다.
 * 사용자가 아무것도 입력하지 않아도 되고, 실명이 들어갈 일도 없다.
 */
object NicknameGenerator {
    private val adjectives = listOf(
        "상큼한", "포근한", "단정한", "산뜻한", "느긋한", "씩씩한", "다정한", "깔끔한",
        "화사한", "차분한", "경쾌한", "든든한", "말끔한", "사랑스러운", "멋진", "부드러운"
    )
    private val nouns = listOf(
        "코디러", "패셔니스타", "스타일러", "옷장지기", "니트러버", "데님러버", "트렌치러", "스니커러버",
        "셔츠장인", "가디건러버", "리넨러버", "슬랙스러버", "모자지기", "양말요정", "코트장인", "후드러버"
    )

    fun fromId(installId: String): String {
        val seed = runCatching { UUID.fromString(installId).mostSignificantBits }
            .getOrElse { installId.hashCode().toLong() }
        val random = Random(seed)
        val adjective = adjectives[random.nextInt(adjectives.size)]
        val noun = nouns[random.nextInt(nouns.size)]
        val number = 1000 + random.nextInt(9000)
        return "$adjective $noun $number"
    }
}
