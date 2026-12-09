package com.jeoninhighschool.vstyle.ai

import com.jeoninhighschool.vstyle.data.ClothingItem

/** 코드가 고른 코디 1벌. [reasons]는 왜 골랐는지, [cautions]는 아쉬운 점이다. */
class Outfit(
    val items: List<ClothingItem>,
    val score: Float,
    val reasons: List<String>,
    val cautions: List<String>,
    // 코디에 곁들이는 모자, 안경, 시계 같은 액세서리. 점수와 [items]에는 영향을 주지 않는다.
    val accessories: List<ClothingItem> = emptyList()
) {
    fun describeItems(): String =
        (items + accessories).joinToString("\n") { "• ${it.category}: ${it.label}" }
}

/**
 * [outfits]는 점수가 높은 순서다. 코디를 만들 수 없으면 비어 있고 [missing]에 부족한 종류가 들어 있다.
 * [warnings]는 어떤 코디를 골라도 해당하는 주의 사항이다.
 */
class OutfitPlan(
    val outfits: List<Outfit>,
    val warnings: List<String>,
    val missing: List<String>,
    val suggestion: OutfitSuggestion? = null,
    // 사용자가 고른 옷으로는 코디를 만들 수 없는 이유. 있으면 이 안내만 보여 준다.
    val problem: String? = null
)

/**
 * 옷장에 옷이 있지만 코디를 완성하기에는 부족할 때(예: 신발만 있음)의 제안.
 * [suggestions]는 (부족한 카테고리, 어울리는 옷 후보) 목록이다. 후보는 코드가 정하고 옷장에 없는 옷이다.
 */
class OutfitSuggestion(
    val owned: List<ClothingItem>,
    val suggestions: List<Pair<String, List<String>>>,
    val reasons: List<String>,
    // 카테고리별 전체 후보. [suggestions]가 그 안에서 코드가 고른 기본 선택이고, LLM은 이 풀에서 번호로 고른다.
    val pool: List<Pair<String, List<String>>> = suggestions
) {
    /**
     * LLM이 고른 번호(1부터)로 제안을 다시 만든다. 모든 카테고리에서 정해진 개수만큼 풀 안의 서로 다른 번호를 골랐을 때만
     * 인정하고, 하나라도 규칙에 어긋나면 null이라 호출한 쪽이 코드가 고른 기본 선택을 쓴다.
     */
    fun withPicks(picks: Map<String, List<Int>>): OutfitSuggestion? {
        val chosen = suggestions.map { (category, defaults) ->
            val candidates = pool.firstOrNull { it.first == category }?.second ?: return null
            val indexes = picks[category]?.distinct() ?: return null
            if (indexes.size != defaults.size || indexes.any { it !in 1..candidates.size }) return null
            category to indexes.map { candidates[it - 1] }
        }
        return OutfitSuggestion(owned, chosen, reasons, pool)
    }

    fun describe(): String = buildString {
        // 신발이나 가방을 "옷"이라고 부르지 않도록 종류별로 나눠 적는다
        owned.groupBy { it.category }.entries.forEachIndexed { i, (category, items) ->
            if (i > 0) append("\n")
            append("• 등록된 $category: ${items.joinToString(", ") { it.label }}")
        }
        suggestions.forEach { (category, picks) -> append("\n• 추천 $category: ${picks.joinToString(", ")}") }
    }
}

/**
 * 날씨, 상황, 옷장 정보와 규칙 표([FashionRules])로 입을 수 있는 코디를 계산한다.
 * 옷은 이 객체가 고르고, LLM은 고른 코디에 대한 설명만 쓴다. 그래서 옷장에 없는 옷이 추천되지 않는다.
 * 점수 기준은 날씨(계절 적합도), 상황(스타일 태그), 색 조합, 패턴 충돌이다.
 */
object OutfitPlanner {

