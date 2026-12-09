package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.FashionRules
import com.jeoninhighschool.vstyle.ai.LlmStylistRequest
import com.jeoninhighschool.vstyle.ai.OutfitPlanner
import com.jeoninhighschool.vstyle.data.ClothingItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OutfitPlannerTest {

    // 앱에 실제로 들어가는 규칙 표를 그대로 읽어 검증한다 (단위 테스트의 작업 폴더는 app 모듈)
    private val rules = FashionRules.parse(File("src/main/assets/fashion_rules.json").readText())

    private fun plan(request: LlmStylistRequest) = OutfitPlanner.plan(request, rules)

    private var nextId = 1L

    private fun item(
        category: String,
        label: String,
        color: String = "기본",
        season: String = "사계절",
        tags: String = ""
    ) = ClothingItem(id = nextId++, category = category, label = label, colorTag = color, season = season, tags = tags)

    private fun request(weather: String, situation: String, vararg items: ClothingItem) =
        LlmStylistRequest(weatherInfo = weather, situation = situation, closetItems = items.toList())

    private val whiteShirt = item("상의", "화이트 긴팔 셔츠", "화이트", "봄/가을", "포멀")
    private val hoodie = item("상의", "블루 후드티", "블루", "봄/가을", "캐주얼")
    private val navySlacks = item("하의", "네이비 슬랙스", "네이비", "사계절", "포멀")
    private val yellowShorts = item("하의", "옐로우 반바지", "옐로우", "여름")
    private val blackCoat = item("아우터", "블랙 코트", "블랙", "겨울/봄가을")

    @Test
    fun plan_coldInterview_picksFormalLayeredOutfit() {
        val plan = plan(
            request("기온 5°C, 쌀쌀함", "면접", whiteShirt, hoodie, navySlacks, yellowShorts, blackCoat)
        )

        val best = plan.outfits.first()
        assertEquals(setOf(whiteShirt, navySlacks, blackCoat), best.items.toSet())
        assertTrue(plan.warnings.isEmpty())
        assertTrue(best.reasons.any { it.contains("아우터") })
    }

    @Test
    fun plan_cold_alwaysIncludesOuterAndAvoidsSummerClothes() {
        val plan = plan(
            request("기온 5°C, 쌀쌀함", "일상 데일리 룩", whiteShirt, navySlacks, yellowShorts, blackCoat)
        )

        assertTrue(plan.outfits.all { outfit -> outfit.items.any { it.category == "아우터" } })
        assertEquals(navySlacks, plan.outfits.first().items[1])
        assertTrue(plan.outfits.last().cautions.any { it.contains("조금 맞지 않을 수") })
    }

    @Test
    fun plan_addsOneAccessoryPerSlotAndKeepsItemsUnchanged() {
        val watch = item("액세서리", "블랙 시계", "블랙")
        val bag = item("액세서리", "블랙 가방 (핸드백)", "블랙")
        val glasses = item("액세서리", "블랙 안경/선글라스", "블랙")
        val glasses2 = item("액세서리", "화이트 안경/선글라스", "화이트")
        val outfit = plan(
            request("기온 20°C, 포근함", "일상 데일리 룩", whiteShirt, navySlacks, watch, bag, glasses, glasses2)
        ).outfits.first()

        assertEquals(setOf(whiteShirt, navySlacks), outfit.items.toSet())
        assertEquals(3, outfit.accessories.size)
        assertEquals(1, outfit.accessories.count { "안경" in it.label })
        assertTrue(outfit.describeItems().contains("액세서리: 블랙 시계"))
        assertTrue(outfit.reasons.any { it.contains("더해 마무리") })
    }

    @Test
    fun plan_winterAccessoriesOnlyWhenCold() {
        val scarf = item("액세서리", "블랙 목도리/스카프", "블랙", "겨울")
        val cap = item("액세서리", "블랙 모자", "블랙")

        val mild = plan(request("기온 20°C, 포근함", "일상 데일리 룩", whiteShirt, navySlacks, scarf, cap)).outfits.first()
        assertEquals(listOf(cap), mild.accessories)

        val cold = plan(request("기온 3°C, 매우 추움", "일상 데일리 룩", whiteShirt, navySlacks, blackCoat, scarf, cap)).outfits.first()
        assertTrue(scarf in cold.accessories)
    }

    @Test
    fun plan_noAccessoriesInCloset_leavesOutfitAsBefore() {
        val outfit = plan(request("기온 20°C, 포근함", "일상 데일리 룩", whiteShirt, navySlacks)).outfits.first()

        assertTrue(outfit.accessories.isEmpty())
        assertTrue(outfit.reasons.none { it.contains("더해 마무리") })
    }

    @Test
    fun plan_hot_skipsOuterAndPrefersSummerClothes() {
        val summerTop = item("상의", "화이트 반팔 상의", "화이트", "여름")
        val plan = plan(
            request("기온 30°C, 무덥고 더움", "일상 데일리 룩", whiteShirt, summerTop, navySlacks, yellowShorts, blackCoat)
        )

        assertTrue(plan.outfits.all { outfit -> outfit.items.none { it.category == "아우터" } })
        assertEquals(summerTop, plan.outfits.first().items.first())
    }

    @Test
    fun plan_coldWithoutOuter_warnsButStillRecommends() {
        val plan = plan(request("기온 3°C, 쌀쌀함", "일상 데일리 룩", whiteShirt, navySlacks))

        assertEquals(1, plan.outfits.size)
        assertTrue(plan.warnings.single().contains("아우터가 없어요"))
    }

    @Test
    fun plan_dressIsAnOutfitByItself() {
        val dress = item("원피스", "긴팔 원피스", "블랙", "봄/가을")
        val plan = plan(request("기온 18°C, 선선함", "일상 데일리 룩", dress))

        assertEquals(listOf(dress), plan.outfits.single().items)
    }

    @Test
    fun plan_reportsMissingCategories() {
        assertEquals(listOf("하의"), plan(request("기온 18°C", "", whiteShirt)).missing)
        assertEquals(listOf("상의"), plan(request("기온 18°C", "", navySlacks)).missing)
        assertEquals(listOf("상의", "하의"), plan(request("기온 18°C", "")).missing)
        assertTrue(plan(request("기온 18°C", "")).outfits.isEmpty())
    }

    @Test
    fun plan_avoidsTwoPatternedItems() {
        val plainTop = item("상의", "화이트 티셔츠", "화이트", tags = "무지")
        val checkTop = item("상의", "화이트 체크 셔츠", "화이트", tags = "체크")
        val stripedBottom = item("하의", "블랙 스트라이프 팬츠", "블랙", tags = "스트라이프")

        val plan = plan(request("알 수 없음", "", plainTop, checkTop, stripedBottom))

        assertEquals(plainTop, plan.outfits.first().items.first())
        assertTrue(plan.outfits.last().cautions.any { it.contains("무늬") })
    }

    @Test
    fun plan_prefersNeutralOverClashingColors() {
        val redTop = item("상의", "레드 티셔츠", "레드")
        val greenPants = item("하의", "그린 팬츠", "그린")
        val navyPants = item("하의", "네이비 팬츠", "네이비")

        val plan = plan(request("알 수 없음", "", redTop, greenPants, navyPants))

        assertEquals(navyPants, plan.outfits.first().items[1])
    }

    @Test
    fun plan_addsShoesToEveryOutfit() {
        val sneakers = item("신발", "화이트 운동화", "화이트")
        val plan = plan(request("기온 18°C, 선선함", "", whiteShirt, navySlacks, sneakers))

        assertTrue(plan.outfits.all { outfit -> outfit.items.any { it.category == "신발" } })
    }

    @Test
    fun plan_prefersBootsWhenColdAndSandalsWhenHot() {
        val boots = item("신발", "블랙 부츠", "블랙", "겨울/봄가을")
        val sandals = item("신발", "블랙 샌들/슬리퍼", "블랙", "여름")

        val cold = plan(request("기온 3°C, 쌀쌀함", "", whiteShirt, navySlacks, blackCoat, boots, sandals))
        val hot = plan(request("기온 30°C, 무덥고 더움", "", whiteShirt, navySlacks, boots, sandals))

        assertEquals(boots, cold.outfits.first().items.last())
        assertEquals(sandals, hot.outfits.first().items.last())
    }

    @Test
    fun plan_suggestsMissingPiecesWhenOnlyShoesExist() {
        val boots = item("신발", "브라운 부츠", "브라운", "겨울/봄가을")
        val plan = plan(request("기온 18°C, 선선함", "일상 데일리 룩", boots))

        assertTrue(plan.outfits.isEmpty())
        val suggestion = plan.suggestion!!
        assertEquals(listOf(boots), suggestion.owned)
        assertEquals(listOf("상의", "하의"), suggestion.suggestions.map { it.first })
        // 브라운은 튀는 색으로 보고 부드러운 무난한 색만 제안한다
        val colors = suggestion.suggestions.flatMap { it.second }.map { it.substringBefore(' ') }.toSet()
        assertTrue(colors.all { it in setOf("베이지", "화이트", "네이비") })
        assertTrue(suggestion.describe().contains("• 등록된 신발: 브라운 부츠"))
    }

    @Test
    fun plan_material_prefersTheOneThatFitsTheWeather() {
        val knit = item("상의", "그레이 니트", "그레이", "사계절", "니트")
        val linen = item("상의", "그레이 셔츠", "그레이", "사계절", "린넨")
        val slacks = item("하의", "블랙 슬랙스", "블랙", "사계절")

        val cold = plan(request("기온 3°C, 쌀쌀함", "", knit, linen, slacks))
        val hot = plan(request("기온 30°C, 무덥고 더움", "", knit, linen, slacks))

        assertEquals(knit, cold.outfits.first().items.first())
        assertTrue(cold.outfits.last().cautions.any { it.contains("린넨 소재는 오늘 기온") })
        assertEquals(linen, hot.outfits.first().items.first())
    }

    @Test
    fun plan_material_formalSituationAvoidsDenim() {
        val denimShirt = item("상의", "블루 셔츠", "블루", "사계절", "데님")
        val cottonShirt = item("상의", "블루 셔츠 면", "블루", "사계절", "면")
        val slacks = item("하의", "블랙 슬랙스", "블랙", "사계절")

        val plan = plan(request("기온 18°C", "면접", denimShirt, cottonShirt, slacks))

        assertEquals(cottonShirt, plan.outfits.first().items.first())
        assertTrue(plan.outfits.last().cautions.any { it.contains("데님 소재는 말씀하신 자리") })
    }

    @Test
    fun plan_material_warnsWhenDenimIsWornTopAndBottom() {
        val denimTop = item("상의", "블루 데님 셔츠", "블루", "사계절", "데님")
        val jeans = item("하의", "블루 청바지", "블루", "사계절", "데님")

        val plan = plan(request("기온 18°C", "", denimTop, jeans))

        assertTrue(plan.outfits.first().cautions.any { it.contains("데님 소재를 위아래") })
    }

    @Test
    fun plan_form_penalizesShortsWhenCold() {
        val shorts = item("하의", "블랙 반바지", "블랙", "사계절")
        val jeans = item("하의", "블랙 청바지", "블랙", "사계절")
        val top = item("상의", "화이트 긴팔 티셔츠", "화이트", "사계절")

        val cold = plan(request("기온 8°C, 쌀쌀함", "", top, shorts, jeans))
        val hot = plan(request("기온 30°C, 무덥고 더움", "", top, shorts, jeans))

        assertEquals(jeans, cold.outfits.first().items[1])
        assertTrue(cold.outfits.last().cautions.any { it.contains("반바지는 추울 수") })
        assertTrue(hot.outfits.all { outfit -> outfit.cautions.none { it.contains("반바지") } })
    }

    private fun pinnedRequest(weather: String, pinned: List<ClothingItem>, vararg items: ClothingItem) =
        LlmStylistRequest(weatherInfo = weather, situation = "", closetItems = items.toList(), pinned = pinned)

    @Test
    fun plan_pinned_everyOutfitContainsThePinnedItem() {
        val plan = plan(pinnedRequest("기온 18°C", listOf(hoodie), whiteShirt, hoodie, navySlacks, yellowShorts))

        assertTrue(plan.outfits.isNotEmpty())
        assertTrue(plan.outfits.all { hoodie in it.items && whiteShirt !in it.items })
        assertTrue(plan.outfits.first().reasons.first().contains("블루 후드티"))
    }

    @Test
    fun plan_pinned_outerIsIncludedEvenWhenWarm() {
        val plan = plan(pinnedRequest("기온 24°C", listOf(blackCoat), whiteShirt, navySlacks, blackCoat))

        assertTrue(plan.outfits.all { blackCoat in it.items })
    }

    @Test
    fun plan_pinned_suggestsMatchingPiecesWhenTheClosetCannotComplete() {
        val plan = plan(pinnedRequest("기온 18°C", listOf(whiteShirt), whiteShirt, hoodie))

        assertTrue(plan.outfits.isEmpty())
        assertEquals(listOf(whiteShirt), plan.suggestion!!.owned)
        assertEquals(listOf("하의"), plan.suggestion!!.suggestions.map { it.first })
    }

    @Test
    fun plan_pinned_rejectsItemsThatCannotBeWornTogether() {
        val dress = item("원피스", "블랙 원피스", "블랙")
        val twoTops = plan(pinnedRequest("기온 18°C", listOf(whiteShirt, hoodie), whiteShirt, hoodie, navySlacks))
        val dressAndTop = plan(pinnedRequest("기온 18°C", listOf(dress, whiteShirt), dress, whiteShirt, navySlacks))

        assertTrue(twoTops.outfits.isEmpty() && twoTops.problem!!.contains("상의"))
        assertTrue(dressAndTop.outfits.isEmpty() && dressAndTop.problem!!.contains("원피스"))
    }

    @Test
    fun plan_pinnedDress_dropsSeparates() {
        val dress = item("원피스", "블랙 원피스", "블랙")
        val plan = plan(pinnedRequest("기온 18°C", listOf(dress), dress, whiteShirt, navySlacks))

        assertTrue(plan.outfits.all { it.items == listOf(dress) })
    }

    @Test
    fun plan_suggestsOnlyTheMissingCategory() {
        val plan = plan(request("기온 18°C", "", whiteShirt))

        assertEquals(listOf("하의"), plan.suggestion!!.suggestions.map { it.first })
    }

    @Test
    fun plan_suggestsOuterWhenColdAndNoneOwned() {
        val sneakers = item("신발", "화이트 운동화", "화이트")
        val plan = plan(request("기온 3°C, 쌀쌀함", "", sneakers))

        assertEquals(listOf("상의", "하의", "아우터"), plan.suggestion!!.suggestions.map { it.first })
    }

    @Test
    fun plan_suggestionFollowsSituationAndWeather() {
        val sneakers = item("신발", "블랙 운동화", "블랙")

        val formal = plan(request("기온 18°C", "면접", sneakers)).suggestion!!
        assertTrue(formal.suggestions.first { it.first == "상의" }.second.any { it.contains("셔츠") })
        assertTrue(formal.suggestions.first { it.first == "하의" }.second.all { it.contains("슬랙스") })

        val hot = plan(request("기온 30°C, 무덥고 더움", "", sneakers)).suggestion!!
        assertTrue(hot.suggestions.first { it.first == "하의" }.second.any { it.contains("반바지") })
    }

    @Test
    fun plan_suggestionDependsOnShoeType() {
        val dressShoes = item("신발", "블랙 구두", "블랙")
        val sandals = item("신발", "화이트 샌들/슬리퍼", "화이트", "여름")
        val boots = item("신발", "블랙 부츠", "블랙", "겨울/봄가을")

        // 구두: 상황을 말하지 않아도 단정한 셔츠/슬랙스
        val dress = plan(request("기온 18°C", "일상 데일리 룩", dressShoes)).suggestion!!
        assertTrue(dress.suggestions.first { it.first == "상의" }.second.any { it.contains("셔츠") })
        assertTrue(dress.suggestions.first { it.first == "상의" }.second.none { it.contains("후드") })
        assertTrue(dress.suggestions.first { it.first == "하의" }.second.all { it.contains("슬랙스") })

        // 샌들: 선선한 날에도 가벼운 여름 옷 위주
        val summer = plan(request("기온 18°C", "일상 데일리 룩", sandals)).suggestion!!
        assertTrue(summer.suggestions.first { it.first == "하의" }.second.any { it.contains("반바지") })

        // 샌들 + 추운 날 / 부츠 + 더운 날은 아쉬운 점을 알려 준다
        val coldSandals = plan(request("기온 3°C, 쌀쌀함", "", sandals)).suggestion!!
        assertTrue(coldSandals.reasons.any { it.contains("샌들은 조금 추울") })
        val hotBoots = plan(request("기온 30°C", "", boots)).suggestion!!
        assertTrue(hotBoots.reasons.any { it.contains("부츠는 조금 더울") })
    }

    @Test
    fun plan_noSuggestionWhenClosetIsEmptyOrOutfitExists() {
        assertNull(plan(request("기온 18°C", "")).suggestion)
        assertNull(plan(request("기온 18°C", "", whiteShirt, navySlacks)).suggestion)
    }

    @Test
    fun suggestion_poolContainsEveryDefaultPickAndMore() {
        val boots = item("신발", "브라운 부츠", "브라운", "겨울/봄가을")
        val suggestion = plan(request("기온 18°C", "일상 데일리 룩", boots)).suggestion!!

        suggestion.suggestions.forEach { (category, picks) ->
            val pool = suggestion.pool.first { it.first == category }.second
            assertTrue(pool.containsAll(picks))
            assertTrue(pool.size > picks.size)
            assertEquals(pool.size, pool.toSet().size)
        }
    }

    @Test
    fun suggestion_withPicksAcceptsValidNumbers() {
        val boots = item("신발", "브라운 부츠", "브라운", "겨울/봄가을")
        val suggestion = plan(request("기온 18°C", "일상 데일리 룩", boots)).suggestion!!
        val tops = suggestion.pool.first { it.first == "상의" }.second
        val bottoms = suggestion.pool.first { it.first == "하의" }.second

        val chosen = suggestion.withPicks(mapOf("상의" to listOf(3, 1, 2), "하의" to listOf(2, 3, 1)))!!

        assertEquals(listOf(tops[2], tops[0], tops[1]), chosen.suggestions.first { it.first == "상의" }.second)
        assertEquals(listOf(bottoms[1], bottoms[2], bottoms[0]), chosen.suggestions.first { it.first == "하의" }.second)
        assertEquals(suggestion.pool, chosen.pool)
        assertTrue(chosen.describe().contains(tops[2]))
    }

    @Test
    fun suggestion_withPicksRejectsAnythingOutsideTheRules() {
        val boots = item("신발", "브라운 부츠", "브라운", "겨울/봄가을")
        val suggestion = plan(request("기온 18°C", "일상 데일리 룩", boots)).suggestion!!
        val size = suggestion.pool.first { it.first == "상의" }.second.size
        val valid = listOf(1, 2, 3)

        assertNull(suggestion.withPicks(mapOf("상의" to valid)))                                          // 하의 누락
        assertNull(suggestion.withPicks(mapOf("상의" to valid, "하의" to listOf(1, 2))))                  // 개수 부족
        assertNull(suggestion.withPicks(mapOf("상의" to valid, "하의" to listOf(1, 1, 2))))               // 중복
        assertNull(suggestion.withPicks(mapOf("상의" to valid, "하의" to listOf(0, 1, 2))))               // 범위 밖(0)
        assertNull(suggestion.withPicks(mapOf("상의" to listOf(1, 2, size + 1), "하의" to valid)))        // 범위 밖(초과)
        assertNull(suggestion.withPicks(mapOf("상의" to valid, "하의" to listOf(-1, 1, 2))))              // 읽지 못한 값
    }

    @Test
    fun plan_limitsNumberOfOutfits() {
        val tops = (1..3).map { item("상의", "상의$it", "화이트") }
        val bottoms = (1..3).map { item("하의", "하의$it", "블랙") }

        val plan = plan(LlmStylistRequest("알 수 없음", "", tops + bottoms))

        assertEquals(5, plan.outfits.size)
    }

    @Test
    fun parseTemperature_readsNumberOrWeatherWords() {
        assertEquals(5, OutfitPlanner.parseTemperature("기온 5°C, 쌀쌀함"))
        assertEquals(-3, OutfitPlanner.parseTemperature("기온 -3°C, 매우 춥고 쌀쌀함 (눈 내림, 추움)"))
        assertEquals(18, OutfitPlanner.parseTemperature("기온 18°C, 포근함 (맑고 화창함)"))
        assertEquals(28, OutfitPlanner.parseTemperature("무덥고 더움"))
        assertNull(OutfitPlanner.parseTemperature("알 수 없음"))
    }
}
