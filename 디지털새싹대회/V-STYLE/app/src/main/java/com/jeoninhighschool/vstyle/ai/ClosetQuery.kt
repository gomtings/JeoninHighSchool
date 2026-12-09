package com.jeoninhighschool.vstyle.ai

import com.jeoninhighschool.vstyle.data.ClothingItem
import org.json.JSONObject

/** 옷장 검색 조건. 말하거나 입력한 한국어 문장을 규칙 표(또는 LLM)로 해석한 결과다. */
data class ClosetFilter(
    val category: String? = null,
    val color: String? = null,
    val tags: Set<String> = emptySet(),
    val season: String? = null,
    val labelKeywords: Set<String> = emptySet()
) {
    val isEmpty: Boolean
        get() = category == null && color == null && tags.isEmpty() && season == null && labelKeywords.isEmpty()

    /**
     * 카테고리, 색상, 계절, 이름 키워드는 필수 조건이고 태그는 [includeTags]일 때만 적용한다.
     * 태그는 CLIP이 붙인 힌트라 틀리거나 아직 없을 수 있어서, 결과가 없을 때 빼고 다시 찾을 수 있게 분리했다.
     */
    fun matches(item: ClothingItem, includeTags: Boolean = true): Boolean {
        if (category != null && item.category != category) return false
        if (color != null && item.colorTag != color) return false
        if (season != null && !matchesSeason(item.season)) return false
        if (labelKeywords.any { !item.label.contains(it) }) return false
        if (includeTags && !item.tagList.containsAll(tags)) return false
        return true
    }

    private fun matchesSeason(itemSeason: String): Boolean {
        if (itemSeason == "사계절") return true
        return if (season == "봄/가을") itemSeason.contains("봄") || itemSeason.contains("가을") else itemSeason.contains(season!!)
    }

    /** 음성 안내용 조건 설명. 예: "블루 데님 하의" */
    fun describe(): String {
        return listOfNotNull(color, season)
            .plus(tags)
            .plus(labelKeywords)
            .plus(listOfNotNull(category))
            .joinToString(" ")
    }

    fun withoutTags(): ClosetFilter = copy(tags = emptySet())
}

/**
 * 한국어 -> 옷장 조건 매핑 표.
 * 태그 이름은 assets/clip_tag_embeddings.json(tools/clip/generate_tag_embeddings.py)의 한글 태그와 같아야 한다.
 * 색상은 GarmentColor, 카테고리/계절은 OnDeviceAiAnalyzer가 저장하는 값과 같아야 한다.
 */
object ClosetQueryParser {

    private val CATEGORY_WORDS = mapOf(
        "상의" to listOf("상의", "윗옷", "티셔츠", "셔츠", "블라우스", "맨투맨", "후드", "나시", "민소매", "조끼", "베스트"),
        "하의" to listOf("하의", "바지", "팬츠", "청바지", "슬랙스", "반바지", "치마", "스커트"),
        "아우터" to listOf("아우터", "겉옷", "외투", "재킷", "자켓", "코트", "점퍼", "블레이저", "패딩", "가디건", "카디건", "파카"),
        "원피스" to listOf("원피스", "드레스"),
        "신발" to listOf("신발", "운동화", "스니커즈", "구두", "로퍼", "부츠", "샌들", "슬리퍼"),
        "액세서리" to listOf("액세서리", "가방", "백팩", "핸드백", "모자", "안경", "선글라스", "시계", "벨트", "목걸이", "귀걸이", "목도리", "머플러", "스카프", "장갑", "비니")
    )

    val PATTERN_NAMES = listOf("무지", "스트라이프", "체크", "꽃무늬", "도트", "프린트/로고")
    val MATERIAL_NAMES = listOf("데님", "니트", "가죽", "면", "패딩", "플리스", "린넨", "코듀로이", "울/트위드")
    val COLOR_NAMES: List<String> get() = COLOR_WORDS.keys.toList()

    private val COLOR_WORDS = mapOf(
        "블랙" to listOf("검정", "검은", "까만", "블랙"),
        "화이트" to listOf("흰", "하얀", "하양", "화이트"),
        "그레이" to listOf("회색", "그레이", "차콜"),
        "브라운" to listOf("갈색", "밤색", "브라운", "카멜", "테라코타"),
        "베이지" to listOf("베이지", "크림", "아이보리"),
        "레드" to listOf("빨간", "빨강", "붉은", "레드", "버건디", "코랄"),
        "옐로우" to listOf("노란", "노랑", "옐로우", "머스터드", "겨자"),
        "오렌지" to listOf("주황", "오렌지", "살구"),
        "그린" to listOf("초록", "녹색", "연두", "그린", "카키", "올리브", "에메랄드"),
        "네이비" to listOf("남색", "네이비"),
        "블루" to listOf("파란", "파랑", "푸른", "하늘색", "블루", "민트", "청록"),
        "퍼플/핑크" to listOf("보라", "분홍", "핑크", "퍼플", "라벤더", "와인")
    )