    private const val COLD_BELOW = 15   // 이 기온 미만이면 아우터를 포함한다
    private const val MAX_OUTFITS = 5
    private const val POOL_COLORS = 4  // LLM이 고를 후보 풀에 쓰는 색의 수

    private const val MAX_ACCESSORIES = 3
    private const val WINTER_ACCESSORY_BELOW = 12  // 이 기온 미만일 때만 목도리, 장갑, 비니를 곁들인다
    private const val PREFERENCE_REASON_THRESHOLD = 0.18f

    // 액세서리 부위 -> 옷 이름에 든 단어. 한 부위에는 하나만 곁들인다.
    private val ACCESSORY_SLOTS = linkedMapOf(
        "머리" to listOf("모자", "비니", "캡"),
        "안경" to listOf("안경", "선글라스"),
        "목" to listOf("목걸이", "목도리", "머플러", "스카프"),
        "손목" to listOf("시계"),
        "허리" to listOf("벨트"),
        "손" to listOf("장갑"),
        "귀" to listOf("귀걸이"),
        "가방" to listOf("가방", "백팩", "핸드백")
    )
    private val WINTER_ACCESSORIES = listOf("목도리", "머플러", "장갑", "비니")

    // 코디 조합에 들어가는 종류. 가방, 모자 같은 것은 고정 대상이 아니다.
    private val WEARABLE = setOf("상의", "하의", "원피스", "아우터", "신발")
    private val PATTERN_TAGS = setOf("스트라이프", "체크", "꽃무늬", "도트", "프린트/로고")
    private val STYLE_TAGS = setOf("캐주얼", "포멀", "스포티", "스트리트", "미니멀", "빈티지")

    fun plan(request: LlmStylistRequest, rules: FashionRules): OutfitPlan {
        val items = request.closetItems
        val pinned = request.pinned.filter { it.category in WEARABLE }
        pinConflict(pinned)?.let { return OutfitPlan(emptyList(), emptyList(), emptyList(), problem = it) }

        // 사용자가 고른 옷이 있는 종류는 그 옷 하나로 정해진다. 원피스와 상의/하의는 함께 입지 않는다.
        fun candidates(category: String): List<ClothingItem> =
            pinned.firstOrNull { it.category == category }?.let { listOf(it) } ?: items.filter { it.category == category }
        val pinnedDress = pinned.any { it.category == "원피스" }
        val pinnedSeparates = pinned.any { it.category == "상의" || it.category == "하의" }
        val tops = if (pinnedDress) emptyList() else candidates("상의")
        val bottoms = if (pinnedDress) emptyList() else candidates("하의")
        val outers = candidates("아우터")
        val dresses = if (pinnedSeparates) emptyList() else candidates("원피스")
        val shoes = candidates("신발")
        val pinnedOuter = pinned.any { it.category == "아우터" }

        val bases = buildList<List<ClothingItem>> {
            for (top in tops) for (bottom in bottoms) add(listOf(top, bottom))
            for (dress in dresses) add(listOf(dress))
        }
        val temperature = parseTemperature(request.weatherInfo)
        val cold = temperature != null && temperature < COLD_BELOW
        val wantedStyles = ClosetQueryParser.parse(request.situation).tags.filter { it in STYLE_TAGS }.toSet()

        if (bases.isEmpty()) {
            val missing = buildList {
                if (dresses.isEmpty() && tops.isEmpty()) add("상의")
                if (dresses.isEmpty() && bottoms.isEmpty()) add("하의")
            }
            // 고른 옷이 있으면 그 옷에 어울리는 옷을 제안한다
            return OutfitPlan(emptyList(), emptyList(), missing, suggest(pinned.ifEmpty { items }, missing, temperature, wantedStyles, rules, request.preferences))
        }

        val warnings = mutableListOf<String>()
        val candidates = bases
            .flatMap { base -> if ((cold || pinnedOuter) && outers.isNotEmpty()) outers.map { base + it } else listOf(base) }
            .flatMap { outfit -> if (shoes.isEmpty()) listOf(outfit) else shoes.map { outfit + it } }
        if (cold && outers.isEmpty()) {
            warnings += "추운 날씨인데 등록된 아우터가 없어요. 따뜻한 겉옷을 챙겨 입으세요."
        }

        val outfits = candidates
            .map { evaluate(it, temperature, wantedStyles, rules, request.preferences) }
            .sortedWith(compareByDescending<Outfit> { it.score }.thenBy { outfit -> outfit.items.joinToString { it.label } })
            .take(MAX_OUTFITS)
            .map { outfit -> if (pinned.isEmpty()) outfit else withPinnedNote(outfit, pinned) }
            .map { outfit -> withAccessories(outfit, items.filter { it.category == "액세서리" }, temperature, rules) }
        return OutfitPlan(outfits, warnings, emptyList())
    }

