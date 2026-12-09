package com.jeoninhighschool.vstyle.ai

import com.jeoninhighschool.vstyle.data.ClothingItem
import kotlin.math.max
import kotlin.math.min

/**
 * 옷의 종류, 계절, 소재 태그로 "입기 좋은 기온 범위", 계절 문구, 촉감 설명을 계산한다.
 * 저장하지 않고 보여 줄 때마다 계산하므로, 나중에 CLIP 태그가 붙거나 사용자가 고치면 바로 반영된다.
 * 이 값들은 사진과 규칙으로 짐작한 것이라 정확한 혼용률(라벨)과 구분해서 "추정"으로 보여 준다.
 */
object ClothingProfile {

    /** 입기 좋은 체감 기온 범위(°C). */
    data class Comfort(val min: Int, val max: Int) {
        val width: Int get() = max - min
    }

    // 소재에 따른 기온 범위 이동. 두꺼운 소재일수록 더 낮은 기온에 맞는다
    private val MATERIAL_SHIFT = mapOf(
        "패딩" to -14,
        "플리스" to -8,
        "울/트위드" to -8,
        "니트" to -6,
        "코듀로이" to -5,
        "가죽" to -3,
        "데님" to 0,
        "면" to 0,
        "린넨" to 6
    )

    // 사용자가 고른 계절이 말하는 기온 범위. 사계절은 제한이 없다
    private val SEASON_RANGE = mapOf(
        "여름" to Comfort(22, 34),
        "봄/가을" to Comfort(10, 22),
        "겨울" to Comfort(-8, 10),
        "겨울/봄가을" to Comfort(-3, 18)
    )

    // 기온 구간 이름. 범위와 2°C 이상 겹치는 구간을 모두 보여 준다
    private val BANDS = listOf(
        "겨울" to Comfort(-30, 6),
        "초겨울" to Comfort(6, 12),
        "봄/가을" to Comfort(12, 20),
        "초여름" to Comfort(20, 26),
        "여름" to Comfort(26, 50)
    )
    private const val MIN_BAND_OVERLAP = 2

    private val FEEL = mapOf(
        "데님" to "단단하고 내구성이 좋은 도톰한 원단이에요. 처음엔 뻣뻣하지만 입을수록 길이 들어요.",
        "니트" to "신축성이 있고 포근해요. 보온성이 좋지만 마찰로 보풀이 생길 수 있어요.",
        "가죽" to "매끄럽고 바람을 잘 막아 줘요. 보온성이 좋고 습기에는 약해요.",
        "면" to "부드럽고 땀 흡수가 좋아요. 통기성이 좋아 편하게 입기 좋지만 구김이 잘 가요.",
        "패딩" to "충전재가 들어 있어 가볍고 매우 따뜻해요. 한겨울 보온용이에요.",
        "플리스" to "보송하고 부드러운 털 원단이에요. 가볍고 따뜻하지만 정전기가 생길 수 있어요.",
        "린넨" to "까슬하고 시원한 원단이에요. 통풍이 잘 돼 여름에 좋고 구김이 잘 가요.",
        "코듀로이" to "골이 진 도톰한 면 원단이에요. 따뜻하고 부드러운 질감이에요.",
        "울/트위드" to "보온성이 뛰어나고 탄탄한 원단이에요. 물세탁은 조심해야 해요."
    )

    fun comfort(item: ClothingItem): Comfort? = comfort(item.category, item.label, item.season, item.tagList)

    /** 가방, 모자 같은 액세서리는 기온과 상관없으므로 null. */
    fun comfort(category: String, label: String, season: String, tags: List<String>): Comfort? {
        val base = baseRange(category, label) ?: return null
        val shift = if (category == "신발") 0 else tags.firstNotNullOfOrNull { MATERIAL_SHIFT[it] } ?: 0
        val adjusted = Comfort(base.min + shift, base.max + shift)

        // 사용자가 고른 계절과 겹치는 범위로 좁힌다. 너무 좁아지면 계절이 말하는 범위를 따른다
        val seasonRange = SEASON_RANGE[season] ?: return adjusted
        val low = max(adjusted.min, seasonRange.min)
        val high = min(adjusted.max, seasonRange.max)
        return if (high - low >= 4) Comfort(low, high) else seasonRange
    }

