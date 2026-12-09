package com.jeoninhighschool.vstyle.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 코디 추천 규칙 표. assets/fashion_rules.json에서 읽으며, 코드를 고치지 않고 파일만 고쳐도 반영된다.
 * 색 궁합, 스타일별 색, 신발 종류별 성향, 날씨/격식에 맞는 옷 종류를 담고 있다.
 */
@Serializable
class FashionRules(
    val schemaVersion: Int,
    val neutralColors: Set<String>,
    val colorGuide: Map<String, ColorGuide>,
    val defaultColorOrder: List<String>,
    val stylePalettes: Map<String, List<String>>,
    val shoeProfiles: Map<String, ShoeProfile>,
    val garments: Garments,
    // 아래 두 항목은 없는 규칙 표(예전 버전)도 읽을 수 있게 기본값을 둔다
    val materials: Materials = Materials(),
    val forms: List<FormRule> = emptyList()
) {
    /**
     * 재질(CLIP 태그) 규칙. [bands]는 재질별로 어울리는 기온대, [formality]는 격식(formal/casual/sporty)별로 어울리는/피할 재질,
     * [repeatCaution]은 같은 재질이 둘 이상일 때 보여 줄 주의 문구다. 재질 판별은 완벽하지 않아서 점수를 조금 더하고 빼는 데만 쓴다.
     */
    @Serializable
    class Materials(
        val bands: Map<String, List<String>> = emptyMap(),
        val formality: Map<String, FormalityMaterials> = emptyMap(),
        val repeatCaution: Map<String, String> = emptyMap()
    )

    @Serializable
    class FormalityMaterials(val good: List<String> = emptyList(), val avoid: List<String> = emptyList())

    /** 옷 이름에 [keywords] 중 하나가 들어 있고 오늘 기온대가 [avoidBands]이면 [caution]을 보여 주고 점수를 깎는다. 예: 반바지는 추울 때. */
    @Serializable
    class FormRule(val keywords: List<String>, val avoidBands: List<String>, val caution: String)

    /** [match]는 잘 어울리는 색, [avoid]는 피할 색. 둘 다 아니면 중립이다. */
    @Serializable
    class ColorGuide(val match: List<String> = emptyList(), val avoid: List<String> = emptyList())

    /**
     * 신발 종류별 성향. [formality]는 상황을 말하지 않았을 때 기본으로 삼을 격식(formal/casual/sporty),
     * [band]는 날씨와 상관없이 맞출 기온대(예: 샌들은 hot), 나머지는 안내 문구다.
     */
    @Serializable
    class ShoeProfile(
        val formality: String? = null,
        val band: String? = null,
        val reason: String? = null,
        val coldWarning: String? = null,
        val hotWarning: String? = null
    )

    @Serializable
    class Garments(val tops: GarmentTable, val bottoms: GarmentTable, val outers: OuterLists)

    /** 격식(formal/casual/sporty)별 옷 종류 목록. */
    @Serializable
    class GarmentTable(val formal: BandLists, val casual: BandLists, val sporty: BandLists) {
        fun of(formality: String): BandLists = when (formality) {
            "formal" -> formal
            "sporty" -> sporty
            else -> casual
        }
    }

    /** 기온대(cold 10도 미만, cool 20도 미만, mild 26도 미만, hot 그 이상)별 옷 종류. {c}는 색이 들어갈 자리다. */
    @Serializable
    class BandLists(
        val cold: List<String>,
        val cool: List<String>,
        val mild: List<String>,
        val hot: List<String>
    ) {
        fun of(band: String): List<String> = when (band) {
            "cold" -> cold
            "cool" -> cool
            "hot" -> hot
            else -> mild
        }
    }

    @Serializable
    class OuterLists(val cold: List<String>, val cool: List<String>)

    /** [rules]가 null이면 쓸 수 없는 파일이고 [problems]에 이유가 들어 있다. */
    class Checked(val rules: FashionRules?, val problems: List<String>)

    companion object {
        /** 이 앱이 이해하는 규칙 파일의 형식 버전. 서버의 파일이 다른 버전이면 쓰지 않는다. */
        const val SUPPORTED_SCHEMA = 1

        /** tools/clip/generate_tag_embeddings.py가 붙이는 재질 태그 이름 */
        val MATERIAL_TAGS = setOf("데님", "니트", "가죽", "면", "패딩", "플리스", "린넨", "코듀로이", "울/트위드")
        private val BANDS = setOf("cold", "cool", "mild", "hot")
        private val FORMALITIES = setOf("formal", "casual", "sporty")

        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): FashionRules = json.decodeFromString(serializer(), text)

        /** 읽고 [validate]까지 통과한 경우에만 규칙을 돌려준다. 서버에서 받은 파일을 쓰기 전에 거르는 용도다. */
        fun check(text: String): Checked {
            val rules = try {
                parse(text)
            } catch (e: Exception) {
                return Checked(null, listOf("JSON을 읽지 못했어요: ${e.message}"))
            }
            val problems = validate(rules)
            return Checked(if (problems.isEmpty()) rules else null, problems)
        }

        /** 규칙 표가 일관된지 검사해 문제 목록을 돌려준다. 비어 있으면 문제없다. */
        fun validate(rules: FashionRules): List<String> = buildList {
            if (rules.schemaVersion != SUPPORTED_SCHEMA) {
                add("형식 버전 ${rules.schemaVersion}은(는) 이 앱이 지원하지 않아요 (지원: $SUPPORTED_SCHEMA)")
            }

            val colors = rules.colorGuide.keys
            val detectable = ClosetQueryParser.COLOR_NAMES.toSet()
            if (colors != detectable) add("colorGuide의 색이 앱이 인식하는 색과 달라요: $colors / $detectable")
            if (!colors.containsAll(rules.defaultColorOrder)) add("defaultColorOrder에 알 수 없는 색이 있어요")

            for ((color, guide) in rules.colorGuide) {
                if (!colors.containsAll(guide.match) || !colors.containsAll(guide.avoid)) add("$color: match/avoid에 알 수 없는 색이 있어요")
                if (color in guide.match || color in guide.avoid) add("$color: 자기 자신을 가리켜요")
                if (guide.match.intersect(guide.avoid.toSet()).isNotEmpty()) add("$color: match와 avoid가 겹쳐요")
                for (other in guide.match) {
                    if (rules.colorGuide[other]?.avoid?.contains(color) == true) add("$color 는 $other 와 어울린다고 했는데 $other 는 $color 를 피하라고 해요")
                }
            }

            val styles = setOf("포멀", "캐주얼", "스포티", "스트리트", "미니멀", "빈티지")
            if (!styles.containsAll(rules.stylePalettes.keys)) add("stylePalettes에 알 수 없는 스타일이 있어요")
            if (rules.stylePalettes.values.any { !colors.containsAll(it) }) add("stylePalettes에 알 수 없는 색이 있어요")

            if (rules.shoeProfiles.values.any { it.formality !in listOf(null, "formal", "casual", "sporty") }) add("shoeProfiles의 formality가 올바르지 않아요")
            if (rules.shoeProfiles.values.any { it.band !in listOf(null, "cold", "cool", "mild", "hot") }) add("shoeProfiles의 band가 올바르지 않아요")
            // tools/clip/generate_tag_embeddings.py가 만드는 신발 품목 이름
            for (label in listOf("운동화", "구두", "부츠", "샌들/슬리퍼")) {
                if (rules.shoeProfiles.keys.none { it in label }) add("$label 에 맞는 신발 성향이 없어요")
            }

            val garmentLists = listOf(rules.garments.tops, rules.garments.bottoms).flatMap { table ->
                listOf(table.formal, table.casual, table.sporty).flatMap { listOf(it.cold, it.cool, it.mild, it.hot) }
            } + listOf(rules.garments.outers.cold, rules.garments.outers.cool)
            if (garmentLists.any { it.isEmpty() }) add("garments에 비어 있는 목록이 있어요")
            if (garmentLists.any { list -> list.any { "{c}" !in it } }) add("garments의 옷 종류에 {c}(색 자리)가 빠진 것이 있어요")

            val materials = rules.materials
            if (!MATERIAL_TAGS.containsAll(materials.bands.keys + materials.repeatCaution.keys)) add("materials에 앱이 모르는 재질이 있어요")
            if (materials.bands.values.any { !BANDS.containsAll(it) }) add("materials.bands의 기온대가 올바르지 않아요")
            if (!FORMALITIES.containsAll(materials.formality.keys)) add("materials.formality의 격식이 올바르지 않아요")
            for ((formality, lists) in materials.formality) {
                if (!MATERIAL_TAGS.containsAll(lists.good + lists.avoid)) add("materials.formality.${formality}에 앱이 모르는 재질이 있어요")
                if (lists.good.intersect(lists.avoid.toSet()).isNotEmpty()) add("materials.formality.${formality}의 good과 avoid가 겹쳐요")
            }
            for (form in rules.forms) {
                if (form.keywords.isEmpty() || form.keywords.any { it.isBlank() }) add("forms에 비어 있는 키워드가 있어요")
                if (form.avoidBands.isEmpty() || !BANDS.containsAll(form.avoidBands)) add("forms의 avoidBands가 올바르지 않아요: ${form.keywords}")
                if (form.caution.isBlank()) add("forms에 주의 문구가 빠진 것이 있어요: ${form.keywords}")
            }
        }
    }
}