    /**
     * 옷장의 액세서리 중 코디에 어울리는 것을 부위별로 하나씩, 최대 [MAX_ACCESSORIES]개 곁들인다.
     * 색이 코디와 부딪히는 것(규칙 표의 avoid)과 계절에 맞지 않는 겨울용품(목도리, 장갑, 비니)은 뺀다.
     */
    private fun withAccessories(outfit: Outfit, owned: List<ClothingItem>, temperature: Int?, rules: FashionRules): Outfit {
        if (owned.isEmpty()) return outfit
        val outfitColors = outfit.items.map { it.colorTag }
        val bySlot = owned.mapNotNull { item ->
            val slot = ACCESSORY_SLOTS.entries.firstOrNull { (_, words) -> words.any { it in item.label } }?.key
                ?: return@mapNotNull null
            if (WINTER_ACCESSORIES.any { it in item.label } && (temperature == null || temperature >= WINTER_ACCESSORY_BELOW)) {
                return@mapNotNull null
            }
            val fit = outfitColors.sumOf { pairScore(item.colorTag, it, rules).toDouble() }.toFloat()
            if (fit < 0f) null else Triple(slot, item, fit)
        }.groupBy { it.first }
        val picked = bySlot.values
            .map { candidates -> candidates.sortedWith(compareByDescending<Triple<String, ClothingItem, Float>> { it.third }.thenBy { it.second.label }).first() }
            .sortedWith(compareByDescending<Triple<String, ClothingItem, Float>> { it.third }.thenBy { it.second.label })
            .take(MAX_ACCESSORIES)
            .map { it.second }
        if (picked.isEmpty()) return outfit
        return Outfit(
            outfit.items,
            outfit.score,
            outfit.reasons + "${picked.joinToString(", ") { it.label }}을(를) 더해 마무리했어요.",
            outfit.cautions,
            picked
        )
    }

    /** 사용자가 고른 옷끼리 함께 입을 수 없으면 그 이유를, 괜찮으면 null을 돌려준다. */
    private fun pinConflict(pinned: List<ClothingItem>): String? {
        pinned.groupBy { it.category }.entries.firstOrNull { it.value.size > 1 }?.let {
            return "${it.key}은(는) 하나만 고를 수 있어요. 하나만 남기고 다시 선택해 주세요."
        }
        val categories = pinned.map { it.category }.toSet()
        if ("원피스" in categories && ("상의" in categories || "하의" in categories)) {
            return "원피스는 상의나 하의와 함께 입지 않아요. 원피스만 고르거나 상의와 하의를 골라 주세요."
        }
        return null
    }

    private fun withPinnedNote(outfit: Outfit, pinned: List<ClothingItem>): Outfit =
        Outfit(
            outfit.items,
            outfit.score,
            listOf("직접 고르신 ${pinned.joinToString(", ") { it.label }}을(를) 중심으로 맞춘 코디예요.") + outfit.reasons,
            outfit.cautions
        )