    private fun baseRange(category: String, label: String): Comfort? = when (category) {
        "상의" -> when {
            label.hasAny("반팔", "티셔츠", "민소매", "나시") -> Comfort(22, 32)
            label.hasAny("조끼", "베스트") -> Comfort(10, 22)
            else -> Comfort(12, 24)
        }
        "아우터" -> when {
            label.hasAny("반팔") -> Comfort(15, 25)
            label.hasAny("조끼", "베스트") -> Comfort(8, 18)
            else -> Comfort(5, 18)
        }
        "하의" -> when {
            label.hasAny("반바지") -> Comfort(22, 34)
            label.hasAny("스커트", "치마") -> Comfort(12, 30)
            else -> Comfort(5, 28)
        }
        "원피스" -> when {
            label.hasAny("반팔", "끈", "조끼") -> Comfort(22, 32)
            else -> Comfort(12, 24)
        }
        "신발" -> when {
            label.hasAny("샌들", "슬리퍼") -> Comfort(22, 35)
            label.hasAny("부츠") -> Comfort(-5, 15)
            else -> Comfort(0, 30)
        }
        else -> null
    }

    /** 예: "초겨울 · 봄/가을 (10~18°C)". 범위를 모르면 저장된 계절 값을 그대로 쓴다. */
    fun seasonText(item: ClothingItem): String {
        val range = comfort(item) ?: return item.season
        val names = BANDS.filter { (_, band) -> overlap(range, band) >= MIN_BAND_OVERLAP }.map { it.first }
        if (names.isEmpty()) return item.season
        return "${names.joinToString(" · ")} (${range.min}~${range.max}°C)"
    }

    private fun overlap(a: Comfort, b: Comfort): Int = min(a.max, b.max) - max(a.min, b.min)

    /** 소재 태그로 짐작한 촉감 설명. 소재를 모르면 null. */
    fun feel(item: ClothingItem): String? =
        item.tagList.firstNotNullOfOrNull { FEEL[it] }

    /** 옷감 칸의 제목 줄. 직접 입력한 소재가 있으면 그것을, 없으면 AI가 짐작한 소재를 "추정"으로 보여 준다. */
    fun materialSummary(item: ClothingItem): String? {
        if (item.material.isNotBlank()) return item.material
        val guessed = item.tagList.firstOrNull { it in FashionRules.MATERIAL_TAGS } ?: return null
        return "$guessed 소재 (AI 추정)"
    }

    private val NON_FABRIC_ACCESSORIES = listOf("안경", "선글라스", "시계", "목걸이", "귀걸이")

    /**
     * 선택·목록 음성 안내용 짧은 이름. 같은 종류 옷이 여러 벌일 때도 색·소재로 구분되게 한다.
     * 예: "화이트 면 셔츠", "블루 데님 청바지"
     */
    fun shortSpeechName(item: ClothingItem): String {
        val baseLabel = item.label.substringBefore("/").trim().ifBlank { item.label }
        val color = item.colorTag.trim()
            .takeIf { it.isNotEmpty() && it != "기본" && !baseLabel.startsWith(it) }
        val isNonFabricAccessory = NON_FABRIC_ACCESSORIES.any { baseLabel.contains(it) }
        val rawMaterial = item.material.trim().ifBlank {
            if (isNonFabricAccessory) "" else item.tagList.firstOrNull { it in FashionRules.MATERIAL_TAGS }.orEmpty()
        }
        val material = rawMaterial
            .replace("/", " 또는 ")
            .trim()
            .takeIf { it.isNotEmpty() && !baseLabel.contains(it) }
        return listOfNotNull(color, material, baseLabel).joinToString(" ")
    }

    private fun String.hasAny(vararg words: String): Boolean = words.any { contains(it) }
}