    private val TAG_WORDS = mapOf(
        "무지" to listOf("무지", "단색", "민무늬", "무늬없는"),
        "스트라이프" to listOf("스트라이프", "줄무늬", "세로줄", "가로줄"),
        "체크" to listOf("체크", "격자"),
        "꽃무늬" to listOf("꽃무늬", "꽃", "플라워", "플로럴"),
        "도트" to listOf("도트", "물방울", "땡땡이", "점무늬"),
        "프린트/로고" to listOf("프린트", "로고", "그림", "글씨", "레터링", "캐릭터"),
        "데님" to listOf("데님", "청바지", "청자켓", "청재킷", "청치마"),
        "니트" to listOf("니트", "스웨터", "뜨개"),
        "가죽" to listOf("가죽", "레더", "라이더"),
        "면" to listOf("코튼", "면소재", "면티", "면바지"),  // "면"만으로는 "면접" 등과 구분할 수 없다
        "패딩" to listOf("패딩", "다운자켓"),
        "플리스" to listOf("플리스", "후리스", "뽀글이"),
        "린넨" to listOf("린넨", "리넨"),
        "코듀로이" to listOf("코듀로이", "골덴", "코르덴"),
        "울/트위드" to listOf("트위드", "모직", "울소재", "울코트"),
        "캐주얼" to listOf("캐주얼", "편안한"),
        "포멀" to listOf("포멀", "정장", "격식", "면접", "비즈니스", "출근"),
        "스포티" to listOf("스포티", "운동", "스포츠", "러닝", "조깅"),
        "스트리트" to listOf("스트리트", "힙합"),
        "미니멀" to listOf("미니멀", "심플", "깔끔한"),
        "빈티지" to listOf("빈티지", "레트로")
    )

    private val SEASON_WORDS = mapOf(
        "여름" to listOf("여름", "시원", "더운", "더울"),
        "겨울" to listOf("겨울", "따뜻", "추운", "추울", "한파"),
        "봄/가을" to listOf("봄", "가을", "환절기", "선선")
    )

    // 말한 단어 -> 옷 이름(label)에 들어 있는 글자. 예: "나시" -> "민소매 / 나시" 이름의 "민소매"
    private val LABEL_WORDS = mapOf(
        "반팔" to "반팔", "긴팔" to "긴팔", "반바지" to "반바지", "민소매" to "민소매", "나시" to "민소매",
        "조끼" to "조끼", "베스트" to "조끼", "티셔츠" to "티셔츠", "슬랙스" to "슬랙스",
        "스커트" to "스커트", "치마" to "스커트",
        "운동화" to "운동화", "스니커즈" to "운동화", "구두" to "구두", "로퍼" to "구두", "부츠" to "부츠",
        "샌들" to "샌들", "슬리퍼" to "슬리퍼", "가방" to "가방", "백팩" to "백팩", "핸드백" to "핸드백", "모자" to "모자",
        "안경" to "안경", "선글라스" to "선글라스", "시계" to "시계", "벨트" to "벨트", "목걸이" to "목걸이", "귀걸이" to "귀걸이",
        "목도리" to "목도리", "머플러" to "스카프", "스카프" to "스카프", "장갑" to "장갑", "비니" to "비니"
    )

    /** 규칙 표로 문장을 해석한다. 아무것도 알아듣지 못하면 isEmpty인 조건을 돌려준다. */
    fun parse(text: String): ClosetFilter {
        val normalized = normalize(text)
        return ClosetFilter(
            category = firstMatch(normalized, CATEGORY_WORDS),
            color = firstMatch(normalized, COLOR_WORDS),
            tags = matchTagsNormalized(normalized),
            season = firstMatch(normalized, SEASON_WORDS),
            labelKeywords = matchLabelKeywordsNormalized(normalized)
        )
    }

    internal fun matchColors(text: String): Set<String> =
        COLOR_WORDS.filterValues { words -> words.any { normalize(text).contains(it) } }.keys

    internal fun matchTags(text: String): Set<String> = matchTagsNormalized(normalize(text))

    internal fun matchLabelKeywords(text: String): Set<String> = matchLabelKeywordsNormalized(normalize(text))

    private fun normalize(text: String): String = text.replace(" ", "").lowercase()

    private fun matchTagsNormalized(normalized: String): Set<String> =
        TAG_WORDS.filterValues { words -> words.any { normalized.contains(it) } }.keys

    private fun matchLabelKeywordsNormalized(normalized: String): Set<String> =
        LABEL_WORDS.filterKeys { normalized.contains(it) }.values.toSet()

    // 문장에서 가장 먼저 나온 항목을 고른다
    private fun firstMatch(normalized: String, table: Map<String, List<String>>): String? {
        return table.mapNotNull { (key, words) ->
            val index = words.map { normalized.indexOf(it) }.filter { it >= 0 }.minOrNull()
            if (index == null) null else key to index
        }.minByOrNull { it.second }?.first
    }

    /** LLM에게 보여 줄 선택지. LLM이 표 밖의 값을 지어내지 못하게 이 목록 안에서만 고르게 한다. */
    fun vocabularyPrompt(): String = """
        category: ${CATEGORY_WORDS.keys.joinToString(", ")}
        color: ${COLOR_WORDS.keys.joinToString(", ")}
        tags: ${TAG_WORDS.keys.joinToString(", ")}
        season: ${SEASON_WORDS.keys.joinToString(", ")}
    """.trimIndent()