    /**
     * 가진 옷만으로는 코디를 만들 수 없을 때, 부족한 종류에 어떤 옷이 어울릴지 제안한다.
     * 색은 가진 옷과의 궁합(규칙 표의 colorGuide)과 스타일별 색으로 고르고, 옷 종류는 기온대와 격식에 맞는 목록에서 고른다.
     * 신발이 있으면 신발 종류별 성향(shoeProfiles)도 반영한다. 예: 구두는 단정하게, 샌들은 기온과 상관없이 가볍게.
     */
    private fun suggest(
        items: List<ClothingItem>,
        missing: List<String>,
        temperature: Int?,
        wantedStyles: Set<String>,
        rules: FashionRules,
        preferences: StylePreferences = StylePreferences()
    ): OutfitSuggestion? {
        if (items.isEmpty()) return null

        val shoeLabel = items.firstOrNull { it.category == "신발" }?.label.orEmpty()
        val shoe = rules.shoeProfiles.entries.firstOrNull { (kind, _) -> kind in shoeLabel }?.value
        val band = shoe?.band ?: weatherBand(temperature)
        // 상황을 말하지 않았을 때만 신발 성향을 따른다
        val formality = formalityOf(wantedStyles) ?: shoe?.formality ?: "casual"
        val cold = temperature != null && temperature < COLD_BELOW

        val colors = suggestColors(items.map { it.colorTag }, wantedStyles, rules, preferences)
        // 기본 선택(suggestions)은 코드가 고르고, 후보 풀(pools)은 LLM이 그 안에서 고를 수 있게 더 넓게 만든다
        val suggestions = mutableListOf<Pair<String, List<String>>>()
        val pools = mutableListOf<Pair<String, List<String>>>()
        fun offer(category: String, templates: List<String>, offerColors: List<String>) {
            suggestions += category to pick(templates, offerColors)
            pools += category to pool(templates, offerColors)
        }
        if ("상의" in missing) offer("상의", rules.garments.tops.of(formality).of(band), colors)
        if ("하의" in missing) offer("하의", rules.garments.bottoms.of(formality).of(band), colors)
        if (cold && items.none { it.category == "아우터" }) {
            val outers = if (temperature!! < 10) rules.garments.outers.cold else rules.garments.outers.cool
            val outerColors = colors.filter { it in rules.neutralColors }.ifEmpty { listOf("블랙", "베이지", "그레이") }
            offer("아우터", outers, outerColors)
        }

        val hasChromatic = items.any { it.colorTag !in rules.neutralColors }
        val reasons = buildList {
            if (temperature != null) add("기온 ${temperature}°C에 맞춰 골랐어요.")
            if (wantedStyles.isNotEmpty()) add("${wantedStyles.joinToString("/")} 느낌에 맞는 종류예요.")
            // 상황을 말한 경우에는 신발 성향이 적용되지 않으므로 신발 설명도 붙이지 않는다
            if (wantedStyles.isEmpty()) shoe?.reason?.let { add(it) }
            add(
                if (hasChromatic) "가지고 계신 옷의 색이 눈에 띄는 편이라 어울리는 색으로 맞췄어요."
                else "가지고 계신 옷이 무채색이라 다른 무채색과 두루 잘 어울려요."
            )
            if (cold) shoe?.coldWarning?.let { add(it) }
            if (temperature != null && temperature >= 26) shoe?.hotWarning?.let { add(it) }
        }
        return OutfitSuggestion(items, suggestions, reasons, pools)
    }

