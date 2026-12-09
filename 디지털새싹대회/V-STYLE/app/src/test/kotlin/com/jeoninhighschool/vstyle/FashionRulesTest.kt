package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.FashionRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 앱에 내장된 fashion_rules.json(그리고 서버에 올릴 같은 파일)이 일관된지 검사한다.
 * 앱은 서버에서 받은 파일에도 같은 검사를 하므로, 이 테스트가 곧 서버 파일의 기준이다.
 */
class FashionRulesTest {

    private val text = File("src/main/assets/fashion_rules.json").readText()

    private fun problemsOf(modified: String) = FashionRules.check(modified).problems

    @Test
    fun bundledRules_areValid() {
        val checked = FashionRules.check(text)

        assertEquals(emptyList<String>(), checked.problems)
        assertNotNull(checked.rules)
    }

    @Test
    fun check_rejectsFileThatIsNotJson() {
        val checked = FashionRules.check("이건 JSON이 아니에요")

        assertNull(checked.rules)
        assertTrue(checked.problems.single().contains("JSON을 읽지 못했어요"))
    }

    @Test
    fun check_rejectsUnsupportedSchemaVersion() {
        val problems = problemsOf(text.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"))

        assertTrue(problems.any { it.contains("형식 버전") })
    }

    @Test
    fun check_rejectsUnknownOrMissingColors() {
        // 앱이 인식하는 색이 표에서 빠지거나, 표에 모르는 색이 있는 경우
        val problems = problemsOf(text.replace("\"퍼플/핑크\": {", "\"보라\": {"))

        assertTrue(problems.any { it.contains("앱이 인식하는 색과 달라요") })
    }

    @Test
    fun check_rejectsContradictingColorRules() {
        // 블랙은 브라운과 어울린다고 하는데 브라운은 블랙을 피하라고 하는 경우
        val problems = problemsOf(text.replace("\"블랙\":      { \"match\": [\"화이트\"", "\"블랙\":      { \"match\": [\"브라운\", \"화이트\""))

        assertTrue(problems.any { it.contains("브라운") && it.contains("피하라고") })
    }

    @Test
    fun check_acceptsRulesWithoutMaterialsAndForms() {
        // 재질/형태 규칙이 없던 예전 규칙 표도 그대로 읽혀야 한다
        val old = text.substringBefore("  \"materials\"").trimEnd().removeSuffix(",") + "\n}\n"
        val checked = FashionRules.check(old)

        assertEquals(emptyList<String>(), checked.problems)
        assertTrue(checked.rules!!.materials.bands.isEmpty() && checked.rules!!.forms.isEmpty())
    }

    @Test
    fun check_rejectsUnknownMaterialAndBand() {
        assertTrue(problemsOf(text.replace("\"린넨\": [\"mild\"", "\"마\": [\"mild\"")).any { it.contains("모르는 재질") })
        assertTrue(problemsOf(text.replace("\"패딩\": [\"cold\"]", "\"패딩\": [\"freezing\"]")).any { it.contains("기온대") })
    }

    @Test
    fun check_rejectsFormRuleWithoutBandsOrCaution() {
        assertTrue(problemsOf(text.replace("\"avoidBands\": [\"cold\", \"cool\"]", "\"avoidBands\": []")).any { it.contains("avoidBands") })
        assertTrue(problemsOf(text.replace("오늘은 많이 추워서 반팔만으로는 부족할 수 있어요.", " ")).any { it.contains("주의 문구") })
    }

    @Test
    fun check_rejectsMaterialListedAsBothGoodAndAvoid() {
        val problems = problemsOf(text.replace("\"good\": [\"울/트위드\", \"가죽\"]", "\"good\": [\"울/트위드\", \"데님\"]"))

        assertTrue(problems.any { it.contains("겹쳐요") })
    }

    @Test
    fun check_rejectsGarmentTemplateWithoutColorPlaceholder() {
        val problems = problemsOf(text.replaceFirst("\"{c} 셔츠\"", "\"셔츠\""))

        assertTrue(problems.any { it.contains("{c}") })
    }
}