    /** LLM 답변(JSON)을 해석한다. 표에 없는 값은 버린다. JSON이 아니면 null. */
    fun parseLlmJson(response: String): ClosetFilter? {
        val start = response.indexOf('{')
        val end = response.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            parseFilterJsonObject(JSONObject(response.substring(start, end + 1)))
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseFilterJsonObject(json: JSONObject): ClosetFilter {
        val tags = json.optJSONArray("tags")?.let { array ->
            (0 until array.length()).map { array.optString(it) }.filter { it in TAG_WORDS }.toSet()
        } ?: emptySet()
        return ClosetFilter(
            category = json.optString("category").takeIf { it in CATEGORY_WORDS },
            color = json.optString("color").takeIf { it in COLOR_WORDS },
            tags = tags,
            season = json.optString("season").takeIf { it in SEASON_WORDS }
        )
    }

    private val FRESH_SEARCH_RESET_WORDS = listOf("새로", "처음부터", "초기화", "전체에서", "모두에서")
    private val CONTINUATION_CUE_WORDS = listOf("거기서", "그중", "그중에", "대신", "말고", "빼고", "제외", "상관없", "없이", "추가", "바꿔", "변경", "고쳐")
    private val REMOVE_COLOR_REGEX = Regex("""(?:색|색상|색깔)(?:은|는|이|가|도)?\s*(?:빼|제외|말고|상관없|없이)""")
    private val REMOVE_SEASON_REGEX = Regex("""(?:계절|시즌|날씨)(?:은|는|이|가|도)?\s*(?:빼|제외|말고|상관없|없이)""")
    private val REMOVE_CATEGORY_REGEX = Regex("""(?:종류|카테고리)(?:은|는|이|가|도)?\s*(?:빼|제외|말고|상관없|없이)""")
    private val REMOVE_TAGS_REGEX = Regex("""(?:태그|무늬|패턴|소재|스타일)(?:은|는|이|가|도)?\s*(?:빼|제외|말고|상관없|없이)""")

    internal fun hasFilterModificationCue(text: String): Boolean {
        val compact = normalize(text)
        return CONTINUATION_CUE_WORDS.any { compact.contains(it) } ||
            REMOVE_COLOR_REGEX.containsMatchIn(text) ||
            REMOVE_SEASON_REGEX.containsMatchIn(text) ||
            REMOVE_CATEGORY_REGEX.containsMatchIn(text) ||
            REMOVE_TAGS_REGEX.containsMatchIn(text)
    }

    /**
     * 직전 검색 조건([previous])이 있을 때 이번 발화([incoming])를 이어 붙일지 새 검색으로 열지 판정한다.
     * 예: "파란 바지" 뒤 "검정색으로" / "겨울용으로" / "색 빼고" -> 병합(true),
     *     "파란 바지" 뒤 "흰 티셔츠 찾아줘" -> 새 검색(false).
     */
    fun shouldMergeFollowUp(text: String, previous: ClosetFilter?, incoming: ClosetFilter): Boolean {
        if (previous == null || previous.isEmpty) return false
        val compact = normalize(text)
        if (FRESH_SEARCH_RESET_WORDS.any { compact.contains(it) }) return false
        if (hasFilterModificationCue(text)) return true
        if (incoming.isEmpty) return false
        // 카테고리·품목명 없이 색상/계절/태그만 말하면 직전 검색의 품목을 이어간다
        val hasCategoryOrItem = incoming.category != null || incoming.labelKeywords.isNotEmpty()
        return !hasCategoryOrItem
    }

    /** 직전 필터([base])에 이번 조건([incoming])과 조건 제거 표현([updateText])을 가볍게 병합한다. */
    fun merge(base: ClosetFilter, updateText: String, incoming: ClosetFilter): ClosetFilter {
        val clearColor = REMOVE_COLOR_REGEX.containsMatchIn(updateText)
        val clearSeason = REMOVE_SEASON_REGEX.containsMatchIn(updateText)
        val clearCategory = REMOVE_CATEGORY_REGEX.containsMatchIn(updateText)
        val clearTags = REMOVE_TAGS_REGEX.containsMatchIn(updateText)

        val nextCategory = if (clearCategory) null else (incoming.category ?: base.category)
        val categoryChanged = incoming.category != null && incoming.category != base.category
        val nextLabelKeywords = when {
            clearCategory -> emptySet()
            incoming.labelKeywords.isNotEmpty() -> incoming.labelKeywords
            categoryChanged -> emptySet()
            else -> base.labelKeywords
        }
        val nextTags = when {
            clearTags -> emptySet()
            categoryChanged && incoming.tags.isEmpty() -> emptySet()
            else -> base.tags + incoming.tags
        }
        return ClosetFilter(
            category = nextCategory,
            color = if (clearColor) null else (incoming.color ?: base.color),
            tags = nextTags,
            season = if (clearSeason) null else (incoming.season ?: base.season),
            labelKeywords = nextLabelKeywords
        )
    }
}