    /**
     * 가진 옷의 색과 궁합이 좋은 색을 점수순으로 돌려준다. 궁합이 나쁜 색은 뺀다.
     * 점수가 같으면 규칙 표의 기본 순서를 따르고, 같은 색은 조금 불리하게 본다.
     */
    private fun suggestColors(
        ownedColors: List<String>,
        wantedStyles: Set<String>,
        rules: FashionRules,
        preferences: StylePreferences = StylePreferences()
    ): List<String> {
        val stylePalette = wantedStyles.flatMap { rules.stylePalettes[it].orEmpty() }.toSet()
        val ranked = rules.colorGuide.keys
            .map { color ->
                var score = if (color in stylePalette) 1f else 0f
                score += (preferences.colors[color] ?: 0f) * 0.5f
                for (owned in ownedColors) {
                    score += pairScore(color, owned, rules) - if (color == owned) 0.5f else 0f
                }
                color to score
            }
            .filter { it.second >= 0f }
            .sortedWith(
                compareByDescending<Pair<String, Float>> { it.second }
                    .thenBy { (color, _) -> rules.defaultColorOrder.indexOf(color).takeIf { it >= 0 } ?: Int.MAX_VALUE }
            )
            .map { it.first }
        return ranked.ifEmpty { rules.neutralColors.filter { it != "기본" }.take(3) }
    }

    /** 두 색의 궁합 점수. 규칙 표에 있으면 그것을 쓰고, 없으면 무채색 여부로 판단한다. */
    private fun pairScore(a: String, b: String, rules: FashionRules): Float {
        val guideA = rules.colorGuide[a]
        val guideB = rules.colorGuide[b]
        if (guideA != null && b in guideA.avoid || guideB != null && a in guideB.avoid) return -1.5f
        if (guideA != null && b in guideA.match || guideB != null && a in guideB.match) return 1f
        return when {
            a in rules.neutralColors || b in rules.neutralColors -> 0.5f
            a == b -> 1f
            else -> -1.5f
        }
    }

    /** 말한 상황의 격식. 스타일을 말하지 않았으면 null. */
    private fun formalityOf(wantedStyles: Set<String>): String? = when {
        "포멀" in wantedStyles -> "formal"
        "스포티" in wantedStyles -> "sporty"
        wantedStyles.isNotEmpty() -> "casual"
        else -> null
    }

    private fun weatherBand(temperature: Int?): String = when {
        temperature == null -> "mild"
        temperature < 10 -> "cold"
        temperature < 20 -> "cool"
        temperature < 26 -> "mild"
        else -> "hot"
    }

    // LLM이 고를 후보 풀: 색 후보(최대 POOL_COLORS개) x 종류 템플릿 전부. pick()이 고르는 기본 선택은 모두 이 안에 들어 있다.
    private fun pool(templates: List<String>, colors: List<String>): List<String> =
        colors.take(POOL_COLORS).flatMap { color -> templates.map { it.replace("{c}", color) } }

    // 색 후보를 최대 3개까지 종류 템플릿에 번갈아 끼워 후보를 만든다
    private fun pick(templates: List<String>, colors: List<String>): List<String> =
        colors.take(3).mapIndexed { index, color -> templates[index % templates.size].replace("{c}", color) }

    /** "기온 5°C, 쌀쌀함"에서 기온을 읽는다. 숫자가 없으면 날씨 표현으로 대략 짐작하고, 그것도 없으면 null. */
    fun parseTemperature(weather: String): Int? {
        Regex("(-?\\d+)\\s*°?\\s*C", RegexOption.IGNORE_CASE).find(weather)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        return when {
            weather.contains("매우 춥") -> -3
            weather.contains("쌀쌀") || weather.contains("추움") -> 8
            weather.contains("선선") -> 13
            weather.contains("포근") -> 21
            weather.contains("무덥") || weather.contains("더움") -> 28
            else -> null
        }
    }

    private fun evaluate(
        items: List<ClothingItem>,
        temperature: Int?,
        wantedStyles: Set<String>,
        rules: FashionRules,
        preferences: StylePreferences = StylePreferences()
    ): Outfit {
        var score = 0f
        val reasons = mutableListOf<String>()
        val cautions = mutableListOf<String>()

        // 날씨
        if (temperature != null) {
            val seasonScores = items.map { it to seasonScore(it.season, temperature) }
            score += seasonScores.sumOf { it.second.toDouble() }.toFloat()
            seasonScores.filter { it.second < 0 }.forEach { (item, _) ->
                cautions += "${item.label}은(는) 오늘 날씨(${temperature}°C)에 조금 맞지 않을 수 있어요."
            }
            when {
                items.any { it.category == "아우터" } -> reasons += "기온 ${temperature}°C로 쌀쌀해서 아우터를 포함했어요."
                temperature >= 26 -> reasons += "기온 ${temperature}°C로 더워서 가벼운 옷 위주로 골랐어요."
                seasonScores.all { it.second >= 0 } -> reasons += "기온 ${temperature}°C에 무난한 옷이에요."
            }
        }

        // 상황(스타일 태그)
        if (wantedStyles.isNotEmpty()) {
            val matched = items.count { item -> item.tagList.any { it in wantedStyles } }
            val conflicting = items.count { item ->
                item.tagList.any { it in STYLE_TAGS && it !in wantedStyles } && item.tagList.none { it in wantedStyles }
            }
            score += matched - 0.5f * conflicting
            if (matched > 0) reasons += "${wantedStyles.joinToString("/")} 느낌에 맞는 옷을 골랐어요."
        }

        // 색 조합: 규칙 표의 궁합을 쓰고, 표에 없는 조합은 무채색이면 무난, 튀는 색끼리는 같은 계열일 때만 좋게 본다
        val colors = items.map { it.colorTag }
        for (i in colors.indices) {
            for (j in i + 1 until colors.size) {
                score += pairScore(colors[i], colors[j], rules)
            }
        }
        val chromatic = colors.filter { it !in rules.neutralColors }
        when {
            colors.size > 1 && chromatic.isEmpty() -> reasons += "무채색 위주라 안정적으로 어울려요."
            chromatic.size > 1 && chromatic.toSet().size == 1 -> reasons += "같은 계열 색이라 통일감이 있어요."
            chromatic.size == 1 && colors.size > 1 -> reasons += "포인트 색 하나에 무난한 색을 맞췄어요."
        }

        // 색 이름과 밝기: 색을 잘 구분하지 못해도 조합이 어떻게 보이는지 글로 알 수 있게 한다
        val distinctColors = colors.distinct()
        val pairs = distinctColors.flatMapIndexed { i, x -> distinctColors.drop(i + 1).map { y -> x to y } }
        pairs.firstNotNullOfOrNull { (x, y) -> ColorTone.pairNote(x, y) }?.let { reasons += it }
        pairs.firstNotNullOfOrNull { (x, y) -> ColorTone.confusableNote(x, y, rules.neutralColors.toSet()) }?.let { cautions += it }

        // 패턴: 무늬 있는 옷이 둘 이상이면 어수선하다
        if (items.count { item -> item.tagList.any { it in PATTERN_TAGS } } >= 2) {
            score -= 2f
            cautions += "무늬가 있는 옷이 둘 이상이라 조금 복잡해 보일 수 있어요."
        }

        score += materialScore(items, temperature, wantedStyles, rules, reasons, cautions)
        score += formScore(items, temperature, rules, cautions)

        val prefMatch = preferences.scoreOutfit(items)
        if (prefMatch.bonus > 0f) {
            score += prefMatch.bonus
            if (prefMatch.bonus >= PREFERENCE_REASON_THRESHOLD && prefMatch.matchedLabels.isNotEmpty()) {
                reasons += "커뮤니티에서 좋아요를 누르신 취향(${prefMatch.matchedLabels.take(2).joinToString(", ")})을 반영했어요."
            }
        }

        return Outfit(items, score, reasons, cautions)
    }

    /**
     * 재질(CLIP 태그) 점수. 기온대에 맞는 재질은 조금 더하고 안 맞으면 더 깎는다. 말한 상황의 격식에 어울리는 재질은 더하고
     * 피할 재질은 깎는다. 같은 재질이 겹치면(예: 데님 상하의) 깎는다. 재질 판별이 틀릴 수 있어서 큰 점수는 주지 않는다.
     */
    private fun materialScore(
        items: List<ClothingItem>,
        temperature: Int?,
        wantedStyles: Set<String>,
        rules: FashionRules,
        reasons: MutableList<String>,
        cautions: MutableList<String>
    ): Float {
        val materials = rules.materials
        // 신발의 재질(가죽 구두 등)은 옷과 겹쳐 입는 문제가 아니라서 같은 재질 검사에서는 뺀다
        val materialOf = items.associateWith { item -> item.tagList.firstOrNull { it in FashionRules.MATERIAL_TAGS } }
        var score = 0f

        if (temperature != null) {
            val band = weatherBand(temperature)
            val fits = mutableListOf<String>()
            for ((item, material) in materialOf) {
                val bands = materials.bands[material] ?: continue
                if (band in bands) {
                    score += 0.5f
                    fits += material!!
                } else {
                    score -= 1.5f
                    cautions += "${item.label}의 ${material} 소재는 오늘 기온(${temperature}°C)에 맞지 않을 수 있어요."
                }
            }
            if (fits.isNotEmpty() && cautions.none { it.contains("소재는 오늘 기온") }) {
                reasons += "${fits.distinct().joinToString(", ")} 소재가 오늘 기온에 잘 맞아요."
            }
        }

        formalityOf(wantedStyles)?.let { formality ->
            val lists = materials.formality[formality] ?: return@let
            for ((item, material) in materialOf) {
                if (material == null) continue
                when (material) {
                    in lists.good -> score += 0.5f
                    in lists.avoid -> {
                        score -= 1f
                        cautions += "${item.label}의 ${material} 소재는 말씀하신 자리와 조금 어울리지 않을 수 있어요."
                    }
                }
            }
        }

        materialOf.entries.filter { it.key.category != "신발" && it.value != null }
            .groupBy({ it.value!! }, { it.key })
            .filter { (_, same) -> same.size >= 2 }
            .forEach { (material, _) ->
                val message = materials.repeatCaution[material] ?: return@forEach
                score -= 1f
                cautions += message
            }
        return score
    }

    /** 옷 이름에 든 형태(반바지, 반팔, 민소매, 스커트 등)가 오늘 기온대에 안 맞으면 깎는다. 규칙 표의 forms를 쓴다. */
    private fun formScore(items: List<ClothingItem>, temperature: Int?, rules: FashionRules, cautions: MutableList<String>): Float {
        if (temperature == null) return 0f
        val band = weatherBand(temperature)
        var score = 0f
        for (item in items) {
            val rule = rules.forms.firstOrNull { form -> band in form.avoidBands && form.keywords.any { it in item.label } } ?: continue
            score -= 2f
            cautions += "${item.label}: ${rule.caution}"
        }
        return score
    }

    /** 옷의 계절 정보가 기온에 맞는 정도. 클수록 잘 맞고, 음수는 맞지 않는다. */
    private fun seasonScore(season: String, temperature: Int): Float {
        return when {
            temperature < 10 -> when (season) {
                "여름" -> -3f
                "겨울/봄가을" -> 1f
                else -> 0f   // 봄/가을, 사계절 옷은 겹쳐 입으면 된다
            }
            temperature < 20 -> when (season) {
                "여름" -> -2f
                "봄/가을", "겨울/봄가을" -> 1f
                "사계절" -> 0.5f
                else -> 0f
            }
            temperature < 26 -> when (season) {
                "여름", "봄/가을" -> 1f
                "겨울/봄가을" -> -1f
                "사계절" -> 0.5f
                else -> 0f
            }
            else -> when (season) {
                "여름" -> 1f
                "봄/가을" -> -1f
                "겨울/봄가을" -> -3f
                else -> 0f
            }
        }
    }
}
